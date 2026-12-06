# Hudl-dl: test report and TODOs

The UI redesign results are in "UI redesign (v1.1.0)" below.

## Original review (v1.0.0)

Date: 2026-12-06. Emulator `emulator-5554` (API 36). Final build: `app/build/outputs/apk/debug/app-debug.apk`,
v1.0.0 (versionCode 10000), 51.8 MB,
sha256 `833136a3c1cc332cf79b175ada6e27f71b42f5ed053258dd9c784de1d43246ab`.

Every output file below was checked with `ffprobe`. The audio-rendition fixtures use different
tones (440 Hz main, 880 Hz commentary), so the dominant frequency proves which track was picked.

### Results

| # | Test | Engine | Result |
|---|------|--------|--------|
| 1 | Fresh install, then intro dialog | - | Pass. The notification prompt appears first, then "How Hudl Grab works". |
| 2 | AES-128 TS (`force_ytdlp`) | yt-dlp | Pass after a fix (see bug 1 below). |
| 2b | AES-128 TS | native | Pass |
| 3 | Plain TS, muxed | native | Pass: 640x360 h264 + AAC; title, artist and comment tags written |
| 3b | fMP4 (EXT-X-MAP) | native | Pass |
| 3c | Master with separate audio group; EXT-X-MEDIA after the variants; non-default track listed first | native | Pass: 1280x720 + stereo AAC at 440 Hz (DEFAULT track) |
| 3d | Same master | yt-dlp | Pass: video and audio fetched separately, merged in Kotlin, 720p at 440 Hz |
| 3e | DEFAULT rendition without URI (audio muxed into the variant) plus a commentary track | native | Pass: 360p at 440 Hz; the commentary playlist is never fetched |
| 3f | fMP4 video plus a separate fMP4 audio rendition | native + yt-dlp | Pass on both: 720p + AAC |
| 4 | GitHub updater against a fake repo serving v1.0.2 | - | Pass after a fix (see bug 2 below). The update dialog appeared and the APK downloaded. The SHA-256 and signature checks passed, the system "Update" prompt showed, and v1.0.2 (10002) installed via `com.google.android.packageinstaller`. |
| 5 | About ("How it works") | - | Pass: "App version 1.0.2 (10002)" and "yt-dlp 2026.12.06" |
| 6 | Real Hudl film | - | **Not run.** It needs your Hudl sign-in, which I don't enter. |
| - | Unit tests (`M3u8Test`, 8 cases) | - | 8/8 pass |
| - | `gradle lint` | - | 0 errors. The remaining warnings are listed below. |

### Bugs found and fixed

1. **yt-dlp output path collision.** The result was moved to `cacheDir/ytdlp_<ts>.mp4` and then
   remuxed to the same path, which failed with "open failed: ENOENT". The remux target is now
   `remux_<ts>.mp4`.
2. **Updater "installed" without installing.** A leftover package-installer task was brought to
   the front (`result code=2`), showing a stale "App installed." screen. The install intent now
   adds `FLAG_ACTIVITY_CLEAR_TASK`. This was fixed in both `MainActivity` and `UpdateService`.
3. **AAC in MP4 was ADTS-framed with several frames per sample.** This was the case before the
   review too. Each sample was about 186 ms and still had its ADTS headers, which strict players
   (Apple, Windows, browsers) play badly. `TsRemuxer` now splits these into one raw frame per
   sample. Verified: 432 frames for 10 s, no `FFF1` headers, and a clean decode.
4. **Separate audio was picked wrong or missed:**
   - EXT-X-MEDIA lines that came after STREAM-INF were ignored. The parser now does two passes.
   - A DEFAULT rendition without a URI made the parser fall through to a non-default track; it
     now counts as muxed audio.
   - The DEFAULT ranking was not reliable; it now ranks DEFAULT, then CHANNELS (e.g. `"16/JOC"`).
5. **Video and audio downloads.** They now download concurrently with combined progress. If the
   merge fails, the app saves video only and the snackbar says so.
6. **Platform bugs:**
   - `InputStream.nullInputStream()` crashed below API 33.
   - The legacy `MediaSaver` path handed out `file://` URIs; it now uses FileProvider `.files`.
   - `notify()` was called without the POST_NOTIFICATIONS check.
   - A replaced download job could stop the service out from under its replacement.
   - Done and Failed states replayed on rotation.
7. **Status line stuck on "Downloading update • 97%"** after the update finished, failed or was
   cancelled. It now resets.
8. **Hardening:**
   - The VIEW intent filter is limited to `https://*.hudl.com`.
   - Cleartext traffic is allowed only in the debug build, and only to 10.0.2.2 and localhost.
   - Each yt-dlp run gets its own temp directory, cleaned up afterwards.
   - Partial files are deleted on failure.
   - Debug log spam was removed; only `Log.w` on failures remains.

Cleanup done:
- `maxHeight` removed everywhere.
- `updateRepo` default confirmed as `ZeroIndex-x636A06/hudl-dl`.
- `file_paths.xml` serves both `.updates` and `.files`.
- versionCode is now derived from versionName (`1.0.0` gives 10000), or set with `-PappVersionCode`.
- Unused resources removed.

### Not verified

- Real Hudl playback (test 6), and Google SSO inside the WebView.
- The legacy `MediaSaver` path, because it only runs below API 29.
- Playback from the Done notification's "Play" action, which I didn't tap through.

## UI redesign (v1.1.0)

