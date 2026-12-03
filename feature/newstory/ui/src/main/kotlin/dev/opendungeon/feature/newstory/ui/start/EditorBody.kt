package dev.opendungeon.feature.newstory.ui.start

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.feature.newstory.domain.EditTarget
import dev.opendungeon.feature.newstory.domain.StartScreen
import dev.opendungeon.feature.newstory.ui.R

/**
 * One text, edited in full: what is being edited, quietly at the top, Cancel and Save, which waits until there is a
 * change worth keeping, and the words filling the page. Cancelling a change asks first.
 */
@Composable
internal fun EditorBody(screen: StartScreen.Editing, onIntent: (StartIntent) -> Unit) {
    // The field owns the typing; the text it was opened with only seeds it.
    val field = rememberTextFieldState(screen.text)
    val focus = remember { FocusRequester() }
    val intents by rememberUpdatedState(onIntent)
    LaunchedEffect(field) {
        focus.requestFocus()
        snapshotFlow { field.text.toString() }.collect { intents(StartIntent.Type(it)) }
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(start = 8.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            GhostIconButton(PaperIcons.Close, stringResource(R.string.editing_cancel), onClick = {
                onIntent(StartIntent.Cancel)
            })
            Text(
                title(screen.target),
                style = Paper.type.label,
                color = Paper.colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (screen.canDelete) {
                GhostIconButton(PaperIcons.Bin, stringResource(R.string.editing_delete_card), onClick = {
                    onIntent(StartIntent.DeleteCard)
                })
            }
            SheetButton(
                stringResource(R.string.editing_save),
                onClick = { onIntent(StartIntent.Save) },
                ink = true,
                enabled = screen.canSave,
            )
        }
        PaperField(
            state = field,
            label = stringResource(R.string.editing_text),
            style = Paper.type.cardText,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 12.dp)
                .focusRequester(focus),
        )
    }
    if (screen.confirmingDiscard) DiscardDialog(onIntent)
}

/** What is being edited, as the top of the page names it: "Editing Default", "New place". */
@Composable
private fun title(target: EditTarget): String = when (target) {
    is EditTarget.Part -> stringResource(R.string.editing, target.basedOn ?: stringResource(target.part.labelRes()))
    is EditTarget.Card -> {
        val kind = stringResource(target.kind.labelRes())
        if (target.ref == null) {
            stringResource(R.string.editing_new, kind.lowercase())
        } else {
            stringResource(R.string.editing, kind.lowercase())
        }
    }
}

@Composable
private fun DiscardDialog(onIntent: (StartIntent) -> Unit) {
    AlertDialog(
        onDismissRequest = { onIntent(StartIntent.Discard(confirmed = false)) },
        containerColor = Paper.colors.card,
        title = { Text(stringResource(R.string.discard_title), style = Paper.type.cardName, color = Paper.colors.ink) },
        confirmButton = {
            SheetButton(
                stringResource(R.string.discard_confirm),
                onClick = { onIntent(StartIntent.Discard(confirmed = true)) },
                ink = true,
            )
        },
        dismissButton = {
            SheetButton(
                stringResource(R.string.discard_keep),
                onClick = { onIntent(StartIntent.Discard(confirmed = false)) },
            )
        },
    )
}
