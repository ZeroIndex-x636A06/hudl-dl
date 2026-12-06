package dev.caleb.hudlgrab.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import dev.caleb.hudlgrab.BuildConfig
import dev.caleb.hudlgrab.Fmt
import dev.caleb.hudlgrab.Prefs
import dev.caleb.hudlgrab.UpdateBus
import dev.caleb.hudlgrab.UpdateChecker
import dev.caleb.hudlgrab.UpdateService
import dev.caleb.hudlgrab.YtDlpBridge
import dev.caleb.hudlgrab.YtDlpUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The menu's AlertDialogs and the update flow, moved out of the old MainActivity. */
class AppDialogs(private val activity: AppCompatActivity, private val prefs: Prefs) {

    private var pendingRelease: UpdateChecker.Release? = null
    private var pendingApk: File? = null

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }

    private val gone get() = activity.isFinishing || activity.isDestroyed

    // ---- updates -------------------------------------------------------

    fun checkForUpdates(manual: Boolean) {
        val repo = prefs.updateRepo
        if (repo.isBlank()) {
            if (manual) toast("No update repo configured. Set one in Update settings…")
            return
        }
        if (!manual && System.currentTimeMillis() - prefs.lastUpdateCheck < UPDATE_INTERVAL_MS) return
        prefs.lastUpdateCheck = System.currentTimeMillis()

        activity.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { UpdateChecker(prefs).latest() }
            }
            if (gone) return@launch
            result.onSuccess { release ->
                if (release == null || !UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME)) {
                    if (manual) toast("You're up to date (${BuildConfig.VERSION_NAME})")
                    return@onSuccess
                }
                if (!manual && release.version == prefs.skippedVersion) return@onSuccess
                showUpdateDialog(release)
            }.onFailure { error ->
                if (manual) toast("Update check failed: ${error.message ?: "unknown error"}")
            }
        }
    }

    private fun showUpdateDialog(release: UpdateChecker.Release) {
        val sizeText = if (release.size > 0) "\n\nDownload size: ${Fmt.bytes(release.size)}" else ""
        val notes = release.notes.trim().take(1400).ifBlank { "No release notes." }
        AlertDialog.Builder(activity)
            .setTitle("Update available — v${release.version}")
            .setMessage("Installed: ${BuildConfig.VERSION_NAME}$sizeText\n\n$notes")
            .setPositiveButton("Download & install") { _, _ -> requestInstall(release) }
            .setNeutralButton("Later", null)
            .setNegativeButton("Skip this version") { _, _ -> prefs.skippedVersion = release.version }
            .show()
    }

    private fun requestInstall(release: UpdateChecker.Release) {
        if (!canInstallPackages()) {
            pendingRelease = release
            toast("Allow installs for Hudl-dl, then tap Update again.")
            openUnknownSourcesSettings()
            return
        }
        UpdateService.start(activity, release.apkUrl, release.version, release.digest, release.size)
        toast("Downloading update…")
    }

    private fun canInstallPackages(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            runCatching { activity.packageManager.canRequestPackageInstalls() }.getOrDefault(false)

    private fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                activity.startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        "package:${activity.packageName}".toUri(),
                    ),
                )
            }.onFailure { toast("Open Settings → Apps → Hudl-dl → Install unknown apps") }
        }
    }

    private fun installApk(file: File) {
        if (!file.exists()) {
            toast("Update file is missing — download again.")
            return
        }
        if (!canInstallPackages()) {
            pendingApk = file
            toast("Allow installs for Hudl-dl, then return here.")
            openUnknownSourcesSettings()
            return
        }
        val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", file)
        val install = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            // CLEAR_TASK: a leftover installer task for the same file would otherwise just be
            // brought to the front (showing its old result) instead of starting this install.
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK,
            )
        }
        runCatching { activity.startActivity(install) }
            .onFailure {
                toast("No package installer available on this device.")
                pendingApk = file
            }
    }

    /** Progress is drawn by AppRoot; this reacts to the terminal states. */
    fun renderUpdate(state: UpdateBus.State?) {
        when (state) {
            null, is UpdateBus.State.Progress -> Unit
            is UpdateBus.State.Ready -> {
                UpdateBus.set(null)
                pendingApk = state.file
                installApk(state.file)
            }
            is UpdateBus.State.Error -> {
                UpdateBus.set(null)
                AlertDialog.Builder(activity)
                    .setTitle("Update failed")
                    .setMessage(state.message)
                    .setPositiveButton("Close", null)
                    .show()
            }
        }
    }

    /** Called from onResume: continues an install that was waiting for the "install unknown apps" permission. */
    fun resumePendingInstall() {
        pendingRelease?.let { release ->
            if (canInstallPackages()) {
                pendingRelease = null
                requestInstall(release)
            }
        }
        pendingApk?.let { apk ->
            if (canInstallPackages()) {
                pendingApk = null
                installApk(apk)
            }
        }
    }

    fun showUpdateSettings() {
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 24, 56, 0)
        }
        val repoField = EditText(activity).apply {
            hint = "owner/repo"
            setText(prefs.updateRepo)
        }
        val apiField = EditText(activity).apply {
            hint = "API base (leave blank for GitHub)"
            setText(prefs.updateApiBase.orEmpty())
        }
        val tokenField = EditText(activity).apply {
            hint = "GitHub token (only for private repos)"
            setText(prefs.updateToken.orEmpty())
        }
        container.addView(repoField)
        container.addView(apiField)
        container.addView(tokenField)

        AlertDialog.Builder(activity)
            .setTitle("Update settings")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                prefs.updateRepo = repoField.text.toString().trim()
                prefs.updateApiBase = apiField.text.toString().trim().ifBlank { null }
                prefs.updateToken = tokenField.text.toString().trim().ifBlank { null }
                prefs.lastUpdateCheck = 0
                toast("Update source saved")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun updateYtDlpNow() {
        toast("Checking the latest yt-dlp…")
        activity.lifecycleScope.launch {
            val version = withContext(Dispatchers.IO) {
                YtDlpUpdater.ensureLatest(activity, prefs, force = true)
            }
            if (gone) return@launch
            if (version != null) {
                AlertDialog.Builder(activity)
                    .setTitle("yt-dlp ready")
                    .setMessage("Using yt-dlp $version. Updates are checked automatically once a day.")
                    .setPositiveButton("Close", null)
                    .show()
            } else {
                toast("Couldn't update yt-dlp right now.")
            }
        }
    }

    // ---- misc ----------------------------------------------------------

    fun confirmSignOut(onConfirm: () -> Unit) {
        AlertDialog.Builder(activity)
            .setTitle("Sign out?")
            .setMessage("This clears Hudl cookies and captured streams. You'll need to sign in again.")
            .setPositiveButton("Sign out") { _, _ -> onConfirm() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun showAbout() {
        activity.lifecycleScope.launch {
            val ytdlp = withContext(Dispatchers.IO) {
                runCatching { YtDlpBridge.version(activity) }.getOrNull()
            }
            if (gone) return@launch
            AlertDialog.Builder(activity)
                .setTitle("How Hudl-dl works")
                .setMessage(
                    "Hudl-dl watches the WebView's own network traffic for HLS (.m3u8) " +
                        "and direct MP4 requests. When you press play, it replays that request " +
                        "with the same cookies and headers, downloads every segment and remuxes " +
                        "to MP4 on-device.\n\n" +
                        "If Hudl changes something and the fast engine can't finish, the " +
                        "embedded yt-dlp takes over automatically. It updates itself from " +
                        "PyPI in the background.\n\n" +
                        "\"Copy stream link\" (in the menu and the stream chooser) gives you the signed manifest URL if you'd rather use " +
                        "yt-dlp on a computer.\n\n" +
                        "App version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                        "yt-dlp ${ytdlp ?: "unavailable"}",
                )
                .setPositiveButton("Close", null)
                .show()
        }
    }

    private companion object {
        const val UPDATE_INTERVAL_MS = 6 * 60 * 60 * 1000L
    }
}
