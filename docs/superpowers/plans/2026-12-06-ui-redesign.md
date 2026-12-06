# Hudl-dl UI Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the single WebView screen with a Compose app: Sign-in, a native Home with a film library, Browse with an honest Download button and a download queue, and a breakdown player with saved marks. Rename everything users see to Hudl-dl.

**Architecture:** One `MainActivity` hosts a Compose `NavHost` (`signin`, `home`, `browse?url=`, `player/{videoKey}`). An `AppViewModel` owns the one `HudlWebView` (capture logic moved out of `MainActivity` unchanged), the `LibraryRepository` (MediaStore) and the `MarkStore` (SQLite). Rules are pure Kotlin objects with JVM unit tests. The download engine is untouched; `DownloadService` gains a FIFO queue through a pure `DownloadQueue`.

**Tech Stack:** Kotlin on AGP 9.5.1 built-in Kotlin (2.2.10), Jetpack Compose (BOM), Material 3, Navigation Compose, Media3 ExoPlayer, plain `SQLiteOpenHelper`, Robolectric for the DB tests, Chaquopy (unchanged).

**Spec:** `docs/superpowers/specs/2026-12-06-ui-redesign-design.md` (approved). Mockups: `docs/superpowers/specs/2026-12-06-ui-redesign-mockups/01…11`. Logo assets: `docs/brand/android/`.

**Commands used below** (run from the repo root):

```bash
export JAVA_HOME=$HOME/.gradle/jdks/eclipse_adoptium-21-amd64-linux.2
gradle testDebugUnitTest --tests 'dev.caleb.hudlgrab.<pkg>.<Class>'   # one test class
gradle assembleDebug testDebugUnitTest                                 # full check
adb -s emulator-5554 install -r app/build/outputs/apk/debug/app-debug.apk
```

Work on branch `ui-redesign` (create it from `main` before Task 1). Commit after each task. Do not push.

## Global Constraints

- minSdk 24, targetSdk 36, compileSdk 36. The app is sideloaded and updated through its GitHub Releases updater.
- `applicationId`, `namespace` and the Kotlin package stay `dev.caleb.hudlgrab`. Internal names (theme style names, the `hudlgrab_ytdlp` Python module, log tags) stay.
- User-visible name is **Hudl-dl** everywhere: launcher label, headers, dialogs ("How Hudl-dl works"), toasts ("Allow installs for Hudl-dl"), notifications, MP4 `encoder` tag, `User-Agent` `Hudl-dl/<version>`, `rootProject.name`, update file `hudl-dl-<version>.apk`.
- New saves go to `Movies/Hudl-dl/` and `Download/Hudl-dl/`; the library also reads `Movies/HudlGrab/` and `Download/HudlGrab/`. Files are never moved automatically.
- Engine files unchanged: `HlsDownloader`, `TsRemuxer`, `M3u8`, `MediaSaver` (except its folder name), `Mp4Metadata`, `YtDlp*`, `Update*` (except name strings), `Net*`, `StreamRepo`/`FoundStream`/`StreamClassifier` (except making `StreamRepo.keyOf` public).
- No capability lost: downloads, yt-dlp fallback, updates, sign-out, stream-URL copy, the `force_ytdlp` intent test hook.
- Colours: ink `#0B0D10`, surface `#14171C`, surface_hi `#1D222A`, stroke `#2A313B`, accent (amber) `#FFC53D`, text `#ECEFF3`, muted `#98A2B3`, ok `#3DDC84`. Material 3 dark, one amber accent.
- Mockups set layout and look; the spec sets behaviour; the spec's "Mockup adjustments" decides conflicts.
- Never request media-read permission upfront. Never enter Hudl credentials; the owner signs in on the emulator.
- Video key is `displayName + "|" + size`.

## Review Focus

1. **Video keys in routes.** Display names contain spaces, `|`, `#`, `?`, `%` and `&`; `player/{videoKey}` must round-trip any of them. Test: `RoutesTest` in Task 8.
2. **Edge-of-video maths.** Frame steps before 0 or past the end clamp; A·B with B before A swaps; B equal to A is ignored; prev/next mark at the first/last mark returns null. Tests: `PlayerMathTest` in Task 11.
3. **Clipboard with a link inside a sentence** ("watch this https://www.hudl.com/video/1/2/3 lol"). Paste pre-fill takes the first `http(s)` token; a non-link clipboard leaves the field empty. Test: `PasteRulesTest` in Task 3.
4. **Sign-in detection on interim pages.** `about:blank`, `data:`, an empty URL, `accounts.google.com` and `identity.hudl.com` never count as signed in. Test: `BrowseRulesTest` in Task 3.
5. **A failed or empty library query must not cost marks.** If the MediaStore query throws, skip pruning. An empty result prunes nothing until the 30-day grace runs out. Tests: `MarkStoreTest` (grace) in Task 5, `LibraryRepositoryTest` (query throws → no prune) in Task 6.

---

### Task 1: Toolchain, dependencies and Compose host smoke test

**Files:**
- Modify: `build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts`
- Modify: `tools/dl.sh` (already copied from the review; fixtures live in git-ignored `tools/fixtures/`)

**Interfaces:**
- Produces: a build where Compose, Media3, Navigation, Robolectric resolve, and unit tests can use Android resources.

- [ ] **Step 1: Add the Compose compiler plugin.** In `build.gradle.kts` add `id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false`; apply `id("org.jetbrains.kotlin.plugin.compose")` in `app/build.gradle.kts`. The version must equal the Kotlin version AGP 9.5.1 bundles; if the build reports a mismatch, use the version it names.
- [ ] **Step 2: Add dependencies** to `app/build.gradle.kts`, with `buildFeatures { compose = true }` and `testOptions.unitTests.isIncludeAndroidResources = true`:

```kotlin
implementation(platform("androidx.compose:compose-bom:2026.09.00"))
implementation("androidx.compose.material3:material3")
implementation("androidx.compose.material:material-icons-extended")
implementation("androidx.compose.ui:ui-tooling-preview")
debugImplementation("androidx.compose.ui:ui-tooling")
implementation("androidx.activity:activity-compose:1.13.0")
implementation("androidx.navigation:navigation-compose:2.9.0")
implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
implementation("androidx.media3:media3-exoplayer:1.8.0")
implementation("androidx.media3:media3-ui:1.8.0")
testImplementation("org.robolectric:robolectric:4.17")
testImplementation("androidx.test:core:1.6.1")
```

If a version doesn't resolve, use the newest stable one on Google Maven / Maven Central and note it in the commit message. Room is not used: the spec allows `SQLiteOpenHelper`, and it avoids KSP with AGP 9's built-in Kotlin.
- [ ] **Step 3: Rename the project.** `rootProject.name = "Hudl-dl"` in `settings.gradle.kts`.
- [ ] **Step 4: Update `tools/dl.sh`** to watch `/sdcard/Movies/Hudl-dl` and `/sdcard/Download/Hudl-dl`, and to detect failure by the text "Download failed" or "Link expired" in a `uiautomator dump`. Add a header comment: serve fixtures with `python3 -m http.server 8001 -d tools/fixtures` and pass URLs like `http://10.0.2.2:8001/master_sep.m3u8`. The AES fixture from the review was lost; recreate it if needed with `ffmpeg -i tools/fixtures/v360/index.m3u8 -c copy -hls_key_info_file keyinfo -f hls tools/fixtures/aes/index.m3u8`.
- [ ] **Step 5: Verify.** Run `gradle assembleDebug testDebugUnitTest`. Expected: BUILD SUCCESSFUL, `M3u8Test` 8/8 pass, app unchanged on the emulator.
- [ ] **Step 6: Commit** `build: add Compose, Media3, Navigation and Robolectric; rename project to Hudl-dl`.

