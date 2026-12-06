package dev.caleb.hudlgrab

/** Estimates time left from the percent rate over a sliding window. */
class EtaEstimator(private val windowMs: Long = 30_000) {
    private val samples = ArrayList<Pair<Long, Int>>()

    fun add(nowMs: Long, percent: Int?): Long? {
        if (percent != null) samples.add(nowMs to percent)
        samples.removeAll { nowMs - it.first > windowMs }
        if (samples.size < 2) return null
        val first = samples.first()
        val last = samples.last()
        val dt = last.first - first.first
        val dp = last.second - first.second
        if (dt < 5_000 || dp <= 0) return null
        return ((100 - last.second) * dt.toDouble() / dp).toLong().coerceAtLeast(0)
    }

    fun reset() {
        samples.clear()
    }
}

fun formatEta(ms: Long): String {
    val s = ms / 1000
    if (s < 60) return "~$s s left"
    val min = (ms + 30_000) / 60_000
    if (min < 60) return "~$min min left"
    val h = min / 60
    return "~$h h ${(min % 60).toString().padStart(2, '0')} min left"
}
