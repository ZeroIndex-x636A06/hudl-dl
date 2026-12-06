package dev.caleb.hudlgrab.ui.common

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Softer top bar icons than Material's Rounded set: shapes drawn with a thick round-joined stroke so
 * every corner is rounded. Drawn in black; [androidx.compose.material3.Icon] tints them.
 */
object RoundIcons {
    private val ink = SolidColor(Color.Black)

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    private fun ImageVector.Builder.shape(d: String, stroke: Float, filled: Boolean = true) {
        addPath(
            pathData = addPathNodes(d),
            fill = if (filled) ink else null,
            stroke = ink,
            strokeLineWidth = stroke,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }

    val Home: ImageVector = icon("RoundHome") {
        shape("M12 4.8L19.2 10.7V18.4H14.8V14.4H9.2V18.4H4.8V10.7Z", stroke = 2.6f)
    }

    val Refresh: ImageVector = icon("RoundRefresh") {
        shape("M18.76 10.19A7 7 0 1 1 13.81 5.24", stroke = 2.5f, filled = false)
        shape("M16.9 6.07L14.1 2.62L12.75 7.65Z", stroke = 1.6f)
    }

    val MoreVert: ImageVector = icon("RoundMoreVert") {
        for (y in listOf(5.4f, 12f, 18.6f)) {
            addPath(
                pathData = addPathNodes("M12 ${y - 2.2f}a2.2 2.2 0 1 1 0 4.4a2.2 2.2 0 1 1 0-4.4Z"),
                fill = ink,
            )
        }
    }
}