### Task 2: Rename, brand resources, notification icon and backup rules

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/SaveFolders.kt`
- Create (copy from `docs/brand/android/`): `res/drawable/ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`, `ic_logo_mark.xml`, `logo_wordmark.xml`, `ic_notification.xml`; `res/values/ic_launcher_background.xml`. Replace `res/drawable/ic_app.xml` with the brand version (legacy, API 24–25). Create `res/drawable-anydpi-v26/ic_app.xml` with the contents of `docs/brand/android/mipmap-anydpi-v26/ic_launcher.xml` (adaptive, API 26+).
- Create: `res/xml/data_extraction_rules.xml`, `res/xml/backup_rules.xml`
- Modify: `AndroidManifest.xml`, `res/values/strings.xml`, `res/xml/file_paths.xml`, `MediaSaver.kt`, `DownloadService.kt`, `UpdateService.kt`, `UpdateChecker.kt`, `YtDlpUpdater.kt`, `MainActivity.kt` (toast and dialog strings only; the file is rewritten in Task 8)
- Test: `app/src/test/java/dev/caleb/hudlgrab/SaveFoldersTest.kt`

**Interfaces:**
- Produces:
  - `object SaveFolders { const val MOVIES = "Movies/Hudl-dl/"; const val DOWNLOADS = "Download/Hudl-dl/"; val LEGACY: List<String> /* "Movies/HudlGrab/", "Download/HudlGrab/" */; val ALL: List<String> /* the four, current first */; const val DIR_NAME = "Hudl-dl" }`.
  - `R.drawable.ic_notification`, `R.drawable.ic_logo_mark`, `R.drawable.logo_wordmark`.

- [ ] **Step 1: Write the failing test**

```kotlin
class SaveFoldersTest {
    @Test fun allListsCurrentThenLegacy() {
        assertEquals(listOf("Movies/Hudl-dl/", "Download/Hudl-dl/", "Movies/HudlGrab/", "Download/HudlGrab/"), SaveFolders.ALL)
    }
    @Test fun everyFolderEndsWithSlash() { assertTrue(SaveFolders.ALL.all { it.endsWith("/") }) }
}
```

- [ ] **Step 2: Run it** (`--tests 'dev.caleb.hudlgrab.SaveFoldersTest'`). Expected: FAIL, unresolved `SaveFolders`.
- [ ] **Step 3: Implement `SaveFolders`.** Point `MediaSaver` at it: modern `relPath` is `Environment.DIRECTORY_MOVIES/DOWNLOADS + "/" + SaveFolders.DIR_NAME`; legacy dir name is `SaveFolders.DIR_NAME`.
- [ ] **Step 4: Rename user-visible strings.**
  - `app_name` becomes `Hudl-dl`; delete strings only used by the old layouts in Task 8, not now.
  - `User-Agent` becomes `Hudl-dl/${BuildConfig.VERSION_NAME}` in `UpdateChecker`, `UpdateService`, `YtDlpUpdater`.
  - Update file is `hudl-dl-$version.apk`; the MP4 encoder tag is `"Hudl-dl"`.
  - In `MainActivity`, "Hudl Grab" becomes "Hudl-dl" and "Movies/HudlGrab" becomes "Movies/Hudl-dl".
- [ ] **Step 5: `file_paths.xml`.** Keep `updates`. Add `external-path` entries for all four folders (`movies`, `downloads`, `movies_legacy`, `downloads_legacy`).
- [ ] **Step 6: Icons.**
  - Copy the brand resources in as listed under Files. The manifest keeps `android:icon="@drawable/ic_app"` and adds `android:roundIcon="@drawable/ic_app"`: one name resolves to the adaptive icon on API 26+ and the flat vector on 24–25. No mipmap folder.
  - Replace `.setSmallIcon(android.R.drawable.stat_sys_download)` and `stat_sys_download_done` with `R.drawable.ic_notification` in `DownloadService` and `UpdateService`. Error notifications keep `stat_notify_error`.
- [ ] **Step 7: Backup.**
  - Add `android:dataExtractionRules="@xml/data_extraction_rules"` and `android:fullBackupContent="@xml/backup_rules"` to the manifest.
  - Both files include only `<include domain="database" path="film.db"/>`, inside `<cloud-backup>` and `<device-transfer>` for the API 31+ file. This excludes the WebView, cache, cookies and shared prefs.
- [ ] **Step 8: Verify.**
  - Run `SaveFoldersTest`. Expected: PASS.
  - Run `grep -rn "Hudl Grab\|HudlGrab/\|hudlgrab-\|\"HudlGrab/" app/src/main` — expected: only `SaveFolders.LEGACY`, `file_paths.xml` legacy entries and log `TAG`s.
  - `gradle assembleDebug`, install, check: the launcher shows the new icon labelled "Hudl-dl"; a download notification shows the film-strip glyph.
- [ ] **Step 9: Commit** `feat: rename to Hudl-dl, new icon and notification glyph, Hudl-dl save folders, backup rules`.

### Task 3: Browse, sign-in and paste rules

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/web/BrowseRules.kt`, `web/PasteRules.kt`
- Modify: `FoundStream.kt` (make `StreamRepo.keyOf` public as `fun keyOf(url: String): String`)
- Test: `app/src/test/java/dev/caleb/hudlgrab/web/BrowseRulesTest.kt`, `web/PasteRulesTest.kt`

**Interfaces:**
- Produces:
  - `object BrowseRules`:
    - `val VIDEO_PATH_PATTERNS = listOf("/video/", "/watch", "/events/", "/highlights/")`
    - `fun streamsForPage(items: List<FoundStream>, currentUrl: String): List<FoundStream>`: exact `pageUrl == currentUrl`, compared in full (path, query and fragment), newest `foundAt` first. This is the one function to adjust if real Hudl pages behave differently.
    - `fun looksLikeVideoPage(url: String): Boolean`: path only, case-insensitive.
    - `fun isSignInPage(url: String): Boolean`: true for host `identity.hudl.com` (any `identity.` host under hudl.com), paths starting `/login`, `/signin`, `/sso` or `/oauth` on hudl.com, and hosts `accounts.google.com` and `appleid.apple.com`.
    - `fun isSignedInLanding(url: String): Boolean`: `https` scheme, host `hudl.com` or ending `.hudl.com`, and `!isSignInPage(url)`.
    - `fun addressLabel(url: String): String`: host minus `www.`, plus `" / " + first path segment` when there is one.
    - `fun displayTitle(stream: FoundStream): String`: moved verbatim from `MainActivity.displayTitle`.
    - `fun barState(items: List<FoundStream>, currentUrl: String, busyKeys: Set<String>, downloading: Boolean): BrowseBar`
  - `sealed interface BrowseBar`:
    - `data class Idle(val hint: String) : BrowseBar`: hint is `"Open a video to download."`, or `"Press play to enable download"` when `looksLikeVideoPage`.
    - `data class Ready(val streams: List<FoundStream>, val title: String, val action: DownloadAction) : BrowseBar`
  - `enum class DownloadAction { DOWNLOAD, ADD_TO_QUEUE, QUEUED }`:
    - QUEUED when the newest stream's `StreamRepo.keyOf(url)` is in `busyKeys`.
    - Otherwise ADD_TO_QUEUE when `downloading`, else DOWNLOAD.
  - `object PasteRules`:
    - `fun parse(text: String): PasteAction`
    - `fun clipboardUrl(text: String?): String?`: the first whitespace-separated token starting `http://` or `https://`.
  - `sealed interface PasteAction { data class Download(val url: String, val kind: StreamKind); data class Open(val url: String); data object Invalid }`
    - Uses `StreamClassifier.classify` and `isNoise` as today. The error copy for `Invalid` is `"Enter a full link"`.

- [ ] **Step 1: Write the failing tests.** Key assertions (helper `s(url, page, at)` builds a `FoundStream`):

