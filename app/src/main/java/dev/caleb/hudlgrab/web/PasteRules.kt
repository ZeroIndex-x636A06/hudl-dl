package dev.caleb.hudlgrab.web

import dev.caleb.hudlgrab.StreamClassifier
import dev.caleb.hudlgrab.StreamKind

/** Pure rules for the Paste link flow: what a typed or copied string should do. */
object PasteRules {
    fun parse(text: String): PasteAction {
        val t = text.trim()
        val kind = StreamClassifier.classify(t)
        if (kind != null && !StreamClassifier.isNoise(t)) return PasteAction.Download(t, kind)
        if (t.startsWith("http://") || t.startsWith("https://")) return PasteAction.Open(t)
        return PasteAction.Invalid
    }

    /** The first whitespace-separated token that starts with http:// or https://, if any. */
    fun clipboardUrl(text: String?): String? =
        text?.split(Regex("\\s+"))?.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
}

sealed interface PasteAction {
    data class Download(val url: String, val kind: StreamKind) : PasteAction
    data class Open(val url: String) : PasteAction
    data object Invalid : PasteAction
}
