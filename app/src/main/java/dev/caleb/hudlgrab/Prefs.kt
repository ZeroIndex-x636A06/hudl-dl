package dev.caleb.hudlgrab

import android.content.Context
import androidx.core.content.edit

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("hudl_grab", Context.MODE_PRIVATE)

    var startUrl: String
        get() = sp.getString(KEY_START, DEFAULT_START) ?: DEFAULT_START
        set(value) = sp.edit { putString(KEY_START, value) }

    var introShown: Boolean
        get() = sp.getBoolean(KEY_INTRO, false)
        set(value) = sp.edit { putBoolean(KEY_INTRO, value) }

    /** The page URL to attribute a pasted link to: the live page if usable, else the start page. */
    fun startPageOrWeb(webUrl: String?): String =
        webUrl?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: startUrl

    var lastUpdateCheck: Long
        get() = sp.getLong(KEY_UPDATE_AT, 0L)
        set(value) = sp.edit { putLong(KEY_UPDATE_AT, value) }

    var skippedVersion: String?
        get() = sp.getString(KEY_SKIP_VERSION, null)
        set(value) = sp.edit { putString(KEY_SKIP_VERSION, value) }

    /** Optional override for private-repo update checks / local testing. */
    var updateRepo: String
        get() = sp.getString(KEY_UPDATE_REPO, null) ?: BuildConfig.UPDATE_REPO
        set(value) = sp.edit { putString(KEY_UPDATE_REPO, value) }
    var updateApiBase: String?
        get() = sp.getString(KEY_UPDATE_API, null)
        set(value) = sp.edit { putString(KEY_UPDATE_API, value) }

    var updateToken: String?
        get() = sp.getString(KEY_UPDATE_TOKEN, null)
        set(value) = sp.edit { putString(KEY_UPDATE_TOKEN, value) }

    var ytdlpCheckedAt: Long
        get() = sp.getLong(KEY_YTDLP_AT, 0L)
        set(value) = sp.edit { putLong(KEY_YTDLP_AT, value) }

    var ytdlpWheelVersion: String?
        get() = sp.getString(KEY_YTDLP_VERSION, null)
        set(value) = sp.edit { putString(KEY_YTDLP_VERSION, value) }

    companion object {
        // Signed-in home feed; Hudl sends a signed-out user to login and then back here.
        const val DEFAULT_START = "https://www.hudl.com/home"
        private const val KEY_START = "start_url"
        private const val KEY_INTRO = "intro_shown"
        private const val KEY_UPDATE_AT = "update_checked_at"
        private const val KEY_SKIP_VERSION = "update_skipped"
        private const val KEY_UPDATE_REPO = "update_repo"
        private const val KEY_UPDATE_API = "update_api_base"
        private const val KEY_UPDATE_TOKEN = "update_token"
        private const val KEY_YTDLP_AT = "ytdlp_checked_at"
        private const val KEY_YTDLP_VERSION = "ytdlp_wheel_version"
    }
}