```kotlin
// BrowseRulesTest
val page = "https://www.hudl.com/video/3/1/a?clip=2#t"
val older = s(page = page, at = 1); val newer = s(page = page, at = 2); val other = s(page = "https://www.hudl.com/home", at = 3)
assertEquals(listOf(newer, older), BrowseRules.streamsForPage(listOf(older, other, newer), page))
assertTrue(BrowseRules.streamsForPage(listOf(older), "https://www.hudl.com/video/3/1/a?clip=3#t").isEmpty())   // query differs
assertTrue(BrowseRules.streamsForPage(listOf(older), "https://www.hudl.com/video/3/1/a?clip=2").isEmpty())      // fragment differs
assertTrue(BrowseRules.looksLikeVideoPage("https://www.hudl.com/video/3/1/a"))
assertTrue(BrowseRules.looksLikeVideoPage("https://www.hudl.com/watch?v=1"))
assertFalse(BrowseRules.looksLikeVideoPage("https://www.hudl.com/home"))
assertTrue(BrowseRules.isSignInPage("https://identity.hudl.com/u/login?state=x"))
assertTrue(BrowseRules.isSignInPage("https://www.hudl.com/login"))
assertTrue(BrowseRules.isSignedInLanding("https://www.hudl.com/home"))
for (u in listOf("about:blank", "data:text/html,x", "", "https://accounts.google.com/o/oauth2", "https://identity.hudl.com/u/login", "https://evilhudl.com/home"))
    assertFalse(u, BrowseRules.isSignedInLanding(u))
assertEquals("hudl.com / video", BrowseRules.addressLabel("https://www.hudl.com/video/3/1/a"))
assertEquals("hudl.com", BrowseRules.addressLabel("https://www.hudl.com/"))
assertEquals(BrowseBar.Idle("Press play to enable download"), BrowseRules.barState(emptyList(), "https://www.hudl.com/video/1", emptySet(), false))
assertEquals(DownloadAction.ADD_TO_QUEUE, (BrowseRules.barState(listOf(st), st.pageUrl, emptySet(), downloading = true) as BrowseBar.Ready).action)
assertEquals(DownloadAction.QUEUED, (BrowseRules.barState(listOf(st), st.pageUrl, setOf(StreamRepo.keyOf(st.url)), true) as BrowseBar.Ready).action)
// PasteRulesTest
assertEquals(PasteAction.Download("https://x.cloudfront.net/a/master.m3u8?sig=1", StreamKind.HLS), PasteRules.parse("  https://x.cloudfront.net/a/master.m3u8?sig=1 "))
assertEquals(PasteAction.Open("https://www.hudl.com/video/1/2/3"), PasteRules.parse("https://www.hudl.com/video/1/2/3"))
assertEquals(PasteAction.Invalid, PasteRules.parse("hudl.com/video"))
assertEquals("https://www.hudl.com/video/1/2/3", PasteRules.clipboardUrl("watch this https://www.hudl.com/video/1/2/3 lol"))
assertNull(PasteRules.clipboardUrl("no link here"))
assertNull(PasteRules.clipboardUrl(null))
```

- [ ] **Step 2: Run both classes.** Expected: FAIL, unresolved references.
- [ ] **Step 3: Implement** `BrowseRules`, `BrowseBar`, `DownloadAction`, `PasteRules`, `PasteAction`. Parse URLs with `java.net.URI` inside `runCatching`, so malformed input returns false/`Invalid` and never throws.
- [ ] **Step 4: Run both classes.** Expected: PASS.
- [ ] **Step 5: Commit** `feat: pure rules for download enablement, sign-in detection and paste`.

### Task 4: Download queue in the service

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/DownloadQueue.kt`, `EtaEstimator.kt`, `DownloadErrors.kt`
- Modify: `DownloadBus.kt`, `DownloadService.kt`
- Test: `app/src/test/java/dev/caleb/hudlgrab/DownloadQueueTest.kt`, `EtaEstimatorTest.kt`, `DownloadErrorsTest.kt`

**Interfaces:**
- Consumes: `StreamRepo.keyOf` (Task 3).
- Produces:
  - `data class QueueItem(val key: String, val stream: FoundStream, val url: String, val title: String, val forceYtDlp: Boolean, val queued: Boolean)`. `queued` is true if it waited behind another item.
  - `class DownloadQueue`:
    - `fun enqueue(item: QueueItem): Enqueue`
    - `val current: QueueItem?`, `val waiting: List<QueueItem>`
    - `fun remove(key: String): Boolean`: waiting items only.
    - `fun advance(): QueueItem?`: drops current, promotes the next with `queued = true`.
    - `val position: Int`, `val total: Int`: for "1 of 3", counted over the current run: `position` is the number of items started in the run (current included), `total` is `position + waiting.size`. Removing a waiting item lowers `total`. The run resets when `advance()` finds nothing left.
    - `fun busyKeys(): Set<String>`
  - `sealed interface Enqueue { data object Started; data class Queued(val position: Int); data object Duplicate }`
  - `class EtaEstimator(private val windowMs: Long = 30_000)`:
    - `fun add(nowMs: Long, percent: Int?): Long?`: ms left from the percent rate over the window; null with under 2 samples, under 5 s of data, or no progress.
    - `fun reset()`
  - `fun formatEta(ms: Long): String`: under 60 s → `"~45 s left"`; under 60 min → minutes rounded to nearest, `"~3 min left"`; else `"~1 h 05 min left"`.
  - `object DownloadErrors { fun message(t: Throwable, wasQueued: Boolean, sawData: Boolean): String }`:
    - For HTTP 401/403 with `wasQueued && !sawData`: `"Link expired — reopen the video and tap Download again."`.
    - Otherwise the existing `friendly()` text, moved here verbatim.
  - `DownloadBus` additions:
    - `DlState.Running` gains `val key: String`, `val position: Int`, `val total: Int`, `val etaMs: Long?`.
    - `data class Waiting(val key: String, val title: String)`; `val queue: StateFlow<List<Waiting>>`.
    - `val result: StateFlow<DlState?>` holds the last `Done`/`Failed`; `fun clearResult()`.
    - `state` carries only `Running` or null.
  - `DownloadService` actions:
    - `ACTION_START` enqueues.
    - `ACTION_CANCEL` cancels the current item and advances.
    - New `ACTION_REMOVE` with extra `"key"`; helper `DownloadService.remove(context, key)` and `DownloadService.cancelCurrent(context)`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// DownloadQueueTest
val q = DownloadQueue()
assertEquals(Enqueue.Started, q.enqueue(item("a")))
assertEquals(Enqueue.Queued(1), q.enqueue(item("b")))
assertEquals(Enqueue.Queued(2), q.enqueue(item("c")))
assertEquals(Enqueue.Duplicate, q.enqueue(item("a")))      // running
assertEquals(Enqueue.Duplicate, q.enqueue(item("b")))      // waiting
assertEquals(1 to 3, q.position to q.total)
assertTrue(q.remove("b")); assertFalse(q.remove("a"))      // current can't be removed, only cancelled
assertEquals("c", q.advance()?.key); assertTrue(q.current!!.queued)
assertEquals(2 to 2, q.position to q.total)
assertNull(q.advance()); assertNull(q.current)
assertEquals(Enqueue.Started, q.enqueue(item("d"))); assertEquals(1 to 1, q.position to q.total)  // new run
// EtaEstimatorTest
val e = EtaEstimator(); assertNull(e.add(0, 0)); assertNull(e.add(2_000, 2))
assertEquals(90_000L, e.add(10_000, 10)!!.toDouble(), 1_000.0)  // 1%/s, 90% left
assertNull(EtaEstimator().apply { add(0, 5); add(10_000, 5) }.add(20_000, 5))
assertEquals("~3 min left", formatEta(170_000)); assertEquals("~45 s left", formatEta(45_000)); assertEquals("~1 h 05 min left", formatEta(3_900_000))
// DownloadErrorsTest
assertEquals("Link expired — reopen the video and tap Download again.", DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = false))
assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = false, sawData = false).startsWith("Hudl refused the stream (HTTP 403)"))
assertTrue(DownloadErrors.message(HttpStatusException(403, "u"), wasQueued = true, sawData = true).startsWith("Hudl refused"))
```

- [ ] **Step 2: Run the three classes.** Expected: FAIL.
- [ ] **Step 3: Implement** `DownloadQueue`, `EtaEstimator`, `formatEta`, `DownloadErrors`. These are pure Kotlin with no Android types besides `FoundStream`.
- [ ] **Step 4: Run the three classes.** Expected: PASS.
- [ ] **Step 5: Rewire `DownloadService`.**
  - It owns one `DownloadQueue`; all access is on the main thread (`Dispatchers.Main.immediate` for queue mutations).
  - `onStartCommand(ACTION_START)` builds a `QueueItem` with key `StreamRepo.keyOf(url)` and enqueues it. On `Started` it runs `startDownload(item)`. On `Queued`/`Duplicate` it only publishes `DownloadBus.queue`.
  - Each job's terminal path (done, failed, cancelled) calls `onItemFinished()`. That calls `queue.advance()` and starts the next item, or `stopEverything()` when none is left.
  - The existing LAZY-start `isCurrent()` guard stays.
  - Track `sawData` (any progress with `percent > 0`) and use `DownloadErrors.message(t, item.queued, sawData)`.
  - Feed `EtaEstimator` from `progress()`; reset it per item. Publish `Running(title, phase, percent, detail, key, position, total, etaMs)`.
  - The notification title is `"Downloading $position of $total · $title"` when `total > 1`, else the title.
  - Each result notification uses its own id (`NOTIF_RESULT_BASE + n`), so every item keeps its message.
  - `Done`/`Failed` go to `DownloadBus.result`, not `state`.
