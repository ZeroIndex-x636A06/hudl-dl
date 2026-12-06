package dev.caleb.hudlgrab

/** Where saved videos live. New saves go to [MOVIES] / [DOWNLOADS]; the library also reads [LEGACY]. */
object SaveFolders {
    const val MOVIES = "Movies/Hudl-dl/"
    const val DOWNLOADS = "Download/Hudl-dl/"
    val LEGACY: List<String> = listOf("Movies/HudlGrab/", "Download/HudlGrab/")
    val ALL: List<String> = listOf(MOVIES, DOWNLOADS) + LEGACY
    const val DIR_NAME = "Hudl-dl"
}
