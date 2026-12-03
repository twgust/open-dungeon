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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.feature.cast.domain.Removed

/** One card on the people list: its name, what it is and its description, with the bin that takes it off. */
@Composable
internal fun LoreEntry(card: LoreCard, onClick: () -> Unit, onTakeOff: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LoreSummary(card, Modifier.weight(1f))
        RemoveButton(card.name, onRemove = onTakeOff)
    }
}

@Composable
private fun LoreSummary(card: LoreCard, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Column(modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                card.name,
                style = Paper.type.cardName,
                color = colors.ink,
                modifier = Modifier.weight(1f, fill = false),
            )
            Text(stringResource(card.kind.label).uppercase(), style = Paper.type.label, color = colors.muted)
        }
        card.description?.let { Text(it, style = Paper.type.cardText, color = colors.lead, maxLines = 2) }
    }
}

/** Writing a lore card, or a new one when [card] is `null`: what it is, its name, and the rest in its own words. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LoreSheet(
    card: LoreCard?,
    onPut: (kind: LoreKind, name: String, about: String) -> Unit,
    onTakeOff: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Paper.colors
    var kind by rememberSaveable { mutableStateOf(card?.kind ?: LoreKind.Place) }
    val name = rememberTextFieldState(card?.name.orEmpty())
    val written = card?.let(CardText::about).orEmpty()
    val about = rememberTextFieldState(written)
    val changed = card == null || kind != card.kind || name.text.toString().trim() != card.name ||
        about.text.toString().trim() != written
    PaperSheet(onDismiss = onDismiss) {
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
                about,
                LoreCard.MAX_DESCRIPTION_LENGTH + LoreCard.MAX_TRIGGERS_LENGTH,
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
                    onClick = { onPut(kind, name.text.toString(), about.text.toString()) },
                    ink = true,
                    enabled = name.text.isNotBlank() && changed,
                )
            }
        }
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