- [ ] **Step 6: Verify on the emulator.**
  - Serve `tools/fixtures`.
  - Fire three VIEW intents back to back (`v360/index.m3u8`, `master_fmp4.m3u8`, `master_sep.m3u8`) with `adb shell am start -a android.intent.action.VIEW -d http://10.0.2.2:8001/<x> -n dev.caleb.hudlgrab/.MainActivity`. The old UI calls `DownloadService.start`, which now enqueues.
  - Expected: three files appear in `/sdcard/Movies/Hudl-dl/` in that order, and the notification shows "Downloading 2 of 3 · …".
- [ ] **Step 7: Commit** `feat: FIFO download queue with per-item results, ETA and expired-link message`.

### Task 5: Marks and resume database

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/data/FilmDb.kt`, `data/MarkStore.kt`, `data/VideoKey.kt`
- Test: `app/src/test/java/dev/caleb/hudlgrab/data/MarkStoreTest.kt` (Robolectric, `@Config(sdk = [35])`)

**Interfaces:**
- Produces:
  - `fun videoKey(displayName: String, size: Long): String = "$displayName|$size"`
  - `class FilmDb(context: Context, name: String? = "film.db") : SQLiteOpenHelper`. Version 1, `PRAGMA foreign_keys=ON` in `onConfigure`. Pass `name = null` for an in-memory DB in tests. Tables:
    - `video(key TEXT PRIMARY KEY, display_name TEXT, size INTEGER, last_position_ms INTEGER, updated_at INTEGER, last_seen_at INTEGER)`. `last_seen_at` is this plan's addition for the 30-day grace.
    - `mark(id INTEGER PRIMARY KEY AUTOINCREMENT, video_key TEXT REFERENCES video(key) ON DELETE CASCADE, start_ms INTEGER, end_ms INTEGER NULL, label TEXT, created_at INTEGER)`, with an index on `video_key`.
  - `data class Mark(val id: Long, val videoKey: String, val startMs: Long, val endMs: Long?, val label: String, val createdAt: Long) { val isPlay: Boolean get() = endMs != null }`
  - `class MarkStore(private val db: FilmDb, private val now: () -> Long = System::currentTimeMillis)`:
    - `val version: StateFlow<Long>`: bumped on every write, so the UI re-reads.
    - `fun marks(videoKey: String): List<Mark>`: by `startMs` ascending.
    - `fun addMark(videoKey: String, displayName: String, size: Long, startMs: Long, endMs: Long?, label: String): Mark`: upserts the video row; a new row gets `last_seen_at = now()`.
    - `fun rename(id: Long, label: String)`, `fun delete(id: Long): Mark?`, `fun restore(mark: Mark)` (re-inserts with the same id, for undo).
    - `fun markCounts(): Map<String, Int>`
    - `fun position(videoKey: String): Long?`, `fun savePosition(videoKey: String, displayName: String, size: Long, positionMs: Long)`
    - `fun deleteVideo(videoKey: String)`
    - `fun recordSeen(visibleKeys: Set<String>)`: sets `last_seen_at = now()` for those keys.
    - `fun prune(visibleKeys: Set<String>, fullVisibility: Boolean): Int`: when `fullVisibility`, deletes rows not in `visibleKeys` whose `last_seen_at` is older than `now() - GRACE_MS`; otherwise deletes nothing. Returns the rows deleted.
    - `companion object { const val GRACE_MS = 30L * 24 * 60 * 60 * 1000 }`
    - `fun orphanCount(visibleKeys: Set<String>): Int`: video rows with marks that are not visible.

- [ ] **Step 1: Write the failing tests** (in-memory `FilmDb(ctx, null)`, a fake clock `var t = 0L`):

```kotlin
assertEquals("Game 1.mp4|1234", videoKey("Game 1.mp4", 1234))
val p = store.addMark(k, "a.mp4", 10, 5_000, null, ""); val r = store.addMark(k, "a.mp4", 10, 1_000, 3_000, "Sweep")
assertEquals(listOf(r.id, p.id), store.marks(k).map { it.id })
assertTrue(store.marks(k)[0].isPlay)
store.rename(p.id, "Blitz"); assertEquals("Blitz", store.marks(k).last().label)
val gone = store.delete(p.id)!!; store.restore(gone); assertEquals(2, store.marks(k).size)
assertEquals(mapOf(k to 2), store.markCounts())
store.savePosition(k, "a.mp4", 10, 61_000); assertEquals(61_000L, store.position(k))
store.deleteVideo(k); assertTrue(store.marks(k).isEmpty()); assertNull(store.position(k))   // cascade
// prune + grace
store.addMark(k, "a.mp4", 10, 0, null, ""); store.recordSeen(setOf(k))
t += MarkStore.GRACE_MS - 1; assertEquals(0, store.prune(emptySet(), fullVisibility = true))  // within grace
t += 2; assertEquals(0, store.prune(emptySet(), fullVisibility = false))                       // can't see: never
assertEquals(1, store.prune(emptySet(), fullVisibility = true)); assertTrue(store.marks(k).isEmpty())
```

- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** `FilmDb`, `MarkStore`, `videoKey`. Run all writes in transactions. The callers do I/O off the main thread; `MarkStore` itself is synchronous.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Commit** `feat: SQLite store for marks and resume positions with prune grace`.

### Task 6: Library repository

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/library/LibraryRepository.kt`, `library/LibraryVideo.kt`, `library/MediaAccess.kt`, `library/Thumbnails.kt`
- Modify: `AndroidManifest.xml` (add `READ_MEDIA_VIDEO`, `READ_MEDIA_VISUAL_USER_SELECTED`, and `READ_EXTERNAL_STORAGE` with `maxSdkVersion="32"`), `Prefs.kt`
- Test: `app/src/test/java/dev/caleb/hudlgrab/library/LibraryRepositoryTest.kt`, `library/MediaAccessTest.kt`

**Interfaces:**
- Consumes: `SaveFolders.ALL` (Task 2), `MarkStore`, `videoKey` (Task 5).
- Produces:
  - `data class LibraryVideo(val key: String, val uri: Uri, val displayName: String, val title: String, val dateAddedMs: Long, val durationMs: Long, val size: Long, val mime: String)`
  - `enum class MediaAccess { FULL, PARTIAL, OWN_ONLY }`; `fun mediaAccess(context: Context): MediaAccess`.
    - FULL on API < 29, or with `READ_MEDIA_VIDEO` (33+) / `READ_EXTERNAL_STORAGE` (29–32).
    - PARTIAL when only `READ_MEDIA_VISUAL_USER_SELECTED` (34+) is granted.
    - OWN_ONLY otherwise.
  - `fun shouldShowOlderRow(sdk: Int, access: MediaAccess, orphanRows: Int, dismissed: Boolean): Boolean`: `sdk >= 29 && access != FULL && (orphanRows > 0 || !dismissed)`.
  - `fun interface VideoSource { fun query(): List<LibraryVideo> }`. Implementations:
    - `MediaStoreSource(context)`: API 29+. `MediaStore.Video` with `RELATIVE_PATH IN (?,?,?,?)` over `SaveFolders.ALL`, ordered `DATE_ADDED DESC`.
    - `LegacyDirSource(context)`: lists the two public dirs (current and legacy names) and reads duration and title with `MediaMetadataRetriever`.
    - Title is `TITLE` when it is non-blank and not equal to the file-name stem; otherwise the file-name stem.
  - `class LibraryRepository(private val source: VideoSource, private val store: MarkStore, private val access: () -> MediaAccess)`:
    - `val videos: StateFlow<List<LibraryVideo>>`, `val loaded: StateFlow<Boolean>`
    - `suspend fun refresh()`: on IO. Queries, then `store.recordSeen(keys)`, then `store.prune(keys, access() == FULL)`. If `query()` throws, it keeps the old list and skips both store calls.
    - `fun find(key: String): LibraryVideo?`, `fun keyFor(uri: Uri): String?`
    - `fun delete(context: Context, video: LibraryVideo): DeleteResult`
  - `sealed interface DeleteResult { data object Deleted; data class NeedsConsent(val sender: IntentSender); data class Failed(val message: String) }`. Uses `MediaStore.createDeleteRequest` on 30+ and `RecoverableSecurityException` on 29. Marks are deleted by the caller after `Deleted` or after consent succeeds.
  - `object Thumbnails { suspend fun load(context: Context, video: LibraryVideo): ImageBitmap? }`: `loadThumbnail(uri, Size(320, 180))` on 29+, `ThumbnailUtils.createVideoThumbnail` below, in an `LruCache` of 40.
  - `Prefs` gains `var signedIn: Boolean`, `var olderRowDismissed: Boolean`; drops `startUrl`, `introShown` and `startPageOrWeb`. `DEFAULT_START` stays `https://www.hudl.com/home`.

