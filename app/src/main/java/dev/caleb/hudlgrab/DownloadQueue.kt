package dev.caleb.hudlgrab

data class QueueItem(
    val key: String,
    val stream: FoundStream,
    val url: String,
    val title: String,
    val forceYtDlp: Boolean,
    /** True if it waited behind another item. */
    val queued: Boolean,
)

sealed interface Enqueue {
    data object Started : Enqueue
    data class Queued(val position: Int) : Enqueue
    data object Duplicate : Enqueue
}

/** FIFO download queue. Not thread-safe: use from one thread (the service's main thread). */
class DownloadQueue {
    var current: QueueItem? = null
        private set
    private val _waiting = ArrayList<QueueItem>()
    val waiting: List<QueueItem> get() = _waiting.toList()

    private var started = 0

    /** Items started in the current run, the current one included. */
    val position: Int get() = started
    val total: Int get() = started + _waiting.size

    fun enqueue(item: QueueItem): Enqueue {
        if (item.key in busyKeys()) return Enqueue.Duplicate
        if (current == null) {
            current = item.copy(queued = false)
            started = 1
            return Enqueue.Started
        }
        _waiting.add(item.copy(queued = true))
        return Enqueue.Queued(_waiting.size)
    }

    /** Waiting items only; the current item is cancelled, not removed. */
    fun remove(key: String): Boolean = _waiting.removeAll { it.key == key }

    fun advance(): QueueItem? {
        current = null
        if (_waiting.isEmpty()) {
            started = 0
            return null
        }
        current = _waiting.removeAt(0).copy(queued = true)
        started++
        return current
    }

    fun busyKeys(): Set<String> = buildSet {
        current?.let { add(it.key) }
        _waiting.forEach { add(it.key) }
    }
}
