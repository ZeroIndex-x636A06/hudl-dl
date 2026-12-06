package dev.caleb.hudlgrab.ui

import android.net.Uri

object Routes {
    const val SIGNIN = "signin"
    const val HOME = "home"
    const val BROWSE_PATTERN = "browse?url={url}"
    const val PLAYER_PATTERN = "player/{videoKey}"

    fun browse(url: String? = null): String = if (url == null) "browse" else "browse?url=" + Uri.encode(url)

    fun player(videoKey: String): String = "player/" + Uri.encode(videoKey)
}