- [ ] **Step 1: Write the failing tests.**

```kotlin
// MediaAccessTest
assertFalse(shouldShowOlderRow(28, MediaAccess.FULL, 3, false))
assertFalse(shouldShowOlderRow(34, MediaAccess.FULL, 3, false))
assertTrue(shouldShowOlderRow(34, MediaAccess.OWN_ONLY, 0, dismissed = false))
assertFalse(shouldShowOlderRow(34, MediaAccess.OWN_ONLY, 0, dismissed = true))
assertTrue(shouldShowOlderRow(34, MediaAccess.PARTIAL, 2, dismissed = true))
// LibraryRepositoryTest (Robolectric, in-memory FilmDb, fake VideoSource)
store.addMark(k, "a.mp4", 10, 0, null, ""); clock += MarkStore.GRACE_MS * 2
val repo = LibraryRepository({ throw IllegalStateException("provider died") }, store) { MediaAccess.FULL }
runBlocking { repo.refresh() }
assertEquals(1, store.marks(k).size)                   // query failure never prunes
val ok = LibraryRepository({ listOf(video(k)) }, store) { MediaAccess.FULL }
runBlocking { ok.refresh() }; assertEquals(listOf(k), ok.videos.value.map { it.key }); assertTrue(ok.loaded.value)
```

- [ ] **Step 2: Run both classes.** Expected: FAIL.
- [ ] **Step 3: Implement** the files above, plus the `Prefs` change. Compile errors in `MainActivity` from the removed prefs are expected; fix them minimally (use `Prefs.DEFAULT_START`) until Task 8 replaces the file.
- [ ] **Step 4: Run both classes.** Expected: PASS. Then `gradle assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 5: Commit** `feat: library repository over the four save folders, media access and delete`.

### Task 7: HudlWebView holder and AppViewModel

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/web/HudlWebView.kt`, `web/CaptureRules.kt`, `AppViewModel.kt`
- Test: `app/src/test/java/dev/caleb/hudlgrab/web/CaptureRulesTest.kt`

**Interfaces:**
- Consumes: `Prefs`, `StreamRepo`, `StreamClassifier`, `BrowseRules` (Task 3), `LibraryRepository` (Task 6), `MarkStore` (Task 5), `DownloadBus` (Task 4).
- Produces:
  - `object CaptureRules { fun normalizeHeaders(raw: Map<String, String>): Map<String, String> }`: moved verbatim from `MainActivity`.
  - `class HudlWebView(app: Application)`. It creates the `WebView` on a `MutableContextWrapper(app)` and moves into it, unchanged from `MainActivity`:
    - `setupWebView` settings, the JS interface `AndroidGrab`, the `WebViewClient` (Google/Apple hosts open externally), `shouldInterceptRequest` capture, the download listener, `WebChromeClient`, `SNIFFER_JS`, and the 2 s inject loop.
    - Members:
      - `val webView: WebView`
      - `val url: StateFlow<String>`: set in `onPageStarted`, `doUpdateVisitedHistory` and `onPageFinished`.
      - `val title: StateFlow<String>`, `val progress: StateFlow<Int>`
      - `val events: SharedFlow<WebEvent>`
      - `fun attach(activity: Activity)`, `fun detach()`: swap the wrapper's base context.
      - `fun load(url: String)`, `fun reload()`, `fun canGoBack(): Boolean`, `fun goBack()`
      - `fun onResume()`, `fun onPause()`, `fun signOut()` (cookies, cache, form data, history, `StreamRepo.clear()`), `fun destroy()`
  - `sealed interface WebEvent { data class Toast(val text: String); data class OpenExternal(val url: String); data class Captured(val stream: FoundStream) }`.
    - `Captured` fires only for new streams; it replaces today's "stream captured" snackbar trigger.
    - The login tip becomes the Sign-in banner (Task 8), so `maybeLoginHint` is dropped.
  - `class AppViewModel(app: Application) : AndroidViewModel(app)`:
    - `val prefs: Prefs`, `val web: HudlWebView`, `val store: MarkStore`, `val library: LibraryRepository`
    - `val signedIn: StateFlow<Boolean>`, `fun setSignedIn(value: Boolean)`
    - `enum class StartRoute { SIGNIN, HOME }` (in `AppViewModel.kt`); `val startRoute: StateFlow<StartRoute?>`: null until `library.loaded`, then `SIGNIN` when `!signedIn && videos.isEmpty()`, else `HOME`. Task 8 maps it to `Routes`.
    - `fun download(stream: FoundStream, forceYtDlp: Boolean = false)`: calls `DownloadService.start` with `BrowseRules.displayTitle(stream)`.
    - `fun signOut()`
    - `onCleared()` destroys the WebView.
    - It registers a `ContentObserver` on `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` (debounced 500 ms) and refreshes the library when `DownloadBus.result` becomes `Done`.

- [ ] **Step 1: Write the failing test.**

```kotlin
assertEquals(mapOf("cookie" to "a", "referer" to "r", "x-hudl" to "1"),
    CaptureRules.normalizeHeaders(mapOf("Cookie" to "a", "Referer" to "r", "X-Hudl" to "1", "Accept" to "*/*")))
```

- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** `CaptureRules`, `HudlWebView`, `AppViewModel`. Move code; don't rewrite the capture logic.
- [ ] **Step 4: Run.** Expected: PASS. `gradle assembleDebug`: BUILD SUCCESSFUL. Nothing uses the holder yet.
- [ ] **Step 5: Commit** `refactor: move WebView capture into HudlWebView held by AppViewModel`.

### Task 8: Compose shell, theme, navigation, Sign-in, menu and dialogs

**Files:**
- Create: `app/src/main/java/dev/caleb/hudlgrab/ui/theme/Theme.kt`, `ui/Routes.kt`, `ui/AppRoot.kt`, `ui/AppMenu.kt`, `ui/AppDialogs.kt`, `ui/signin/SignInScreen.kt`, `ui/home/HomeScreen.kt` (stub: header, Open Hudl / Paste link buttons, menu), `ui/browse/BrowseScreen.kt` (stub: top bar, WebView, the old enable rule replaced by `BrowseRules.barState`)
- Modify: `MainActivity.kt` (rewritten), `res/values/themes.xml` (drop the sheet and pill styles; keep `Theme.HudlGrab` with a `windowBackground` of ink)
- Delete: `StreamSheet.kt`, `res/layout/activity_main.xml`, `item_stream.xml`, `sheet_streams.xml`, `res/drawable/bg_pill.xml`, and unused strings
- Test: `app/src/test/java/dev/caleb/hudlgrab/ui/RoutesTest.kt`

