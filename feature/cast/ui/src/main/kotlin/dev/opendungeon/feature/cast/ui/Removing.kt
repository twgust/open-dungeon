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

/** One way to remove something, for a bin that offers more than one, with what it means. */
internal data class RemoveWay(val title: String, val note: String, val onRemove: () -> Unit)

/**
 * The bin for something that can go in more than one way, such as a thing someone knows: they can forget it alone,
 * or it can never have been so for anyone. A bin with one way takes it at once, as [RemoveButton] does.
 */
@Composable
internal fun RemoveChoice(what: String?, ways: List<RemoveWay>, modifier: Modifier = Modifier) {
    val only = ways.singleOrNull()
    if (only != null) return RemoveButton(what, only.onRemove, modifier)
    var open by rememberSaveable { mutableStateOf(false) }
    Box(modifier) {
        RemoveButton(what, onRemove = { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = Paper.colors.card,
        ) {
            ways.forEach { way ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(way.title, style = Paper.type.button, color = Paper.colors.ink)
                            Text(way.note, style = Paper.type.caption, color = Paper.colors.muted)
                        }
                    },
                    onClick = {
                        open = false
                        way.onRemove()
                    },
                )
            }
        }
    }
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

/** "Struck from the story.", "Saga never knew it.", "The Old Mill taken off." */
@Composable
internal fun removedLabel(removed: Removed): String = when (removed) {
    Removed.Fact -> stringResource(R.string.cast_removed_fact)
    is Removed.Knowing -> removed.who?.let { stringResource(R.string.cast_removed_knowing, it) }
        ?: stringResource(R.string.cast_removed_knowing_someone)
    is Removed.Card -> stringResource(R.string.cast_removed_card, removed.name)
}
