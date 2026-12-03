package dev.opendungeon.feature.newstory.ui.start

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.feature.newstory.domain.PresetChoice
import dev.opendungeon.feature.newstory.domain.Renaming
import dev.opendungeon.feature.newstory.domain.StartScreen
import dev.opendungeon.feature.newstory.ui.R

/**
 * One text part, opened: for a part that comes from presets, the preset it is, as an ink button that opens them; then
 * its words, filling the page edge to edge, which open to be edited when tapped.
 */
@Composable
internal fun PartBody(screen: StartScreen.PartOpen, onIntent: (StartIntent) -> Unit) {
    val name = stringResource(screen.part.labelRes())
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack = { onIntent(StartIntent.Back) })
        PageTitle(name)
        screen.presets?.let { presets ->
            PresetButton(presets, onIntent, Modifier.padding(start = 20.dp, top = 16.dp))
            presets.renaming?.let { RenameDialog(it, onIntent) }
        }
        Words(
            text = screen.text,
            label = stringResource(R.string.edit_part, name),
            onClick = { onIntent(StartIntent.Edit) },
            modifier = Modifier.weight(1f).padding(top = 16.dp),
        )
    }
}

/** The words as they are, filling the rest of the page; all of it is the way into editing them. */
@Composable
internal fun Words(text: String, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .background(Paper.colors.card)
            .clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
    ) {
        if (text.isBlank()) {
            Icon(
                PaperIcons.Pen,
                contentDescription = null,
                tint = Paper.colors.faint,
                modifier = Modifier.align(Alignment.Center).size(28.dp),
            )
        } else {
            Text(
                text,
                style = Paper.type.cardText,
                color = Paper.colors.ink,
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 20.dp),
            )
        }
    }
}

/** The preset the part is, by name, as the ink button that lists the others. */
@Composable
private fun PresetButton(presets: PresetChoice, onIntent: (StartIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .background(colors.ink)
                .clickable(onClickLabel = stringResource(R.string.preset_presets), role = Role.Button) { open = true }
                .padding(start = 20.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                presets.selected?.name ?: stringResource(R.string.preset_custom),
                style = Paper.type.button,
                color = colors.onInk,
            )
            Icon(PaperIcons.Down, contentDescription = null, tint = colors.onInk, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.card) {
            presets.builtIn.forEach { preset ->
                PresetItem(preset, picked = preset == presets.selected, onIntent, onDone = { open = false })
            }
            if (presets.own.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.divider)
            }
            presets.own.forEach { preset ->
                PresetItem(preset, picked = preset == presets.selected, onIntent, onDone = { open = false })
            }
        }
    }
}

/** One preset in the menu; one of the player's own carries its pen and bin. */
@Composable
private fun PresetItem(preset: Preset, picked: Boolean, onIntent: (StartIntent) -> Unit, onDone: () -> Unit) {
    val colors = Paper.colors
    DropdownMenuItem(
        text = {
            Text(preset.name, style = Paper.type.body, color = if (picked) colors.ink else colors.inkSoft)
        },
        onClick = {
            onDone()
            onIntent(StartIntent.Pick(preset.id))
        },
        trailingIcon = if (preset.own) {
            {
                Row {
                    GhostIconButton(PaperIcons.Pen, stringResource(R.string.preset_rename, preset.name), onClick = {
                        onDone()
                        onIntent(StartIntent.Rename(preset.id))
                    })
                    GhostIconButton(PaperIcons.Bin, stringResource(R.string.preset_delete, preset.name), onClick = {
                        onDone()
                        onIntent(StartIntent.DeletePreset(preset.id))
                    })
                }
            }
        } else {
            null
        },
    )
}

/** The name of one of the player's presets, typed afresh; it keeps only once it can. */
@Composable
private fun RenameDialog(renaming: Renaming, onIntent: (StartIntent) -> Unit) {
    val field = rememberTextFieldState(renaming.name)
    val intents by rememberUpdatedState(onIntent)
    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collect { intents(StartIntent.TypeName(it)) }
    }
    AlertDialog(
        onDismissRequest = { onIntent(StartIntent.FinishRename(confirmed = false)) },
        containerColor = Paper.colors.card,
        title = {
            Text(
                stringResource(R.string.preset_rename, renaming.preset.name),
                style = Paper.type.cardName,
                color = Paper.colors.ink,
            )
        },
        text = {
            PaperField(
                state = field,
                label = stringResource(R.string.preset_name),
                underlined = true,
                singleLine = true,
                maxLength = Preset.MAX_NAME_LENGTH,
                onKeyboardAction = { onIntent(StartIntent.FinishRename(confirmed = true)) },
            )
        },
        confirmButton = {
            SheetButton(
                stringResource(R.string.preset_rename_save),
                onClick = { onIntent(StartIntent.FinishRename(confirmed = true)) },
                ink = true,
                enabled = renaming.canSave,
            )
        },
        dismissButton = {
            SheetButton(
                stringResource(R.string.editing_cancel),
                onClick = { onIntent(StartIntent.FinishRename(confirmed = false)) },
            )
        },
    )
}
