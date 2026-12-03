package dev.opendungeon.feature.cast.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.feature.cast.domain.Removed

/*
 * Removing in place, alike on every cast screen: a bin at the end of what can go, which takes it at once, and a
 * line at the foot of the screen that offers it back for a few seconds. Nothing asks first, since nothing is lost.
 */

/** The bin at the end of a line: takes [what] out at once. */
@Composable
internal fun RemoveButton(what: String?, onRemove: () -> Unit, modifier: Modifier = Modifier) {
    GhostIconButton(
        PaperIcons.Bin,
        what?.let { stringResource(R.string.cast_remove, it) } ?: stringResource(R.string.cast_remove_this),
        onClick = onRemove,
        modifier = modifier,
        iconSize = 18,
    )
}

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
