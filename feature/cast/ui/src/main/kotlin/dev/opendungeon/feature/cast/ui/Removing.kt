package dev.opendungeon.feature.cast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.feature.cast.domain.Removed

/*
 * Removing, alike on every cast screen: what is taken out goes at once, and a line at the foot of the screen offers it
 * back for a few seconds. Nothing asks first, since nothing is lost.
 */

/** The foot of a cast screen while something just removed is offered back; nothing at all meanwhile. */
@Composable
internal fun UndoBar(removed: Removed?, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    UndoNotice(
        message = removed?.let { removedLabel(it) },
        undo = stringResource(R.string.cast_undo),
        onUndo = onUndo,
        modifier = modifier
            .fillMaxWidth()
            .background(Paper.colors.paper)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

/** "The Old Mill taken off." */
@Composable
internal fun removedLabel(removed: Removed): String = when (removed) {
    is Removed.Card -> stringResource(R.string.cast_removed_card, removed.name)
}
