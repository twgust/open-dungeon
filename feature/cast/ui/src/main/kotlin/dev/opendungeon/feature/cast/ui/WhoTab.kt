package dev.opendungeon.feature.cast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.CardLine
import dev.opendungeon.core.designsystem.component.CharacterCard
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SealedSecret
import dev.opendungeon.domain.story.Character
import dev.opendungeon.feature.cast.domain.CardText
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.ShownSecret

/** Who they are: the card as written, edited in place, and their secret as far as it may be seen. */
@Composable
internal fun WhoTab(sheet: PersonSheet, onIntent: (PersonIntent) -> Unit) {
    var editing by rememberSaveable(sheet.id.value) { mutableStateOf(false) }
    val form = remember(editing) { CardForm(CardText.of(sheet.card)) }
    CharacterCard(
        label = stringResource(R.string.cast_card),
        editing = editing,
        onToggleEdit = {
            if (editing) onIntent(PersonIntent.SaveCard(form.text()))
            editing = !editing
        },
        editLabel = stringResource(R.string.cast_edit_card),
        doneLabel = stringResource(R.string.cast_done),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (editing) CardFields(form) else CardLines(sheet.card)
        Secret(sheet.secret)
    }
}

@Composable
private fun CardLines(card: Character) {
    val text = CardText.of(card)
    val lines = listOf(
        R.string.cast_line_personality to text.personality,
        R.string.cast_line_wants to text.wants,
        R.string.cast_line_flaw to text.flaw,
        R.string.cast_line_good_at to text.goodAt,
        R.string.cast_line_speech to text.speech,
        R.string.cast_line_says to card.voice.examples.joinToString("\n") { "“$it”" },
        R.string.cast_line_tics to text.tics,
        R.string.cast_line_never_says to text.neverSays,
        R.string.cast_line_habits to text.habits,
        R.string.cast_line_looks to card.features.joinToString("\n") { it.text },
    ).filter { (_, value) -> value.isNotBlank() }
    Column(Modifier.padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (lines.isEmpty()) {
            Text(stringResource(R.string.cast_empty_card), style = Paper.type.caption, color = Paper.colors.muted)
        }
        lines.forEach { (label, value) ->
            CardLine(stringResource(label), labelWidth = LABEL_WIDTH) {
                Text(value, style = Paper.type.cardText, color = Paper.colors.ink)
            }
        }
    }
}

/** The card as fields, one per line of it; what is typed stays as typed until the pen says done. */
@Composable
private fun CardFields(form: CardForm) {
    Column(Modifier.padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Field(R.string.cast_line_name, form.name, words = true)
        Field(R.string.cast_line_role, form.role)
        Field(R.string.cast_line_personality, form.personality, hint = R.string.cast_hint_commas)
        Field(R.string.cast_line_wants, form.wants)
        Field(R.string.cast_line_flaw, form.flaw)
        Field(R.string.cast_line_good_at, form.goodAt)
        Field(R.string.cast_line_speech, form.speech)
        Field(R.string.cast_line_says, form.says, hint = R.string.cast_hint_lines)
        Field(R.string.cast_line_tics, form.tics, hint = R.string.cast_hint_commas)
        Field(R.string.cast_line_never_says, form.neverSays, hint = R.string.cast_hint_commas)
        Field(R.string.cast_line_habits, form.habits, hint = R.string.cast_hint_habits)
        Field(R.string.cast_line_looks, form.looks, hint = R.string.cast_hint_looks)
    }
}

@Composable
private fun Field(
    @StringRes label: Int,
    state: TextFieldState,
    @StringRes hint: Int? = null,
    words: Boolean = false,
) {
    val name = stringResource(label)
    CardLine(name, labelWidth = LABEL_WIDTH) {
        PaperField(
            state = state,
            label = name,
            placeholder = hint?.let { stringResource(it) },
            style = Paper.type.cardText,
            underlined = true,
            keyboardOptions = KeyboardOptions(
                capitalization = if (words) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Secret(secret: ShownSecret) {
    if (secret == ShownSecret.None) return
    val colors = Paper.colors
    val label = stringResource(R.string.cast_line_secret)
    Column(Modifier.padding(top = 6.dp, end = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CardLine(label, labelWidth = LABEL_WIDTH) {
            when (secret) {
                is ShownSecret.Shown -> Text(secret.text, style = Paper.type.cardText, color = colors.ink)
                else -> SealedSecret(stringResource(R.string.cast_secret_sealed))
            }
        }
        if (secret == ShownSecret.Sealed || (secret as? ShownSecret.Shown)?.sealed == true) {
            Text(stringResource(R.string.cast_secret_sealed_note), style = Paper.type.caption, color = colors.muted)
        }
    }
}

/** The edit form's fields, each filled from the card as it was when editing began. */
private class CardForm(start: CardText) {
    val name = TextFieldState(start.name)
    val role = TextFieldState(start.role)
    val personality = TextFieldState(start.personality)
    val wants = TextFieldState(start.wants)
    val flaw = TextFieldState(start.flaw)
    val goodAt = TextFieldState(start.goodAt)
    val speech = TextFieldState(start.speech)
    val says = TextFieldState(start.says)
    val tics = TextFieldState(start.tics)
    val neverSays = TextFieldState(start.neverSays)
    val habits = TextFieldState(start.habits)
    val looks = TextFieldState(start.looks)

    fun text(): CardText = CardText(
        name = name.text.toString(),
        role = role.text.toString(),
        personality = personality.text.toString(),
        wants = wants.text.toString(),
        flaw = flaw.text.toString(),
        goodAt = goodAt.text.toString(),
        speech = speech.text.toString(),
        says = says.text.toString(),
        tics = tics.text.toString(),
        neverSays = neverSays.text.toString(),
        habits = habits.text.toString(),
        looks = looks.text.toString(),
    )
}

private val LABEL_WIDTH = 78.dp
