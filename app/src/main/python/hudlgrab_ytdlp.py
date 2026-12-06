"""yt-dlp integration for Hudl Grab.

The app ships a pip-installed copy of yt-dlp. Updates are downloaded as a pure
Python wheel (``yt_dlp-...-py3-none-any.whl``) and prepended to ``sys.path`` so
they shadow the bundled copy without rebuilding the APK.
"""

import glob
import json
import os
import re
import sys


def _disable_subprocess():
    """Chaquopy's ``_posixsubprocess`` segfaults on Android.

    yt-dlp probes for ffmpeg by spawning it. Raise ``OSError`` instead, which is
    exactly what yt-dlp expects when ffmpeg is missing, so no process is ever
    created (and the app can't be killed by the probe).
    """
    try:
        import _posixsubprocess

        def _unavailable(*_args, **_kwargs):
            raise OSError("subprocess is unavailable on this Android build")

        _posixsubprocess.fork_exec = _unavailable
    except Exception:
        pass

    try:
        import subprocess

        def _execute_child(self, *_args, **_kwargs):
            raise OSError("subprocess is unavailable on this Android build")

        subprocess.Popen._execute_child = _execute_child
    except Exception:
        pass


_disable_subprocess()


def _version_key(path):
    name = os.path.basename(path)
    m = re.search(r"yt_dlp-([^-]+)-", name)
    if not m:
        return ()
    return tuple(int(x) for x in re.findall(r"\d+", m.group(1)))


_active_wheel = None


def activate_wheels(wheel_dir):
    """Put the newest downloaded wheel ahead of the bundled yt-dlp package."""
    global _active_wheel
    if not wheel_dir:
        return
    try:
        wheels = sorted(
            glob.glob(os.path.join(wheel_dir, "yt_dlp-*.whl")),
            key=_version_key,
            reverse=True,
        )
    except Exception:
        wheels = []
    for wheel in wheels:
        if wheel in sys.path:
            sys.path.remove(wheel)
    for wheel in wheels:
        if wheel not in sys.path:
            sys.path.insert(0, wheel)

    newest = wheels[0] if wheels else None
    if newest != _active_wheel:
        # yt_dlp may already be imported from the bundled copy (or an older
        # wheel). Drop it so the new path actually takes effect.
        for mod in [m for m in sys.modules if m == "yt_dlp" or m.startswith("yt_dlp.")]:
            sys.modules.pop(mod, None)
        _active_wheel = newest


def _load(wheel_dir):
    global _active_wheel
    activate_wheels(wheel_dir)
    try:
        import yt_dlp
        return yt_dlp
    except Exception:
        # A broken/incompatible update wheel must never disable the bundled copy.
        _active_wheel = None
        for entry in list(sys.path):
            if entry.endswith(".whl"):
                sys.path.remove(entry)
        for mod in [m for m in sys.modules if m == "yt_dlp" or m.startswith("yt_dlp.")]:
            sys.modules.pop(mod, None)
        import yt_dlp
        return yt_dlp


def version(wheel_dir=""):
    yt_dlp = _load(wheel_dir)
    return getattr(getattr(yt_dlp, "version", None), "__version__", "unknown")


def _fmt(n):
    try:
        n = float(n)
    except Exception:
        return "?"
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1000 or unit == "GB":
            if unit == "B":
                return "%d B" % n
            return "%.1f %s" % (n, unit)
        n /= 1000.0
    return "%.1f GB" % n


def _select_best(ctx):
    """Format selector used instead of a format string.

    There is no ffmpeg on the device, so yt-dlp can't merge ``bv+ba`` itself.
    Instead this yields either one muxed format, or the best video-only format
    *and* the best audio-only format as two separate downloads, which the app
    merges with Android's MediaMuxer. The split pair wins only when it has more
    resolution than the best muxed format. ``ctx['formats']`` is sorted worst to
    best. Like yt-dlp's own ``b``, an unknown codec (None) counts as present.
    """
    formats = [f for f in ctx.get("formats") or [] if f.get("url") or f.get("fragments")]
    if not formats:
        return
    muxed = [f for f in formats if f.get("vcodec") != "none" and f.get("acodec") != "none"]
    video_only = [f for f in formats if f.get("vcodec") != "none" and f.get("acodec") == "none"]
    audio_only = [f for f in formats if f.get("vcodec") == "none" and f.get("acodec") != "none"]

    def height(f):
        return f.get("height") or 0

    best_muxed = muxed[-1] if muxed else None
    best_video = video_only[-1] if video_only else None
    if best_video and audio_only and (best_muxed is None or height(best_video) > height(best_muxed)):
        yield best_video
        yield audio_only[-1]
    elif best_muxed:
        yield best_muxed
    else:
        yield formats[-1]


def download(wheel_dir, url, out_dir, referer, headers_json, callback):
    """Download ``url``; return the absolute path(s) of the result, one per line.

    Two paths (video, then audio) mean the formats still need merging.
    """
    yt_dlp = _load(wheel_dir)

    try:
        headers = json.loads(headers_json or "{}")
    except Exception:
        headers = {}
    if not isinstance(headers, dict):
        headers = {}
    if referer:
        headers.setdefault("Referer", referer)

    os.makedirs(out_dir, exist_ok=True)

    def cancelled():
        if callback is None:
            return False
        try:
            return bool(callback.is_cancelled())
        except Exception:
            return False

    def hook(d):
        if cancelled():
            raise RuntimeError("cancelled")
        if callback is None:
            return
        try:
            if d.get("status") == "downloading":
                total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
                done = d.get("downloaded_bytes") or 0
                percent = int(done * 100 / total) if total else -1
                detail = _fmt(done)
                if total:
                    detail += " / " + _fmt(total)
                speed = d.get("speed")
                if speed:
                    detail += "  •  " + _fmt(speed) + "/s"
                fmt = (d.get("info_dict") or {}).get("format_id")
                if fmt:
                    detail = "[%s] %s" % (fmt, detail)
                callback.on_progress(percent, detail)
            elif d.get("status") == "finished":
                callback.on_progress(100, "Downloaded")
        except Exception:
            pass

    options = {
        # format_id keeps a separate video and audio download from colliding.
        "outtmpl": os.path.join(out_dir, "ytdlp_%(id)s.%(format_id)s.%(ext)s"),
        "format": _select_best,
        "http_headers": headers,
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "noprogress": True,
        "progress_hooks": [hook],
        "hls_prefer_native": True,
        "concurrent_fragment_downloads": 6,
        "retries": 5,
        "fragment_retries": 5,
        "overwrites": True,
        "socket_timeout": 30,
        # Chaquopy's subprocess module segfaults on Android, so yt-dlp must never
        # probe or invoke ffmpeg. A path which cannot exist disables detection
        # without spawning anything, and "fixup" keeps the fixup pass off.
        "ffmpeg_location": os.path.join(out_dir, "__no_ffmpeg_available__"),
        "fixup": "never",
    }

    with yt_dlp.YoutubeDL(options) as ydl:
        info = ydl.extract_info(url, download=True)

    paths = []
    if isinstance(info, dict):
        for d in info.get("requested_downloads") or []:
            p = d.get("filepath") or d.get("_filename")
            if p and os.path.exists(p) and p not in paths:
                paths.append(p)

    if not paths:
        # Last resort: whatever yt-dlp finished writing in this (per-run) directory.
        found = [
            os.path.join(out_dir, f)
            for f in os.listdir(out_dir)
            if f.startswith("ytdlp_") and not f.endswith((".part", ".ytdl"))
        ]
        if found:
            paths.append(max(found, key=os.path.getmtime))

    return "\n".join(paths)