**Interfaces:**
- Consumes: everything from Tasks 3–7.
- Produces:
  - `object Routes`:
    - `const val SIGNIN = "signin"`, `const val HOME = "home"`
    - `fun browse(url: String? = null): String`: `"browse?url=<encoded>"`, or `"browse"`.
    - `fun player(videoKey: String): String`: `"player/" + Uri.encode(videoKey)`.
    - `const val BROWSE_PATTERN = "browse?url={url}"`, `const val PLAYER_PATTERN = "player/{videoKey}"`.
  - `@Composable fun HudlDlTheme(content: @Composable () -> Unit)`: `darkColorScheme` from the Global Constraints colours (primary amber, onPrimary `#131313`, background ink, surface `#14171C`, surfaceVariant `#1D222A`, outline `#2A313B`, onSurface text, onSurfaceVariant muted). `object Brand` exposes `ok` and `muted`.
  - `enum class MenuItem(val label: String) { CHECK_UPDATES("Check for updates"), UPDATE_SETTINGS("Update settings…"), UPDATE_YTDLP("Update yt-dlp now"), SIGN_OUT("Sign out"), ABOUT("How it works"), COPY_STREAM("Copy stream link"), RELOAD("Reload"), CLEAR_CAPTURED("Clear captured list") }`, with `val HOME_MENU` / `val BROWSE_MENU` per the spec's menu table.
  - `@Composable fun AppMenu(items: List<MenuItem>, onPick: (MenuItem) -> Unit)`: the ⋮ button plus dropdown.
  - `class AppDialogs(private val activity: AppCompatActivity, private val prefs: Prefs)`. It moves from `MainActivity`, keeping the `AlertDialog`s as they behave today with the strings renamed:
    - `checkForUpdates(manual: Boolean)`, `showUpdateSettings()`, `updateYtDlpNow()`, `showAbout()`, `confirmSignOut(onConfirm: () -> Unit)`
    - `renderUpdate(state: UpdateBus.State?)`, `resumePendingInstall()`
    - Update progress shows as a slim progress line in `AppRoot` (from `UpdateBus.state`), not a status line.
  - `@Composable fun AppRoot(vm: AppViewModel, dialogs: AppDialogs, pendingIntentUrl: SharedFlow<String>)`: the `NavHost` with the start destination from `vm.startRoute` (an ink splash while null).
  - `@Composable fun SignInScreen(vm: AppViewModel, onSignedIn: () -> Unit)`:
    - A header with `R.drawable.ic_logo_mark` and "Hudl-dl", a 2 dp amber `LinearProgressIndicator` while `web.progress` is in 1..99, the info banner "Sign in with email & password — Google sign-in isn't supported here.", and the WebView in `AndroidView` (factory detaches it from any old parent).
    - It loads `Prefs.DEFAULT_START` on entry.
    - When `BrowseRules.isSignedInLanding(url)`, it calls `vm.setSignedIn(true)` and `onSignedIn()`, which navigates home and pops `signin`.
  - `MainActivity : AppCompatActivity` becomes:
    - `setContent { HudlDlTheme { AppRoot(...) } }`, `web.attach(this)`, the notification permission request, and the daily yt-dlp check.
    - It forwards `onResume`/`onPause` to the WebView and turns VIEW/SEND intents into a stream download (`PasteRules.parse`, keeping `force_ytdlp`) or `Routes.browse(url)`.
    - Back handling is per screen (`BackHandler`).

- [ ] **Step 1: Write the failing test** (Robolectric for `Uri.encode`):

```kotlin
for (key in listOf("Game 1 2026-12-06 19.30.00.mp4|123", "a|b#c?d%e&f.mp4|9", "Ünïcödé.mp4|1")) {
    val route = Routes.player(key)
    assertFalse(route.drop("player/".length).contains('/'))
    assertEquals(key, Uri.decode(route.removePrefix("player/")))
}
assertEquals("browse", Routes.browse())
assertEquals("https://www.hudl.com/video/1?a=b&c=d", Uri.decode(Routes.browse("https://www.hudl.com/video/1?a=b&c=d").removePrefix("browse?url=")))
```

- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** the files above. Navigation Compose decodes path and query arguments itself: read `arguments?.getString("videoKey")` / `"url"` as given and never decode them a second time (a `%` in a file name would break). Delete the old view classes and layouts.
- [ ] **Step 4: Run.** `RoutesTest`: PASS. Then `gradle assembleDebug testDebugUnitTest`: all pass.
- [ ] **Step 5: Verify on the emulator** (`pm clear dev.caleb.hudlgrab` first; the owner signs in).
  - A fresh launch opens Sign-in with the banner.
  - After sign-in, it lands on Home.
  - Relaunch goes straight to Home.
  - Sign out from the ⋮ returns to Home with the Sign-in option.
  - Check for updates, Update settings, Update yt-dlp and How it works open their dialogs with "Hudl-dl" wording.
- [ ] **Step 6: Commit** `feat: Compose shell with navigation, theme, Sign-in and menu`.

### Task 9: Home, Your film and Paste link

**Files:**
- Create: `ui/home/HomeScreen.kt` (replacing the stub), `ui/home/FilmList.kt`, `ui/home/PasteLinkSheet.kt`, `ui/common/DownloadDock.kt`, `ui/common/Share.kt`
- Modify: `ui/AppRoot.kt`

**Interfaces:**
- Consumes: `LibraryRepository`, `MarkStore.markCounts`, `shouldShowOlderRow`, `PasteRules`, `DownloadBus.state/queue/result`, `DownloadService.cancelCurrent/remove`, `Routes`, `formatEta`.
- Produces:
  - `@Composable fun DownloadDock(vm: AppViewModel, onPlay: (videoKey: String) -> Unit)`, shared by Home and Browse. It renders one of:
    - **Running** (mockup 06): icon, title, Cancel, amber progress bar, `"$percent%  $detail"`, then `formatEta(etaMs)` when known and "Keep browsing — the download continues in the background.".
    - **Queue row:** `"$n more queued ›"`, expanding to the waiting titles, each with ✕ (`DownloadService.remove`).
    - **Saved card** (mockup 07): check badge, "Saved to Movies/Hudl-dl" (from `Done.path`'s folder), title, ✕ (`DownloadBus.clearResult()`), full-width amber **Play** (`library.keyFor(uri)` → `onPlay`; falls back to an external `ACTION_VIEW` when null, e.g. a `.ts` in Download) and outlined **Share**.
    - **Failure:** a `Snackbar` with the message and actions **Retry** (`vm.download(stream)`) and **Copy link**.
  - `fun shareVideo(context: Context, uri: Uri, mime: String)`
- Behaviour, per the spec's Home section and mockups 02, 03, 08, 11:
  - **Header:** `R.drawable.logo_wordmark`, ⋮ `HOME_MENU`.
  - **Empty library:** two stacked cards. "Open Hudl" / "Browse Hudl and download a video" (or "Sign in to Hudl" when `!signedIn`, which goes to Sign-in). "Paste link" / "A Hudl video page or stream link". Then the empty box "Nothing saved yet — open a video on Hudl and tap Download."
  - **With film:** a compact two-button row, then "Your film · N" rows: thumbnail (`Thumbnails.load`), title, date · duration · size, "N marks".
    - Tap opens the player.
    - Long-press highlights the row and opens a Share / Delete popup. Delete confirms ("Delete this video and its marks?"), then runs `library.delete`, launching `NeedsConsent` through `rememberLauncherForActivityResult(StartIntentSenderForResult)`. On success it calls `store.deleteVideo(key)` and `library.refresh()`.
  - **"Show older downloads" row** when `shouldShowOlderRow(...)`. It requests the right permission (`READ_MEDIA_VIDEO` + `READ_MEDIA_VISUAL_USER_SELECTED` on 34+, `READ_MEDIA_VIDEO` on 33, `READ_EXTERNAL_STORAGE` on 29–32), then refreshes. "Not now" sets `prefs.olderRowDismissed`.
  - **Width ≥ 600 dp:** two panes (left: logo, name, tagline "Save Hudl film. Break down every play.", the two cards, "Saving to Movies/Hudl-dl"; right: "Your film · N" as a two-column card grid).
  - **Paste link sheet** (`ModalBottomSheet`):
    - A "Video link" `OutlinedTextField` with ✕ clear, pre-filled from `PasteRules.clipboardUrl(clipboard)`, a **From clipboard** button, helper text "Paste a Hudl video page or stream link.", and Cancel / Go.
    - On Go: `Download` builds `FoundStream(url = url, kind = kind, pageUrl = Prefs.DEFAULT_START, pageTitle = "Pasted link", source = "paste")`, calls `StreamRepo.add` and then `vm.download`, as `MainActivity`'s paste handler does today. `Open` navigates `Routes.browse(url)` (Sign-in first if signed out). `Invalid` shows the inline error "Enter a full link".
  - The library refreshes `onResume` (`LifecycleResumeEffect`).
- [ ] **Step 1: Verify on the emulator.**
  - Empty layout matches mockup 02. Paste a fixture stream URL: the Running dock appears, then the Saved card, then the film row with thumbnail.
  - Long-press → Delete removes the file and its marks.
  - Rotate to landscape and resize to ≥ 600 dp (Fold_API36 unfolded): two panes as mockup 11.
  - Paste "hello" → "Enter a full link".
- [ ] **Step 2:** `gradle assembleDebug testDebugUnitTest`. Expected: all pass.
- [ ] **Step 3: Commit** `feat: Home with Your film library, paste-link sheet and download dock`.

### Task 10: Browse

**Files:**
- Create: `ui/browse/BrowseScreen.kt` (replacing the stub), `ui/browse/BrowseBottomBar.kt`, `ui/browse/StreamChooserSheet.kt`

**Interfaces:**
- Consumes: `HudlWebView`, `BrowseRules.barState/addressLabel/displayTitle`, `DownloadQueue` state via `DownloadBus` (busy keys = the current `Running.key` plus `queue` keys), `DownloadDock`, `AppMenu(BROWSE_MENU)`.
- Behaviour, per mockups 04–07 and the spec's Browse section:
  - **Top bar:** Home icon (pops to Home), the address pill `"🔒 " + addressLabel(url)`, Reload, and ⋮.
  - **Menu:** Copy stream link (newest stream for the page, else the newest overall; toast "Link copied"), Reload, Clear captured list, and the shared items.
  - **Back:** `BackHandler` goes back in WebView history, else to Home.
  - **Entering Browse:** with a `url` argument it calls `web.load(url)`. Without one, it calls `web.load(DEFAULT_START)` only if the WebView has no page, so Open Hudl stays instant.
  - **Session expiry:** if `signedIn` and `BrowseRules.isSignInPage(url)`, call `vm.setSignedIn(false)` and navigate to Sign-in.
  - **Bottom bar:**
    - `DownloadDock` above when active.
    - `Idle`: muted video icon, the hint, and a disabled "Download" pill.
    - `Ready`: the title in two lines. The spec's quality line ("1080p · 2:30:04") is shown only "when known", and a captured stream carries neither before the playlist is fetched, so it is left out (plan's call). and an amber pill labelled "Download" / "Add to queue" / "Queued" (disabled).
      - One stream: the pill downloads the newest.
      - Several streams: it opens `StreamChooserSheet`, newest first, each row showing `fileName`, host, kind, capture time ("2 min ago"), and Download / Copy / Share actions.
  - **Capture snackbar:** `WebEvent.Captured` for the current page shows "Video found — ready to download" at most every 3.5 s. Other `WebEvent`s show toasts or open externally.
  - **Rotation:** the WebView keeps its page, since the holder lives in the ViewModel and the activity handles config changes.
