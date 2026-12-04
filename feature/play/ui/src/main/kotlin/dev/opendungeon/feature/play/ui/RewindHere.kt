package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import kotlinx.coroutines.flow.drop

/**
 * Whether the player has just placed the caret in [field]: it moved while the words stayed as they were. Typing
 * puts it away again, so nothing floats under the line being written.
 */
@Composable
internal fun rememberCaretPlaced(field: TextFieldState): Boolean {
    var placed by remember(field) { mutableStateOf(false) }
    LaunchedEffect(field) {
        var words = field.text.toString()
        snapshotFlow { field.text.toString() to field.selection }.drop(1).collect { (now, _) ->
            placed = now == words
            words = now
        }
    }
    return placed
}

/**
 * The act of rewinding the story to the caret, floating just under it, clear of the caret's handle. [caret] is where
 * the caret stands within the field this is placed in.
 */
@Composable
internal fun RewindHere(caret: Rect, onClick: () -> Unit) {
    val colors = Paper.colors
    val gap = with(LocalDensity.current) { HANDLE_CLEARANCE.dp.roundToPx() }
    Popup(popupPositionProvider = remember(caret, gap) { UnderCaret(caret, gap) }) {
        Row(
            Modifier
                .heightIn(min = 36.dp)
                .clip(CircleShape)
                .background(colors.ink)
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PaperIcons.Rewind, contentDescription = null, tint = colors.onInk, modifier = Modifier.size(16.dp))
            Text(stringResource(R.string.play_rewind_to_here), style = Paper.type.pill, color = colors.onInk)
        }
    }
}

/**
 * Centred under [caret], kept within the field sideways; above the caret's line when there is no room below, as
 * at the bottom of the window.
 */
private class UnderCaret(private val caret: Rect, private val gap: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val centre = anchorBounds.left + caret.center.x.toInt() - popupContentSize.width / 2
        val x = centre.coerceAtMost(anchorBounds.right - popupContentSize.width).coerceAtLeast(anchorBounds.left)
        val below = anchorBounds.top + caret.bottom.toInt() + gap
        val above = anchorBounds.top + caret.top.toInt() - gap - popupContentSize.height
        val y = if (below + popupContentSize.height <= windowSize.height) below else above
        return IntOffset(x, y)
    }
}

/** Room under the caret for the handle the system draws there. */
private const val HANDLE_CLEARANCE = 30