Date: 2026-12-06. Branch `ui-redesign`, final build v1.1.0 (versionCode 10100), 70.0 MB, sha256 `63b2bf61db6add44596721f47b56e9e0f51f9fcfaa28d2a5c71de7cc759f2187`, emulator `Fold_API36` (1768x2208, API 36).
- Narrow screens were checked with `wm size 1080x2340` at 420 dpi.
- Signed in to Hudl by the owner.

| # | Test | Result |
|---|------|--------|
| R1 | Regression downloads 3, 3b–3f (`tools/dl.sh`, fixtures) | Pass. The ffprobe output matches the table above: 360p/720p h264 + AAC, and 720p video-only for 3f's fixture. Test 2 (AES) couldn't be repeated because the AES fixture isn't in `tools/fixtures`. |
| R2 | Sign in, land on Home | Pass. Home shows two panes on the unfolded Fold, with the film grid and an "older downloads" prompt for the legacy `Movies/HudlGrab` folder. |
| R3 | Browse download bar: hudl.com/home → film → back | Pass. Idle ("Open a video to download.") → Ready with the film title → Idle. Pasted and shared streams no longer make hudl.com/home Ready. |
| R4 | Real Hudl film download (2:30:04, 6.1 GB) | Pass while running. Progress, speed and ETA show in the dock and in the notification, and the yt-dlp format id no longer appears in the dock. Cancelled after about 1.2 GB on purpose. |
| R5 | Queue: Add to queue on a second video; the first page shows "Queued"; remove a waiting item; cancel the current one | Pass. The queue advanced to the next item, which saved. The toast now says "Added to queue" when something is already running. |
| R6 | Saved card → Play | Pass. It opens the in-app player. Before the fix it opened the external player, because the URIs differed between `external` and `external_primary`. |
| R7 | Paste link: page URL and stream URL | Pass. A page opens in Browse; a stream downloads and saves. |
| R8 | Player: speeds, A·B loop (B before A swaps), frame step, ±10 s, resume after force-stop | Pass. Resume reopened at the saved position; a position in the last 5 s restarts from 0 by design. Pinch zoom wasn't re-checked here because adb can't pinch; it was code-reviewed in Task 11 but not driven on a device. |
| R9 | Marks: add, inline label, label kept when leaving without Done, swipe-delete with Undo, prev/next, persistence after restart | Pass. Home shows "2 marks". |
| R10 | Deleting a video removes its marks | Pass. On API 30+ the system consent dialog follows the in-app confirm. |
| R11 | Layouts: phone portrait (single column, keyboard keeps the label field visible), wide portrait and landscape (two-pane with marks panel), rotation | Pass. The frame is redrawn after rotating while paused. |
| R12 | Updater against a fake local v1.1.1 release (`-PappVersionName=1.1.1`) | Partial. "Update available — v1.1.1" showed with the right installed version, size and notes. Download & install stopped at Android's "Install unknown apps" screen, because I don't change security settings. The download and install steps passed in test 4 above and are unchanged. |
| - | Unit tests (`gradle testDebugUnitTest`) | Pass |
| - | `gradle lint` | 0 errors, 24 warnings (13 GradleDependency, 4 UnusedResources, 2 NewerVersionAvailable, and one each of OldTargetApi, ObsoleteLintCustomCheck, ModifierParameter, InflateParams, ConfigurationScreenWidthHeight) |

Bugs found on the device during this pass and fixed:
1. The portrait player gave the marks list no room on large screens. Wide screens now use the two-pane layout; phones scroll the whole player.
2. The keyboard covered the inline mark label (missing `imePadding`). A typed label was lost when leaving without pressing Done.
3. Saved → Play opened the external player (MediaStore URI mismatch). It now matches by media id.
4. Pasted and shared links made every Browse page "Ready".
5. A stale Saved card stayed next to the next download's progress.
6. Detail text noise: the dock showed a "[format id]" prefix, and the notification printed the quality label twice.
7. The two-pane tool row wrapped "+ Mark" into three lines.
8. The video was black after rotating while paused.
9. The "Download started" toast showed for queued items.
10. Lint errors: API guards lint couldn't follow, missing Media3 opt-in, and a non-observable locale.

## TODO

- **Google SSO**: Google blocks sign-in inside a WebView, which is why the app shows a
  "use email & password" tip. A proper fix is a Custom Tab plus a cookie hand-off, or
  documenting that Google sign-in isn't supported.
- **Live or in-progress streams**: a playlist without `#EXT-X-ENDLIST` is downloaded once, as is.
  The app doesn't reload the playlist or use `#EXT-X-PROGRAM-DATE-TIME`.
- **Multiple `EXT-X-MAP` / `EXT-X-DISCONTINUITY`**: only the last map is kept. Mid-stream init
  changes, such as ad splices, would corrupt fMP4 output.
- **SAMPLE-AES / DRM**: not supported. Only `AES-128` works.
- **Release signing**: the `release` build type has no `signingConfig`. The updater only works
  between APKs signed with the same key, so publish one consistent (debug or release) key and
  never switch.
- **Remaining lint warnings** (24): dependency bumps (GradleDependency 13, NewerVersionAvailable 2,
  OldTargetApi 1), 4 unused colours left over from the old layouts, and one each of
  ModifierParameter, InflateParams, ConfigurationScreenWidthHeight and ObsoleteLintCustomCheck.
- **Stream capture**: the prompt called it a "GraphQL hlsUrl hook", but it's actually a regex
  scan over JSON responses. It now unescapes `\/` and `&` and de-duplicates results. A
  real GraphQL field hook would be sturdier.
