# Hudl-dl UI redesign: design

Date: 2026-12-06. Status: approved by the owner (2026-12-06). The owner's mockups are in
[`2026-12-06-ui-redesign-mockups/`](2026-12-06-ui-redesign-mockups/) (11 screens plus a logo
draft). **The mockups set layout and look; this doc sets behaviour.** Where the two disagree,
the section "Mockup adjustments" below says which wins.

## Intent

Hudl-dl saves Hudl game film to the phone. Today it is one screen: Hudl's website inside a
dark frame, with a status line, "Paste URL", and a big "Download now" button. The owner finds it
ugly. It also misleads people: after you leave a film, the button still offers to download it.

The owner uses the saved film to **break down plays**. So the app should become a small,
focused film tool, built around three things:

1. Getting video in: browse Hudl or paste a link.
2. Keeping it: a library of everything downloaded.
3. Studying it: a player made for breakdown, with saved marks.

## Goals

- Sign in once with Hudl's own login page. After that the app opens to its **own home screen**,
  not to a Hudl page.
- The home screen has two actions, **Open Hudl** and **Paste link**, and below them
  **Your film**: the downloaded library.
- While browsing Hudl, **Download is disabled** until the page you are on has something the app
  can save. It turns off again when you leave that page.
- An **in-app player** built for play breakdown:
  - frame stepping
  - slow motion
  - a 5-second replay
  - A–B looping
  - pinch-to-zoom
  - fine scrubbing
  - landscape support
  - resume where you left off
- **Marks** saved per video, on this phone: a single point or a start–end play, each with an
  optional label. Marks are listed, drawn on the seek bar, and you can jump between them.

## Non-goals (for now)

- Sharing or exporting marks; cutting or exporting clips. Clip editing is on the Roadmap.
- Drawing on the video, or tagging plays by category.
- Syncing anything off the phone, apart from Android's own app-data backup.
- Google sign-in inside the app. Google blocks sign-in inside embedded browsers, so the app says
  so and asks for email and password.
- Changing how downloads work inside the engine:
  - stream capture
  - the native HLS downloader
  - the yt-dlp fallback
  - `MediaSaver`
  - the updater

  `DownloadService` changes only to add the queue (see Download queue).

## Anti-goals (a failure even if it works)

- A Download button that is enabled but would save something other than what's on screen.
- A player that feels sluggish when stepping or looping. Breakdown is many small steps.
- Marks that silently get lost, or end up attached to the wrong video.
- Losing any capability that exists today. Downloads, the yt-dlp fallback, updates, sign-out and
  stream-URL copy all keep working.

## Naming

The app is called **Hudl-dl**. The code currently says "Hudl Grab" and "HudlGrab"; the
redesign renames everything a user can see:

