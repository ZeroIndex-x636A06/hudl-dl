package dev.caleb.hudlgrab

import android.annotation.SuppressLint
import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton

class StreamSheet(
    private val activity: Activity,
    private val onAction: (FoundStream, Action) -> Unit,
) {
    enum class Action { COPY, SHARE, DOWNLOAD }

    private val dialog = BottomSheetDialog(activity)
    private val adapter = Adapter()
    private val empty: TextView

    val isShowing: Boolean get() = dialog.isShowing

    init {
        // A dialog's content view has no parent to inflate against.
        @SuppressLint("InflateParams")
        val view = LayoutInflater.from(activity).inflate(R.layout.sheet_streams, null, false)
        val list = view.findViewById<RecyclerView>(R.id.list)
        list.layoutManager = LinearLayoutManager(activity)
        list.adapter = adapter
        empty = view.findViewById(R.id.empty)
        dialog.setContentView(view)
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.behavior.skipCollapsed = true
    }

    fun show(items: List<FoundStream>) {
        update(items)
        if (!dialog.isShowing) dialog.show()
    }

    @SuppressLint("NotifyDataSetChanged") // at most 60 rows; the whole list changes together
    fun update(items: List<FoundStream>) {
        adapter.items = items
        adapter.notifyDataSetChanged()
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    fun dismiss() = dialog.dismiss()

    private inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        var items: List<FoundStream> = emptyList()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_stream, parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            private val kind: TextView = view.findViewById(R.id.kind)
            private val meta: TextView = view.findViewById(R.id.meta)
            private val age: TextView = view.findViewById(R.id.age)
            private val name: TextView = view.findViewById(R.id.name)
            private val url: TextView = view.findViewById(R.id.url)
            private val copy: MaterialButton = view.findViewById(R.id.copy)
            private val share: MaterialButton = view.findViewById(R.id.share)
            private val download: MaterialButton = view.findViewById(R.id.download)

            fun bind(s: FoundStream) {
                kind.text = if (s.kind == StreamKind.HLS) "HLS" else "MP4"
                meta.text = listOf(
                    s.host.ifBlank { "unknown host" },
                    if (s.kind == StreamKind.HLS) "adaptive" else "direct",
                    if (s.hasToken) "signed" else "open",
                ).joinToString("  •  ")
                age.text = relativeAge(s.foundAt)
                name.text = s.pageTitle.ifBlank { s.fileName.ifBlank { "Video stream" } }
                url.text = s.url.substringAfter("://").substringBefore('?')

                copy.setOnClickListener { onAction(s, Action.COPY) }
                share.setOnClickListener { onAction(s, Action.SHARE) }
                download.setOnClickListener { onAction(s, Action.DOWNLOAD) }
                itemView.setOnLongClickListener {
                    onAction(s, Action.COPY)
                    true
                }
            }
        }
    }

    private fun relativeAge(ms: Long): String {
        val delta = System.currentTimeMillis() - ms
        return when {
            delta < 5_000 -> "just now"
            delta < 60_000 -> "${delta / 1000}s ago"
            delta < 3_600_000 -> "${delta / 60_000}m ago"
            else -> "${delta / 3_600_000}h ago"
        }
    }
}
