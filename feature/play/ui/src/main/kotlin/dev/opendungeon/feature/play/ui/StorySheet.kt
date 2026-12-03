package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StorySetup

/** The parts of a story under way that can be revised here, each one text. */
private enum class SetupPart { Instructions, Essentials }

/**
 * The story itself, on a sheet from the bottom: its AI instructions and plot essentials, to revise as it goes, and the
 * way to its people, places and lore. One part opens at a time, to its words alone; nothing changes until it is kept,
 * and from then on every beat follows the revision.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StorySheet(
    setup: SetupRevision,
    onKeep: (SetupRevision) -> Unit,
    onPeople: () -> Unit,
    onDismiss: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<SetupPart?>(null) }
    PaperSheet(onDismiss = onDismiss) {
        when (val part = open) {
            null -> Parts(setup, onOpen = { open = it }, onPeople = onPeople)
            else -> PartEditor(
                part = part,
                text = setup.textOf(part),
                onKeep = { text ->
                    onKeep(setup.with(part, text))
                    open = null
                },
                onCancel = { open = null },
            )
        }
    }
}

@Composable
private fun Parts(setup: SetupRevision, onOpen: (SetupPart) -> Unit, onPeople: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            stringResource(R.string.play_story),
            style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
            color = Paper.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        SetupPart.entries.forEach { part ->
            PartRow(part, setup.textOf(part), onClick = { onOpen(part) })
        }
        GhostTextButton(
            stringResource(R.string.play_people),
            onClick = onPeople,
            modifier = Modifier.padding(top = 8.dp).offset(x = (-12).dp),
        )
    }
}

/** A part by name over its first lines; all of it opens the part. */
@Composable
private fun PartRow(part: SetupPart, text: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(part.label()), style = Paper.type.label, color = Paper.colors.muted)
        if (text.isNotBlank()) {
            Text(
                text,
                style = Paper.type.body,
                color = Paper.colors.inkSoft,
                maxLines = PREVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** One part's words, alone on the sheet, with Cancel and Keep. */
@Composable
private fun PartEditor(part: SetupPart, text: String, onKeep: (String) -> Unit, onCancel: () -> Unit) {
    val field = rememberTextFieldState(text)
    val name = stringResource(part.label())
    Column(
        Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(name, style = Paper.type.label, color = Paper.colors.muted)
        PaperField(
            state = field,
            label = name,
            style = Paper.type.body.copy(lineHeight = 1.4.em),
            maxLength = part.maxLength,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 420.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
        ) {
            SheetButton(stringResource(R.string.play_cancel), onClick = onCancel)
            SheetButton(
                stringResource(R.string.play_setup_keep),
                onClick = { onKeep(field.text.toString()) },
                ink = true,
                enabled = field.text.toString() != text,
            )
        }
    }
}

private fun SetupPart.label(): Int = when (this) {
    SetupPart.Instructions -> R.string.play_setup_instructions
    SetupPart.Essentials -> R.string.play_setup_essentials
}

private val SetupPart.maxLength: Int
    get() = when (this) {
        SetupPart.Instructions -> StorySetup.MAX_INSTRUCTIONS_LENGTH
        SetupPart.Essentials -> StorySetup.MAX_ESSENTIALS_LENGTH
    }

private fun SetupRevision.textOf(part: SetupPart): String = when (part) {
    SetupPart.Instructions -> instructions
    SetupPart.Essentials -> essentials
}

private fun SetupRevision.with(part: SetupPart, text: String): SetupRevision = when (part) {
    SetupPart.Instructions -> copy(instructions = text)
    SetupPart.Essentials -> copy(essentials = text)
}

private const val PREVIEW_LINES = 3