- The launcher label, screen headers, dialogs ("How Hudl-dl works") and toasts ("Allow installs
  for Hudl-dl").
- The notification text, the MP4 `encoder` tag, and the HTTP `User-Agent` (`Hudl-dl/<version>`).
- `rootProject.name` and the update file name (`hudl-dl-<version>.apk`).
- **The save folders** *(builder's call)*: new downloads go to `Movies/Hudl-dl/` and
  `Download/Hudl-dl/`. The library also reads the old `Movies/HudlGrab/` and
  `Download/HudlGrab/` folders, so earlier downloads still show up. Files are never moved
  automatically. `file_paths.xml` covers all four folders.
- **Kept as-is** *(builder's call)*: `applicationId`, `namespace` and the Kotlin package stay
  `dev.caleb.hudlgrab`. If the applicationId changed, Android would treat the app as a different
  app: the in-app updater could not update existing installs, and users would have to uninstall
  first, losing sign-in and marks. Internal names (theme style names, the `hudlgrab_ytdlp`
  Python module, log tags) are invisible to users and stay too.

## Mockup adjustments

The mockups were drawn before some decisions, and a few things in them are placeholders.

**Placeholders, not to build:**
- The grey skeleton blocks and the "HUDL WEB PAGE" badges stand for Hudl's real website.
- The green field with dots is a stand-in for real video.

**Text that changes:**
- "Hudl Grab" becomes **Hudl-dl** everywhere.
- "Movies/HudlGrab" becomes **Movies/Hudl-dl** (see Naming).
- The amber download-arrow tile becomes the new logo (see Logo).

**Taken from the mockups (they win over earlier text in this doc):**

- **Home has two layouts.**
  - With an empty library, Open Hudl and Paste link are large stacked cards with subtitles,
    above an empty "Your film" box (02).
  - Once there is film, they shrink into one compact row of two buttons, with the list below
    (08).
  - Long-press on a list item highlights it and opens a Share / Delete popup.
- **Wide screens** (foldable/tablet, width ≥ 600 dp, mockup 11) use two panes:
  - Left: logo, name, tagline, the two action cards, and "Saving to Movies/Hudl-dl" at the
    bottom.
  - Right: "Your film · N" as a two-column card grid, with the ⋮ menu.
- **Sign-in** (01):
  - A dark header with the logo and name.
  - A thin amber page-load progress line under the header.
  - An info banner: "Sign in with email & password — Google sign-in isn't supported here."
- **Paste link** (03) is a bottom sheet:
  - A "Video link" outlined field with a clear (✕) button and a **From clipboard** button.
  - Cancel / Go. The helper text reads "Paste a Hudl video page or stream link."
  - The field is also pre-filled from the clipboard on open, when the clipboard holds a URL.
- **Browse top bar** (04–07): Home icon, a rounded address pill ("🔒 hudl.com / video",
  showing the host and a short path or page name), and Reload.
  - Back is the system back gesture.
  - The mockup has no ⋮ here, so **Browse gets a ⋮ after Reload** *(builder's call)*. It holds
    Copy stream link, Clear captured list, and the shared menu items. This is the one addition
    to the Browse mockups.
- **Browse bottom bar:**
  - Nothing downloadable (04): a muted video icon, "Open a video to download.", and a disabled
    Download pill.
  - Ready (05): the title in two lines, plus "● 1080p · 2:30:04", and an amber Download pill.
- **Downloading** (06):
  - A download icon, the title, and Cancel.
  - An amber progress bar.
  - "42%  1.1 GB of 2.6 GB · 8.4 MB/s" and **"~3 min left"**. The time estimate is new: it
    comes from bytes left ÷ recent speed, and is hidden while unknown.
  - "Keep browsing — the download continues in the background."
  - **The queue isn't drawn in the mockup** *(builder's call)*: when items are waiting, add a
    row under the progress, "2 more queued ›". Tapping it expands the list of waiting titles,
    each with a ✕ to remove it. When something is queued, the bar's Download pill (on another
    video) reads "Add to queue".
- **Saved** (07) is a **bottom card, not a snackbar**:
  - A check badge, "Saved to Movies/Hudl-dl", the title and duration, and ✕ to dismiss.
  - Full-width **Play** (amber) and **Share** (outlined) buttons.
  - It stays until dismissed or replaced by the next download's progress.
- **Player, portrait** (09), top to bottom:
  1. Back arrow, title, and a fullscreen button.
  2. The video, with a "1.8× · reset" zoom badge.
  3. Time "1:12:45 / 2:30:04", and speed chips 0.25× / 0.5× / **1×** / ⋯ (⋯ is the
     all-speeds menu).
  4. The full **timeline**, with mark ticks, saved plays as ranges, and the current position.
  5. A **fine-scrub strip**: a zoomed window of about 3 minutes around the current time. It
     shows the A–B range shaded in amber, the marks, and the playhead, and you drag it to
     scrub. This is new versus the doc and is added. A one-finger drag on the video also
     still fine-scrubs (owner's choice).
  6. Transport: **−10 s**, **previous frame**, play/pause (large), **next frame**,
     **+10 s**. The ±10 s skips are new versus the doc and are added.
  7. Tools: **Back 5s**, **A–B loop** (highlighted when active), **+ Mark** (amber).
  8. "MARKS · N" with **previous/next mark** arrows. Then the list: time or range on the
     left, label, and a loop icon for plays. The active mark is highlighted in amber.
- **Player, landscape** (10):
  - The video fills the left area. The title, zoom badge and exit-fullscreen button are
    overlaid at the top.
  - Transport is overlaid in the centre and auto-hides with the controls.
  - At the bottom: the timeline with times, the fine-scrub strip, then 5s, A–B and + Mark on
    the left and the speed chips on the right.
  - **The marks panel is always visible on the right** (about 30% width), not a slide-out.

## Logo

- The owner's draft is
  [`2026-12-06-ui-redesign-mockups/logo-draft.jpg`](2026-12-06-ui-redesign-mockups/logo-draft.jpg):
  a white filmstrip frame with an amber down-arrow dropping in through a gap in its top edge.
- It is redrawn as a clean vector, keeping the concept *(builder's call)*:
  - Even, equally spaced sprocket holes: the draft's are uneven and the top two are short.
  - Consistent stroke weights.
  - The arrow centred, with the gap in the top edge sized to it.
  - Scaled so the whole mark sits inside the adaptive-icon safe zone (the middle 66%).
- **Deliverables:**
  - An adaptive icon: a vector foreground plus a `#0B0D10` background.
  - A monochrome layer for themed icons.
  - The same mark used in-app (Home header, Sign-in header) in place of the mockups' download
    tile.
- **Done:** the redraw lives in [`docs/brand/`](../../brand/), all generated by
  `docs/brand/make_logo.py` from one parametric geometry (rects plus one arrow polygon):
  - `mark.svg`, `mark-mono.svg`, `app-icon.svg`, `wordmark.svg` (transparent),
    `wordmark-dark.svg`, `notification.svg`, and PNG exports in `png/` (`preview.png` shows them
    all).
  - The wordmark follows the owner's second draft: the mark, then "Hudl" in white and "-dl" in
    amber, with the cap height centred on the mark. The text is outlined from **Adwaita Sans
    ExtraBold** (OFL, Inter-based), the closest installed match to the draft's geometric sans;
    its capital I stands in for the tailed "l". So the app needs no font file.
  - Ready-to-copy Android resources in `docs/brand/android/`: `ic_launcher_foreground`,
    `ic_launcher_monochrome`, `ic_launcher_background` colour, `mipmap-anydpi-v26/ic_launcher`,
    a legacy `ic_app` for API 24–25, `ic_logo_mark` and `logo_wordmark` for in-app use, and
    `ic_notification`.
  - **Notification icon** (owner request): white on transparent, 24dp, drawn on its own heavier
    grid with three holes per rail so it reads in the status bar. It replaces the
    `android.R.drawable.stat_sys_download*` small icons in `DownloadService` and
    `UpdateService`; the error notifications keep `stat_notify_error`.

## Roadmap (after this redesign)

- **Clip editing** (owner request). Cut clips from a video, most naturally from saved plays (a
  start–end mark is already a clip), and save or share them as new videos.
  - Two ways to cut: losslessly at keyframes (fast, but the start can land up to ~2 s early on
    Hudl's encodes), or frame-accurately by re-encoding the clip (slower).
  - This is not part of this build. The marks schema (`start_ms`, `end_ms`, `label`) is
    already what it needs.
- Sharing marks or plays with others (deferred earlier).

## Constraints

- minSdk 24, targetSdk 36. The app is sideloaded and updated through its GitHub Releases updater.
- The build uses AGP 9.5 with its built-in Kotlin, plus Chaquopy for yt-dlp. The APK is ~52 MB,
  mostly Python.
- Saved files live in `Movies/HudlGrab/` (video) and `Download/HudlGrab/` (fallback), renamed to `Hudl-dl` going forward (see Naming). They are
  written through MediaStore on API 29+ and to direct paths below that.
- The engine talks to the UI through `StreamRepo.items` (captured streams, each with `pageUrl`
  and `pageTitle`), `DownloadBus.state` and `UpdateBus.state`. The new UI consumes the same
  flows.

## Approaches considered

1. **Keep XML Views** and split into Activities/Fragments, with Media3's `PlayerView`.
   - Pro: smallest diff.
   - Con: the custom pieces are slow to build and to tune against mockups. These are the seek
     bar with mark ticks and ranges, the zoomable video, and the marks panel.
2. **Rebuild the UI in Jetpack Compose** *(chosen)*. One activity, with a Compose screen per view.
   The WebView and the Media3 player view are embedded. Marks live in a small local database.
   - Pro: fastest path to matching the mockups and polishing details.
   - Con: every screen is rewritten, and about 3 MB of libraries are added.
3. **Hybrid**: new screens in Compose, with the existing WebView screen kept in Views.
   - Pro: less rewriting up front.
   - Con: two UI systems to keep consistent.

The owner picked **2**. The redesign touches every screen anyway, and fidelity to the mockups is
the point.

## Screens and flow

```
first launch ──► Sign-in (Hudl login, full screen)
                      │ signed in
                      ▼
               ┌──► Home ◄───────────────┐
               │    ├─ Open Hudl ──► Browse ── Download ──► (progress on any screen)
               │    ├─ Paste link ─► page link → Browse; stream link → download
               │    └─ Your film ──► Player (marks)
               └──── Home button / back from Browse or Player
later launches: Home directly (if the session is valid)
```

### Sign-in

- The WebView loads `https://www.hudl.com/home`. If Hudl redirects to its login page, the app
  shows that page full screen under a slim header. The header carries a one-line note: Google
  sign-in isn't supported, so use email and password.
- **When sign-in is done:** the app treats the user as signed in once the WebView lands on a
  `hudl.com` page that isn't a login or SSO page. A successful login always ends that way.
  - The app then stores a "signed in" flag and switches to Home.
  - It keeps the Hudl page loaded in the background so Open Hudl is instant.
- **Later launches:** if the flag is set, go straight to Home. If Browse later gets redirected
  to login (the session expired), clear the flag and show Sign-in again.
- **Sign-in only gates Hudl, not your film** *(builder's call)*. Breakdown often happens
  offline, so Home, the library, the Player and marks work without a Hudl session.
  - Only the first launch with an empty library opens on Sign-in.
  - When signed out, Home shows Open Hudl as "Sign in to Hudl", and that leads to Sign-in.
  - Sign out (in the menu) clears cookies and the flag, then returns to Home.

### Home

- Header: app name and the ⋮ menu.
- Two large actions: **Open Hudl** and **Paste link**.
- **Your film**: the library list, newest first. Each item shows:
  - thumbnail
  - title
  - date
  - duration
  - size
  - mark count ("4 marks")
- Tap an item to open the Player. Long-press for Share or Delete. Delete asks for
  confirmation and also deletes that video's marks.
- Empty state: "Nothing saved yet — open a video on Hudl and tap Download."
- The first-run intro dialog goes away; Home explains itself.

### Paste link

- A bottom sheet with a URL field pre-filled from the clipboard when it holds a URL, plus a Go
  button.
- An `.m3u8` or `.mp4` stream URL starts a download directly, as today.
- Any other `http(s)` URL opens in Browse.
- Anything else shows an inline "Enter a full link" error.

### Browse

- **Top bar:**
  - Home button.
  - The page title (or host).
  - Back and reload, either in the bar or in the menu (the builder's choice). The system back
    gesture goes back in WebView history first, then to Home.
- **The Hudl website** fills the middle. All of today's capture logic moves here unchanged:
  - the WebView client
  - request interception
  - the injected sniffer
  - header normalisation
- **Bottom bar, which has three states:**
  - **Nothing downloadable:** Download is disabled. The hint reads "Open a video to download".
    On a page that looks like a video page but has no stream yet, it reads "Press play to enable
    download" instead.
  - **Ready:** shows the video title and quality (e.g. "1080p · 2:30:04") when known, and
    Download is enabled. With several streams on the page, a small chooser opens; this reuses
    today's stream sheet, restyled.
  - **Downloading:** progress (percent, size, speed), Cancel, and "+2 queued" when others
    are waiting. You can keep browsing. Download stays enabled on other videos, and tapping it
    adds that video to the queue. On a video that is already downloading or queued, the button
    reads "Queued" and is disabled.
- **Rule for when Download is enabled:** at least one stream in `StreamRepo` has a `pageUrl`
  equal to the current page URL, compared in full (path, query and fragment). This is
  *(builder's call)*. Hudl may identify a clip in the query or fragment, so matching on the path
  alone could enable Download for something not on screen.
  - The current page is tracked with `doUpdateVisitedHistory`, so single-page-app navigation
    counts.
  - **Clip changes on the same URL:** if the clip or camera angle changes without the URL
    changing, the newest stream captured for that URL is the default. The chooser lists the
    newest first, with its capture time.
  - **Video opened over a feed:** if a video opens in a modal on top of a feed page (e.g.
    `/home`), its stream counts as on screen while that URL stays current.
  - Streams stay in `StreamRepo` (still capped at 60), so going back to a video re-enables
    Download.
  - These rules must be checked on real Hudl pages during the emulator test. If Hudl behaves
    differently, adjust the matching. The matching lives in one function.
- **"Looks like a video page":** the path contains `/video/`, `/watch`, `/events/` or
  `/highlights/`. These patterns live in one place so they're easy to tune.

### Download queue

- **Tapping Download while a download runs adds the video to a queue** (owner's choice).
  Videos save one after another, in the order they were tapped. Today a second tap cancels the
  running download instead.
- **The progress area shows the queue:** the current item with its progress, then the waiting
  items in order.
  - Each waiting item can be removed.
  - Cancel on the current item stops it and starts the next one.
  - The notification reads "Downloading 1 of 3 · <title>".
- **Duplicates:** a stream already in the queue or downloading (same `StreamRepo` key) isn't
  added twice.
- **Each item keeps its own result:** a failure doesn't stop the queue. Every finished item
  gets its own "Saved" or failure message, and the library updates after each.
- **Expired links:** Hudl stream URLs are signed and can expire while waiting in a long queue.
  If a queued item fails with HTTP 401/403 before any data arrives, its message reads "Link
  expired — reopen the video and tap Download again."
- **Persistence:** the queue lives in the foreground service and is not saved to disk. If the
  app is force-stopped or the process is killed, the queued items are lost. Running items are
  cleaned up as today.
- **Implementation:**
  - `DownloadService` keeps a FIFO of requests and starts the next one when a job finishes,
    fails or is cancelled.
  - `DownloadBus` gains the queue: the current item's state, plus the waiting items as a list
    of title and key. Removing a waiting item and cancelling the current one become explicit
    service actions.
  - The engine itself (`HlsDownloader`, yt-dlp, `MediaSaver`) is unchanged.

### Download feedback (any screen)

- Progress shows in the current screen's bottom area, plus the existing notification.
- When it finishes, a snackbar says "Saved to Movies/Hudl-dl" with **Play** (opens the in-app
  player) and **Share**. The new file appears in Your film.
- Failures show a snackbar with the reason, as today.

### Player

- Built on Media3 ExoPlayer. It plays local files only, from the library.
- **Controls:**
  - play/pause
  - seek bar with time
  - −10 s / +10 s skip
  - −5 s replay (jumps back and keeps playing)
  - frame step back and forward
  - speed chips 0.25× / 0.5× / 1×, with more speeds (0.1×–2×) in a menu
  - A·B loop
  - ✚ Mark
  - previous and next mark
  - fullscreen/rotate
- **Frame stepping:** pause, then seek by one frame duration. Use the track's frame rate, or 30
  fps if it's unknown, with exact seeking (`SeekParameters.EXACT`).
  - Forward should feel instant.
  - Backward has to decode from the previous keyframe. Hudl encodes with keyframes about 2 s
    apart, so a back step may take a moment. Keep the UI responsive: show the target frame time
    at once, and debounce rapid taps into one seek.
- **A·B loop:** the first tap sets A, the second sets B, and the range is highlighted on the
  seek bar. Playback loops A→B until the loop is cleared. It works at any speed.
- **Gestures on the video** (owner's choice: one finger always scrubs):
  - **One-finger horizontal drag** always fine-scrubs, about 1 s per 100 dp, at any zoom
    level. That way you can stay zoomed on one player and roll the play back and forth.
  - **Two fingers** pinch to zoom (1×–4×) and pan the zoomed picture.
  - **Double-tap** resets the zoom.
  - **Single tap** shows or hides the controls.
  - A badge shows "1.8× · reset" while zoomed.
- **Seek bar:** dragging the seek bar itself is coarse scrubbing.
- **Resume:** the last position for each video is saved and restored the next time it opens.
- **Layout:** follows mockups 09 and 10 (see Mockup adjustments). In portrait, the marks list
  sits under the controls. In landscape, the marks panel is always visible on the right.

### Marks

- **✚ Mark:**
  - With no loop set, it saves a point at the current time.
  - With an A·B loop set, it saves the range as a "play".
  - Either way, an inline label field appears. It can be left empty.
- **Marks list:**
  - Each row shows the timestamp (or start–end) and the label, with a loop icon for a play.
  - Tap a point to jump to it. Tap a play to jump there and loop it.
  - Tap the label to rename it. Swipe to delete, with undo.
- **On the seek bar:** points are drawn as ticks and plays as shaded ranges.
- **Previous/next mark** jump to the nearest mark before or after the current time.

### Menu (⋮)

The existing menu items move to Home and Browse:

| Item | Home | Browse |
|---|---|---|
| Check for updates | ✓ | ✓ |
| Update settings | ✓ | ✓ |
| Update yt-dlp now | ✓ | ✓ |
| Sign out | ✓ | ✓ |
| How it works / About | ✓ | ✓ |
| Copy stream link | | ✓ |
| Reload | | ✓ |
| Clear captured list | | ✓ |

"Change start page" is dropped, because Home replaces it. The updater dialogs behave as today.

## Data and storage

### Library

- **API 29+:** query `MediaStore.Video` where `RELATIVE_PATH` is any of the four save folders
  (see Naming).
  - Fields: id, display name, title, date added, duration, size.
  - Thumbnails come from `ContentResolver.loadThumbnail`.
- **API < 29:** list the two directories directly and use `ThumbnailUtils`.
- **Refresh:** on resume, after a download finishes, and through a MediaStore
  `ContentObserver`.
- **Permissions** *(builder's call)*: the app can always see files it created. After a
  reinstall, Android no longer counts those files as the app's own. On API 29+ the app can't
  tell those files exist without the read permission.
  - **When to show the "Show older downloads" row:** at the bottom of the library, whenever the
    read permission isn't granted on API 29+ and either:
    - the database has video rows with no visible file (as after a restore from backup); or
    - the user hasn't dismissed the row yet.
  - The row requests `READ_MEDIA_VIDEO` (API 33+) or `READ_EXTERNAL_STORAGE` (API 29–32).
  - Android 14 "selected videos only" access counts as partial access: show the selected
    videos, and keep the row so the user can widen access.
  - The permission is never requested upfront.
- Title is the MP4 `title` tag when present (`Mp4Metadata` already writes it). Otherwise it is
  the file name.

### Marks and resume positions

- **Storage:** a small local database.
  - Use Room if KSP works with AGP 9's built-in Kotlin. Otherwise use plain `SQLiteOpenHelper`;
    the schema and behaviour are the same either way.
- **Tables:**
  - `video(key PK, display_name, size, last_position_ms, updated_at)`
  - `mark(id PK, video_key FK, start_ms, end_ms NULL, label, created_at)`
- **Video key:** `display_name + "|" + size`. This survives reinstalls and MediaStore id
  changes. Two different files with the same name and size are treated as the same video;
  that's acceptable.
- **Deleting a video in the app** deletes its row and its marks.
- **Videos deleted outside the app:**
  - Rows are pruned when the library refreshes and the file is gone, but only when the app can
    actually see that folder. That means full read access, API < 29, or a file the app owns.
    Without visibility, a missing file may just be invisible, so its marks are never pruned.
  - Pruning also waits a grace period of 30 days. That way, a file that was moved and then
    moved back keeps its marks.
- **Backup:** `allowBackup` is already true. Add `dataExtractionRules` / `fullBackupContent`
  so that the database is included and the WebView, cache and cookies are excluded. A reinstall
  on the same Google account then restores marks.

## Code structure

- `MainActivity` becomes a thin Compose host with a single `NavHost`. The routes are
  `signin`, `home`, `browse?url=`, and `player/{videoKey}`.
- WebView capture moves out of `MainActivity` into a `HudlWebView` holder:
  - client setup, request interception, sniffer injection, the cookie manager, and
    `StreamClassifier` use.
  - It is retained in a ViewModel-scoped holder, so the WebView survives recomposition and
    rotation. Compose embeds it through `AndroidView`.
- Unchanged:
  - `StreamRepo`, `FoundStream`, `StreamClassifier`
  - `DownloadBus`, `DownloadService`, `HlsDownloader`, `TsRemuxer`, `M3u8`, `MediaSaver`,
    `Mp4Metadata`
  - `YtDlp*`, `Update*`, `Net*`, `Prefs`
- `Prefs` gains `signedIn` and drops `startUrl`. `DEFAULT_START` becomes the home URL used by
  Sign-in and Open Hudl.
- `StreamSheet` (a View-based bottom sheet) is replaced by a Compose sheet. Its layouts and the
  old `activity_main.xml` are deleted.
- **New dependencies:**
  - Compose BOM, material3, activity-compose, navigation-compose
  - lifecycle-viewmodel-compose
  - media3-exoplayer and media3-ui (the `PlayerView` surface only; the controls are custom
    Compose)
  - Room (or nothing, if SQLite is used)
  - coil, or MediaStore thumbnails directly, for the library images
- **Mockups:** they're in, so build each screen directly to its mockup. There's no separate
  restyle pass.
- Visual style: per the mockups. Material 3 dark, one amber accent `#FFC53D`. Material 3 dark theme with one strong accent; amber
  `#FFC53D` today, which the mockups may refine.

## Testing

- **Unit tests:**
  - the Download enablement rule (URL matching and the "looks like a video page" check)
  - sign-in detection on login, SSO and home URLs
  - the video-key function
  - the mark DAO (insert, list, delete cascade, prune grace period)
  - the A·B loop and frame-step time maths
  - the queue: ordering, duplicate rejection, removal, and advancing after
    finish/fail/cancel
- **Emulator, with a real Hudl sign-in done by the owner:**
  1. First launch, sign in, land on Home.
  2. Open Hudl, browse to a film, and watch Download go from disabled to enabled. Leave the
     page and it is disabled again.
  3. Download, then Saved → Play opens the in-app player.
  3b. Queue three videos and check that they save in order. Remove one waiting item, and
      cancel the current one to check that the next starts.
  4. Paste link with a page URL and with a direct stream URL.
  5. In the player: frame stepping both ways, speeds, A·B loop, zoom, resume.
  6. Add, rename, loop and delete marks. Restart the app and the marks persist.
  7. Delete a video from the library and its marks go too.
  8. Rotation in Browse (the WebView keeps its page) and in the Player.
- Regression: the existing download tests from `TEST_REPORT.md` (native and yt-dlp; TS, fMP4,
  AES, separate audio) still pass, and the updater flow still works.

## Left to the builder

- Exact spacing and animation, following the mockups; and anything the mockups don't draw
  (label editing, swipe-to-delete, the permission row, error states) in the same style.
- Whether back/reload sit in the Browse top bar or the menu.
- Library thumbnail loading (coil vs a hand-rolled cache).
- Room vs `SQLiteOpenHelper`, depending on build compatibility.