- [ ] **Step 1: Verify on the emulator** (owner signed in).
  - On Hudl home, Download is disabled ("Open a video to download.").
  - Open a film page: "Press play to enable download". Play: Ready with the title.
  - Back to home: disabled again. Forward to the film: enabled again, since streams stay in `StreamRepo`.
  - Start a download, open a second film: "Add to queue". Tapping it puts the item in the queue row; on the first film the pill reads "Queued".
  - Rotate: the page is kept.
- [ ] **Step 2:** `gradle assembleDebug testDebugUnitTest`. Expected: all pass.
- [ ] **Step 3: Commit** `feat: Browse with address pill, three-state download bar and stream chooser`.

### Task 11: Player core (playback, transport, frame step, A·B, speeds, gestures, resume)

**Files:**
- Create: `player/PlayerMath.kt`, `player/PlayerController.kt`, `player/VideoSurface.kt`, `player/Timeline.kt`, `ui/player/PlayerScreen.kt`
- Modify: `ui/AppRoot.kt` (`PLAYER_PATTERN` route)
- Test: `app/src/test/java/dev/caleb/hudlgrab/player/PlayerMathTest.kt`

**Interfaces:**
- Consumes: `LibraryRepository.find`, `MarkStore.position/savePosition/marks`, `Mark`.
- Produces:
  - `object PlayerMath`:
    - `fun frameMs(fps: Float?): Long`: `1000 / fps` rounded; a null, ≤ 0 or NaN fps uses 30, giving 33.
    - `fun step(positionMs: Long, frames: Int, fps: Float?, durationMs: Long): Long`: clamped to `0..durationMs` (`durationMs ≤ 0` means no upper clamp).
    - `fun loop(a: Long, b: Long, positionMs: Long): Long?`: `a` when `positionMs >= b`, else null.
    - `fun setAb(current: AbLoop, positionMs: Long): AbLoop`: none → A; A → A,B (swapped if earlier; unchanged if within 100 ms of A); A,B → none.
    - `fun nextMark(marks: List<Mark>, positionMs: Long): Mark?`: first `startMs > positionMs + 250`.
    - `fun prevMark(marks: List<Mark>, positionMs: Long): Mark?`: last `startMs < positionMs - 250`.
    - `fun scrubMs(dxDp: Float): Long`: 10 ms per dp, i.e. 1 s per 100 dp.
    - `fun fineWindow(positionMs: Long, durationMs: Long, windowMs: Long = 180_000): LongRange`: centred, clamped inside `0..durationMs`.
    - `fun formatTime(ms: Long): String`: `"2:30"`, `"1:12:45"`.
    - `val SPEEDS = listOf(0.1f, 0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)`, `val SPEED_CHIPS = listOf(0.25f, 0.5f, 1f)`.
  - `data class AbLoop(val a: Long? = null, val b: Long? = null) { val active: Boolean get() = a != null && b != null }`
  - `class PlayerController(context: Context, private val video: LibraryVideo, private val store: MarkStore, private val scope: CoroutineScope)`:
    - `val player: ExoPlayer`. `SeekParameters.EXACT`; it restores `store.position(key)` on prepare (ignored within 5 s of the end).
    - `val state: StateFlow<PlayerState>`. `data class PlayerState(val positionMs: Long, val durationMs: Long, val playing: Boolean, val speed: Float, val ab: AbLoop, val fps: Float?, val pendingStepMs: Long?)`. Position polls every 50 ms while playing.
    - Controls:
      - `fun togglePlay()`, `fun seekTo(ms: Long)`, `fun skip(deltaMs: Long)`.
      - `fun back5()`: −5 s and keep playing.
      - `fun stepFrames(n: Int)`: pauses and shows `pendingStepMs` at once. It debounces 120 ms, then issues one seek for the summed steps.
    - `fun setSpeed(s: Float)`, `fun tapAb()`, `fun clearAb()`, `fun loopRange(start: Long, end: Long)`
    - `fun release()`: saves the position.
    - fps comes from `player.videoFormat?.frameRate`. While `ab.active`, the poll applies `PlayerMath.loop`.
  - `@Composable fun VideoSurface(player: ExoPlayer, onScrub: (deltaMs: Long) -> Unit, onTap: () -> Unit, modifier: Modifier)`:
    - Media3 `PlayerView` in `AndroidView` with `useController = false`.
    - Gestures in one `pointerInput` via `awaitEachGesture`:
      - **One pointer** with horizontal slop: scrub by `PlayerMath.scrubMs(dx in dp)` at any zoom.
      - **Two pointers:** `calculateZoom`/`calculatePan` drive `graphicsLayer` scale (1–4×) and translation (clamped to the scaled bounds).
      - **Double-tap** resets zoom; **tap** calls `onTap`.
    - A badge `"%.1f× · reset"` shows while zoom > 1.01; tapping it resets.
  - `@Composable fun Timeline(state: PlayerState, marks: List<Mark>, onSeek: (Long) -> Unit)`: a full bar drawn on `Canvas` with ticks for points, shaded ranges for plays, the A·B range in amber, and the playhead. Drag for coarse seek.
  - `@Composable fun FineScrubStrip(state: PlayerState, marks: List<Mark>, onScrub: (Long) -> Unit)`: draws `PlayerMath.fineWindow` with time labels at its ends. Dragging maps px to ms across the window.
  - **`PlayerScreen` portrait** (mockup 09):
    1. Back, title, fullscreen.
    2. Video.
    3. `"pos / dur"` and the speed chips, with ⋯ for all `SPEEDS`.
    4. Timeline.
    5. Fine strip.
    6. Transport (−10 s, prev frame, play/pause, next frame, +10 s).
    7. Tools (Back 5s, A–B loop highlighted when active, + Mark placeholder wired in Task 12).
    8. Marks area left empty for Task 12.
  - **Landscape** (mockup 10):
    - Video on the left, ≈ 70% width; the title, zoom badge and exit-fullscreen button overlaid at the top.
    - Transport overlaid in the centre, auto-hiding after 3 s.
    - Bottom: timeline, fine strip, tools left and speed chips right.
    - The right ≈ 30% is reserved for the marks panel (Task 12).
    - Fullscreen toggles `requestedOrientation` between `SCREEN_ORIENTATION_SENSOR_LANDSCAPE` and `UNSPECIFIED` and hides the system bars in landscape.
  - The controller lives in a `remember` keyed by the video key and is released in `DisposableEffect`. Lifecycle `ON_PAUSE` pauses and saves the position.
