package dev.caleb.hudlgrab.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caleb.hudlgrab.data.Mark
import dev.caleb.hudlgrab.player.PlayerMath
import dev.caleb.hudlgrab.ui.theme.Brand

class MarkActions(
    val onPrev: () -> Unit,
    val onNext: () -> Unit,
    val onTap: (Mark) -> Unit,
    val onEdit: (Mark) -> Unit,
    val onCommitLabel: (Mark, String) -> Unit,
    /** [onFailed] is called when nothing was deleted, so the row can spring back. */
    val onDelete: (Mark, onFailed: () -> Unit) -> Unit,
)

@Composable
fun MarksHeader(count: Int, actions: MarkActions) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("MARKS · $count", color = Brand.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.weight(1f))
        IconButton(onClick = actions.onPrev) { Icon(Icons.Filled.ChevronLeft, "Previous mark", tint = Brand.text) }
        IconButton(onClick = actions.onNext) { Icon(Icons.Filled.ChevronRight, "Next mark", tint = Brand.text) }
    }
}

/** Mark rows (or the empty hint) for use inside a LazyColumn. */
fun LazyListScope.markItems(marks: List<Mark>, positionMs: Long, editingId: Long?, actions: MarkActions) {
    if (marks.isEmpty()) {
        item(key = "empty") {
            Text("No marks yet. Tap + Mark to save a moment.", color = Brand.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    } else {
        val active = PlayerMath.activeMark(marks, positionMs)?.id
        items(marks, key = { it.id }) { mark ->
            MarkRow(mark, mark.id == active, editingId == mark.id, actions, Modifier.padding(bottom = 6.dp))
        }
    }
}

/**
 * Scrolls the row being edited into view, and again once the keyboard has opened and shrunk the list.
 * [indexOffset] is the number of list items before the first mark.
 */
@Composable
fun ScrollToEditing(state: LazyListState, marks: List<Mark>, editingId: Long?, indexOffset: Int) {
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    LaunchedEffect(editingId, imeOpen) {
        val i = marks.indexOfFirst { it.id == editingId }
        if (i >= 0) state.animateScrollToItem(i + indexOffset)
    }
}

@Composable
fun MarksPanel(
    marks: List<Mark>,
    positionMs: Long,
    editingId: Long?,
    actions: MarkActions,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ScrollToEditing(listState, marks, editingId, 0)
    Column(modifier) {
        MarksHeader(marks.size, actions)
        LazyColumn(Modifier.fillMaxSize(), state = listState) {
            markItems(marks, positionMs, editingId, actions)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarkRow(mark: Mark, active: Boolean, editing: Boolean, actions: MarkActions, rowModifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    lateinit var dismiss: SwipeToDismissBoxState
    dismiss = rememberSwipeToDismissBoxState(confirmValueChange = {
        if (it != SwipeToDismissBoxValue.Settled) actions.onDelete(mark) { scope.launch { dismiss.reset() } }
        true
    })
    SwipeToDismissBox(
        state = dismiss,
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 12.dp).background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(12.dp)),
                contentAlignment = if (dismiss.dismissDirection == SwipeToDismissBoxValue.StartToEnd) Alignment.CenterStart else Alignment.CenterEnd,
            ) { Icon(Icons.Filled.Delete, "Delete mark", tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.padding(horizontal = 8.dp)) }
        },
        modifier = rowModifier.padding(horizontal = 12.dp),
    ) {
        val accent = if (active) Brand.accent else Brand.text
        Row(
            Modifier
                .fillMaxWidth()
                .background(if (active) Color(0xFF2B2415) else Brand.surface, RoundedCornerShape(12.dp))
                .clickable(enabled = !editing) { actions.onTap(mark) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val time = if (mark.endMs != null) "${PlayerMath.formatTime(mark.startMs)} – ${PlayerMath.formatTime(mark.endMs)}" else PlayerMath.formatTime(mark.startMs)
            Text(time, color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                if (editing) {
                    MarkLabelField(mark.label, { actions.onCommitLabel(mark, it) })
                } else {
                    Text(
                        mark.label.ifEmpty { "Add label" },
                        color = if (mark.label.isEmpty()) Brand.muted else Brand.text,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clickable { actions.onEdit(mark) },
                    )
                }
            }
            if (mark.isPlay) Icon(Icons.Filled.Repeat, "Play loop", tint = accent, modifier = Modifier.size(20.dp))
        }
    }
}

