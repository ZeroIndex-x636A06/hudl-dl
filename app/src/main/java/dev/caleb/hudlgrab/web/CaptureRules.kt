package dev.caleb.hudlgrab.web

object CaptureRules {
    fun normalizeHeaders(raw: Map<String, String>): Map<String, String> {
        val keep = setOf("cookie", "referer", "origin", "authorization", "user-agent")
        val out = HashMap<String, String>()
        raw.forEach { (k, v) ->
            val lk = k.lowercase()
            if (lk in keep || lk.startsWith("x-")) out[lk] = v
        }
        return out
    }
}