- [ ] **Step 1: Write the failing test.**

```kotlin
assertEquals(33L, PlayerMath.frameMs(null)); assertEquals(33L, PlayerMath.frameMs(0f)); assertEquals(17L, PlayerMath.frameMs(59.94f))
assertEquals(0L, PlayerMath.step(10, -3, 30f, 60_000)); assertEquals(60_000L, PlayerMath.step(59_990, 3, 30f, 60_000))
assertEquals(1_099L, PlayerMath.step(1_000, 3, 30f, 60_000))
assertEquals(2_000L, PlayerMath.loop(2_000, 5_000, 5_000)); assertNull(PlayerMath.loop(2_000, 5_000, 4_999))
val a = PlayerMath.setAb(AbLoop(), 5_000); assertEquals(AbLoop(5_000), a)
assertEquals(AbLoop(2_000, 5_000), PlayerMath.setAb(a, 2_000))        // B before A swaps
assertEquals(a, PlayerMath.setAb(a, 5_050))                            // B == A ignored
assertEquals(AbLoop(), PlayerMath.setAb(AbLoop(2_000, 5_000), 9_000))  // third tap clears
val ms = listOf(mark(1_000), mark(5_000), mark(9_000, 12_000))
assertEquals(5_000L, PlayerMath.nextMark(ms, 1_000)!!.startMs); assertNull(PlayerMath.nextMark(ms, 9_000))
assertEquals(5_000L, PlayerMath.prevMark(ms, 9_000)!!.startMs); assertNull(PlayerMath.prevMark(ms, 1_000))
assertEquals(1_000L, PlayerMath.scrubMs(100f))
assertEquals(0L..180_000L, PlayerMath.fineWindow(10_000, 3_600_000)); assertEquals(3_420_000L..3_600_000L, PlayerMath.fineWindow(3_599_000, 3_600_000))
assertEquals(0L..60_000L, PlayerMath.fineWindow(30_000, 60_000))
assertEquals("2:30", PlayerMath.formatTime(150_000)); assertEquals("1:12:45", PlayerMath.formatTime(4_365_000))
```

- [ ] **Step 2: Run.** Expected: FAIL.
- [ ] **Step 3: Implement** `PlayerMath` and `AbLoop`.
- [ ] **Step 4: Run.** Expected: PASS.
- [ ] **Step 5: Implement** `PlayerController`, `VideoSurface`, `Timeline`, `FineScrubStrip`, `PlayerScreen`, and the route. The Saved card's Play and the Home rows navigate here.
- [ ] **Step 6: Verify on the emulator** with a saved fixture video and a saved `.ts` from `Download/Hudl-dl` (if one exists).
  - Next frame advances one frame per tap; prev frame works; rapid taps coalesce.
  - 0.25× works. A·B loops.
  - Pinch zooms, one-finger drag scrubs while zoomed, double-tap resets.
  - Leave and reopen: it resumes.
  - Copy a saved file to `/sdcard/Movies/Hudl-dl/Game #3 100% & more.mp4` (`adb shell cp …` then `adb shell content call --method scan_volume --uri content://media --arg external_primary`). It appears on Home and opens in the player (Review Focus 1).
  - Rotate: the landscape layout shows.
- [ ] **Step 7: Commit** `feat: breakdown player with frame step, A·B loop, speeds, zoom and fine scrub`.

### Task 12: Marks in the player

**Files:**
- Create: `ui/player/MarksPanel.kt`, `ui/player/MarkLabelField.kt`
- Modify: `ui/player/PlayerScreen.kt`, `player/PlayerController.kt`

**Interfaces:**
- Consumes: `MarkStore.addMark/rename/delete/restore/marks/version`, `PlayerMath.nextMark/prevMark`, `PlayerController.seekTo/loopRange/state`.
- Produces (behaviour, per the spec's Marks section and mockups 09/10):
  - **+ Mark** saves a play when `ab.active` (start A, end B) and otherwise a point at the current position. An inline `MarkLabelField` then appears with the new mark's label; Done or blur saves through `rename`, and an empty label is allowed.
  - **"MARKS · N" header** with previous/next arrows (`PlayerMath.prevMark/nextMark` → `seekTo`).
  - **Rows:**
    - Content: the time (`formatTime`) or `"start – end"`, the label (muted "Add label" when empty), and a loop icon for plays.
    - The active mark is highlighted amber: the one whose range holds the position, or the last point at or before it within 2 s.
    - Tap a point to `seekTo(start)`; tap a play to `loopRange(start, end)`.
    - Tap the label to edit it inline. Swipe to delete (`SwipeToDismissBox`), followed by a snackbar "Mark deleted" with **Undo** (`restore`).
  - **Placement:** in portrait the list sits under the tools; in landscape it is the always-visible right panel.
  - **Timeline ticks and ranges** come from the same list. It re-reads on `store.version` changes.
  - **Home's "N marks"** updates via `markCounts()` on return.
- [ ] **Step 1: Verify on the emulator.**
  - Add a point, set A·B, then add a play with the label "Sweep left". Rename a point.
  - Swipe-delete, then Undo. Prev/next arrows jump.
  - Tap the play: it loops.
  - Force-stop the app and reopen the video: the marks and position persist; Home shows "2 marks".
  - Delete the video from Home: reopening isn't possible, and `film.db` has no rows for it (`adb shell run-as dev.caleb.hudlgrab sqlite3 databases/film.db 'select count(*) from mark'`, if `sqlite3` is on the image; otherwise check via the "0 marks" count after re-downloading a file with the same name and size).
- [ ] **Step 2:** `gradle assembleDebug testDebugUnitTest`. Expected: all pass.
- [ ] **Step 3: Commit** `feat: marks list, inline labels, swipe-delete with undo, mark navigation`.

### Task 13: End-to-end and regression pass, report

**Files:**
- Modify: `TEST_REPORT.md` (rename to Hudl-dl and add a "UI redesign" results section), `app/build.gradle.kts` (bump `appVersionName` default to `1.1.0`)

- [ ] **Step 1: Regression downloads.** Serve `tools/fixtures` and run `tools/dl.sh` for `v360/index.m3u8` (plain TS), `master_fmp4.m3u8`, `master_sep.m3u8` (native, then with `--ez force_ytdlp true`) and `master_muxdef.m3u8`. Expected: the same results as `TEST_REPORT.md` tests 3–3f, with files in `Movies/Hudl-dl/`.
- [ ] **Step 2: Updater.** Repeat test 4 from `TEST_REPORT.md` against a fake release built at `-PappVersionName=1.1.1`. Expected: "Update available", downloads, and installs via the system prompt; the file name is `hudl-dl-1.1.1.apk`.
- [ ] **Step 3: The spec's emulator checklist 1–8**, with the owner signing in. Record pass/fail per item, plus the real-Hudl download that `TEST_REPORT.md` test 6 could not run. Note any adjustment to `BrowseRules` that real pages forced.
- [ ] **Step 4: Lint.** `gradle lint`. Expected: 0 errors; list new warnings in the report.
- [ ] **Step 5: Update `TEST_REPORT.md`**: rename it, add the results table, remove the done TODOs ("Download queue", "Git"), and keep the rest.
- [ ] **Step 6: Commit** `test: end-to-end and regression pass for the redesign; report`.
