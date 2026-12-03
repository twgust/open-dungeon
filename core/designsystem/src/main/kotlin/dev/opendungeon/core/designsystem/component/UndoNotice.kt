package dev.opendungeon.core.designsystem.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper

/**
 * What was just removed, and the way to bring it back: "Story deleted. Undo". Shown while [message] is not `null`;
 * the last message stays in place as it fades out. Every removal in the app offers its undo this way, so none of
 * them needs to ask first. A notice with no [undo] only says what happened.
 */
@Composable
public fun UndoNotice(message: String?, undo: String?, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(message.orEmpty()) }
    if (message != null) shown = message
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                shown,
                style = Paper.type.caption.copy(fontSize = 13.sp),
                color = Paper.colors.faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).padding(start = 4.dp, end = 2.dp),
            )
            undo?.let { GhostTextButton(it, onClick = onUndo, emphasised = true) }
        }
    }
}
