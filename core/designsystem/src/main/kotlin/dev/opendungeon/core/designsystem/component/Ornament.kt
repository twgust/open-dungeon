package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper

/**
 * A printer's mark between two passages: a small diamond with a hairline either side that fades out, the way a book
 * sets a break inside a chapter.
 */
@Composable
public fun Ornament(modifier: Modifier = Modifier) {
    val color = Paper.colors.dashed
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = ORNAMENT_WIDTH.dp, height = ORNAMENT_HEIGHT.dp)) {
            val middle = Offset(size.width / 2, size.height / 2)
            val half = size.height / 2
            val gap = half * GAP_FACTOR
            val stroke = 1.dp.toPx()
            drawLine(
                brush = Brush.horizontalGradient(listOf(Color.Transparent, color), endX = middle.x - gap),
                start = Offset(0f, middle.y),
                end = Offset(middle.x - gap, middle.y),
                strokeWidth = stroke,
            )
            drawLine(
                brush = Brush.horizontalGradient(listOf(color, Color.Transparent), startX = middle.x + gap),
                start = Offset(middle.x + gap, middle.y),
                end = Offset(size.width, middle.y),
                strokeWidth = stroke,
            )
            val diamond = Path().apply {
                moveTo(middle.x, middle.y - half)
                lineTo(middle.x + half, middle.y)
                lineTo(middle.x, middle.y + half)
                lineTo(middle.x - half, middle.y)
                close()
            }
            drawPath(diamond, color)
        }
    }
}

private const val ORNAMENT_WIDTH = 96
private const val ORNAMENT_HEIGHT = 7
private const val GAP_FACTOR = 2.2f
