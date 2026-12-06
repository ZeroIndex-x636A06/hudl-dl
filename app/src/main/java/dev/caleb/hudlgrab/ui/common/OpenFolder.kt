package dev.caleb.hudlgrab.ui.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.DocumentsContract
import android.widget.Toast
import dev.caleb.hudlgrab.SaveFolders
import java.io.File

private const val SAMSUNG_MY_FILES = "com.sec.android.app.myfiles"

/**
 * Opens the film folder (Movies/Hudl-dl, or Movies if it doesn't exist yet) in a file manager.
 *
 * Android has no "default file manager" role, so the order is:
 * 1. the app the user picked "Always" for when opening folders;
 * 2. Samsung My Files, when installed;
 * 3. the only folder viewer, or the system "Open with" chooser when there are several;
 * 4. the system Files app (DocumentsUI) by package, in case the query above saw nothing.
 */
fun openFilmFolder(context: Context) {
    @Suppress("DEPRECATION")
    val root = Environment.getExternalStorageDirectory()
    val rel = SaveFolders.MOVIES.trimEnd('/').takeIf { File(root, it).isDirectory } ?: Environment.DIRECTORY_MOVIES

    val docUri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:$rel")
    fun view(pkg: String? = null) = Intent(Intent.ACTION_VIEW)
        .setDataAndType(docUri, DocumentsContract.Document.MIME_TYPE_DIR)
        .apply { if (pkg != null) setPackage(pkg) }
    fun tryStart(intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    val pm = context.packageManager
    @Suppress("DEPRECATION")
    val handlers = pm.queryIntentActivities(view(), PackageManager.MATCH_DEFAULT_ONLY)
    @Suppress("DEPRECATION")
    val resolved = pm.resolveActivity(view(), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    // With several handlers, resolveActivity names a real app only when the user chose "Always";
    // otherwise it returns the system chooser ("android").
    if (handlers.size > 1 && resolved != null && resolved != "android" && tryStart(view(resolved))) return

    val samsung = Intent("samsung.myfiles.intent.action.LAUNCH_MY_FILES")
        .setPackage(SAMSUNG_MY_FILES)
        .putExtra("samsung.myfiles.intent.extra.START_PATH", File(root, rel).absolutePath)
    if (tryStart(samsung)) return

    if (handlers.isNotEmpty() && tryStart(view())) return
    if (tryStart(view("com.google.android.documentsui")) || tryStart(view("com.android.documentsui"))) return
    Toast.makeText(context, "Your film is in $rel", Toast.LENGTH_LONG).show()
}
