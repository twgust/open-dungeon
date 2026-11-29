package dev.opendungeon.feature.cast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.feature.cast.domain.Author
import dev.opendungeon.feature.cast.domain.LoreFact
import dev.opendungeon.feature.cast.domain.LoreRow
import dev.opendungeon.feature.cast.domain.Removed
import dev.opendungeon.feature.cast.domain.Verb

/**
 * One card on the people list: its name, what it is, its description and how much the story has made true of it,
 * with the bin that takes it off.
 */
@Composable
internal fun LoreEntry(row: LoreRow, onClick: () -> Unit, onTakeOff: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LoreSummary(row, Modifier.weight(1f))
        RemoveButton(row.card.name, onRemove = onTakeOff)
    }
}

@Composable
private fun LoreSummary(row: LoreRow, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Column(modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                row.card.name,
                style = Paper.type.cardName,
                color = colors.ink,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(stringResource(row.card.kind.label).uppercase(), style = Paper.type.label, color = colors.muted)
        }
        row.card.description?.let { Text(it, style = Paper.type.cardText, color = colors.lead, maxLines = 2) }
        val holding = row.facts.count { it.until == null }
        if (holding > 0) {
            Text(
                pluralStringResource(R.plurals.cast_lore_known, holding, holding),
                style = Paper.type.caption,
                color = colors.muted,
            )
        }
    }
}

/**
 * Writing a lore card, or a new one when [row] is `null`: what it is, its name and description. An existing card
 * also lists what the story has made true of it, each to take out, and takes a note of the player's own. [removed]
 * is what was just taken out, offered back in the sheet, since the sheet covers the screen's own offer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoreSheet(
    row: LoreRow?,
    onPut: (kind: LoreKind, name: String, description: String) -> Unit,
    onNote: (text: String, verb: Verb) -> Unit,
    onNeverSo: (FactId) -> Unit,
    onTakeOff: () -> Unit,
    removed: Removed?,
    onUndo: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Paper.colors
    val card = row?.card
    var kind by rememberSaveable { mutableStateOf(card?.kind ?: LoreKind.Place) }
    val name = rememberTextFieldState(card?.name.orEmpty())
    val description = rememberTextFieldState(card?.description.orEmpty())
    val changed = card == null || kind != card.kind || name.text.toString().trim() != card.name ||
        description.text.toString().trim() != card.description.orEmpty()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.hairline) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                card?.name ?: stringResource(R.string.cast_lore_new),
                style = Paper.type.cardName,
                color = colors.ink,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LoreKind.entries.forEach { each ->
                    ChoicePill(
                        stringResource(each.label),
                        picked = kind == each,
                        onClick = { kind = each },
                        style = Paper.type.button,
                    )
                }
            }
            CardField(
                R.string.cast_lore_name,
                R.string.cast_lore_name_hint,
                name,
                LoreCard.MAX_NAME_LENGTH,
                single = true,
            )
            CardField(
                R.string.cast_lore_about,
                R.string.cast_lore_about_hint,
                description,
                LoreCard.MAX_DESCRIPTION_LENGTH,
                single = false,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (card != null) GhostTextButton(stringResource(R.string.cast_lore_remove), onClick = onTakeOff)
                Spacer(Modifier.weight(1f))
                SheetButton(
                    stringResource(if (card == null) R.string.cast_add else R.string.cast_lore_save),
                    onClick = { onPut(kind, name.text.toString(), description.text.toString()) },
                    ink = true,
                    enabled = name.text.isNotBlank() && changed,
                )
            }
            if (row != null) Facts(row.facts, onNote, onNeverSo, removed, onUndo)
        }
    }
}

/** What the story has made true of a card, each to take out, and a note of the player's own to add. */
@Composable
private fun Facts(
    facts: List<LoreFact>,
    onNote: (text: String, verb: Verb) -> Unit,
    onNeverSo: (FactId) -> Unit,
    removed: Removed?,
    onUndo: () -> Unit,
) {
    val colors = Paper.colors
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 8.dp))
        Text(stringResource(R.string.cast_lore_facts), style = Paper.type.label, color = colors.muted)
        if (facts.isEmpty()) {
            Text(stringResource(R.string.cast_lore_no_facts), style = Paper.type.caption, color = colors.muted)
        }
        facts.forEach { fact -> FactLine(fact, onNeverSo = { onNeverSo(fact.fact) }) }
        UndoNotice(removed?.let { removedLabel(it) }, stringResource(R.string.cast_undo), onUndo)
        val note = rememberTextFieldState()
        val ready = note.text.isNotBlank()
        val write = { verb: Verb ->
            onNote(note.text.toString(), verb)
            note.clearText()
        }
        CardField(
            R.string.cast_lore_note,
            R.string.cast_lore_note_hint,
            note,
            LoreCard.MAX_DESCRIPTION_LENGTH,
            single = false,
        )
        Way(R.string.cast_from_now_on, R.string.cast_lore_from_now_on_note, ink = true, enabled = ready) {
            write(Verb.FromNowOn)
        }
        Way(R.string.cast_fix_record, R.string.cast_lore_always_note, ink = false, enabled = ready) {
            write(Verb.FixTheRecord)
        }
    }
}

/** A fact of a card: its words, struck through once no longer true, and since when, by whom. */
@Composable
private fun FactLine(fact: LoreFact, onNeverSo: () -> Unit) {
    val colors = Paper.colors
    val details = listOfNotNull(
        sinceLabel(fact.since),
        fact.until?.let { stringResource(R.string.cast_lore_until, timeLabel(it)) },
        when (fact.by) {
            Author.Creation -> null
            Author.Story -> stringResource(R.string.cast_by_story)
            Author.Player -> stringResource(R.string.cast_by_you)
        },
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                fact.text,
                style = Paper.type.cardText.copy(
                    textDecoration = if (fact.until != null) TextDecoration.LineThrough else null,
                ),
                color = if (fact.until != null) colors.muted else colors.ink,
            )
            Text(details.joinToString("  ·  "), style = Paper.type.caption, color = colors.muted)
        }
        RemoveButton(fact.text, onRemove = onNeverSo)
    }
}

@Composable
private fun CardField(
    @StringRes label: Int,
    @StringRes hint: Int,
    state: TextFieldState,
    limit: Int,
    single: Boolean,
) {
    val name = stringResource(label)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name, style = Paper.type.label, color = Paper.colors.muted)
        PaperField(
            state = state,
            label = name,
            placeholder = stringResource(hint),
            style = if (single) Paper.type.cardName else Paper.type.cardText,
            underlined = true,
            singleLine = single,
            maxLength = limit,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = if (single) ImeAction.Next else ImeAction.Default,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@get:StringRes
internal val LoreKind.label: Int
    get() = when (this) {
        LoreKind.Place -> R.string.cast_lore_place
        LoreKind.Thing -> R.string.cast_lore_thing
        LoreKind.Group -> R.string.cast_lore_group
        LoreKind.Lore -> R.string.cast_lore_lore
    }
