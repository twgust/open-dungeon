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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.OwnPill
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SealedSecret
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.feature.cast.domain.Author
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.PropertyLine
import dev.opendungeon.feature.cast.domain.TimeMark
import dev.opendungeon.feature.cast.domain.Verb

/**
 * What is true of them at the scrubbed point: every property under its own label, whatever they are, with
 * when it began and what it was. A tap opens it to change; anything can become a property.
 */
@Composable
internal fun NowTab(sheet: PersonSheet, onIntent: (PersonIntent) -> Unit) {
    val colors = Paper.colors

    /** The property being changed: its fact's id, [NEW] for one being added, `null` while none is. */
    var editing by rememberSaveable(sheet.id.value) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        if (sheet.now.isEmpty()) {
            Text(
                stringResource(R.string.cast_now_empty),
                style = Paper.type.caption,
                color = colors.muted,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        sheet.now.forEach { line ->
            // A spoiler is neither the player's to change nor to take out.
            val shown = line.value != null
            PropertyEntry(
                line,
                onClick = { editing = line.fact.value }.takeIf { shown },
                onRemove = { onIntent(PersonIntent.NeverSo(line.fact)) }.takeIf { shown },
            )
            HorizontalDivider(color = colors.divider)
        }
        OwnPill(
            stringResource(R.string.cast_add_property),
            onClick = { editing = NEW },
            modifier = Modifier.padding(top = 16.dp),
        )
    }
    val open = editing
    if (open != null) {
        val line = sheet.now.firstOrNull { it.fact.value == open }
        if (open == NEW || line != null) {
            PropertySheet(
                line = line,
                suggestions = sheet.suggestedLabels,
                onSet = { label, value, verb ->
                    onIntent(PersonIntent.SetProperty(label, value, verb))
                    editing = null
                },
                onRetract = line?.let { held ->
                    {
                        onIntent(PersonIntent.NeverSo(held.fact))
                        editing = null
                    }
                },
                onDismiss = { editing = null },
            )
        }
    }
}

@Composable
private fun PropertyEntry(line: PropertyLine, onClick: (() -> Unit)?, onRemove: (() -> Unit)?) {
    val colors = Paper.colors
    val details = listOfNotNull(
        sinceLabel(line.since),
        when (line.by) {
            Author.Creation -> null
            Author.Story -> stringResource(R.string.cast_by_story)
            Author.Player -> stringResource(R.string.cast_by_you)
        },
        line.before.firstOrNull()?.let {
            stringResource(
                R.string.cast_was,
                it.value ?: stringResource(R.string.cast_spoiler),
            )
        },
    )
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            line.label.uppercase(),
            style = Paper.type.label,
            color = colors.muted,
            modifier = Modifier.width(88.dp).padding(vertical = 12.dp),
        )
        Column(Modifier.weight(1f).padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val value = line.value
            if (value != null) {
                Text(value, style = Paper.type.cardText, color = colors.ink)
            } else {
                SealedSecret(stringResource(R.string.cast_spoiler), Modifier.padding(top = 6.dp, bottom = 4.dp))
            }
            Text(details.joinToString("  ·  "), style = Paper.type.caption, color = colors.muted)
        }
        onRemove?.let { RemoveButton(line.label, onRemove = it, modifier = Modifier.align(Alignment.CenterVertically)) }
    }
}

/** "from the start", or "since Sunday noon · beat 3". */
@Composable
internal fun sinceLabel(mark: TimeMark): String = if (mark.isStart) {
    stringResource(
        R.string.cast_since_start,
    )
} else {
    stringResource(R.string.cast_since, timeLabel(mark))
}

/**
 * Changing one property, or adding one when [line] is `null`: its value, its label too when it is new, and how
 * the change is meant. Both ways are always offered, since they tell different stories; from now on comes first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PropertySheet(
    line: PropertyLine?,
    suggestions: List<String>,
    onSet: (label: String, value: String, verb: Verb) -> Unit,
    onRetract: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = Paper.colors
    val label = rememberTextFieldState(line?.label.orEmpty())
    val value = rememberTextFieldState(line?.value.orEmpty())
    val ready = label.text.isNotBlank() && value.text.isNotBlank() && value.text.toString() != line?.value
    val set = { verb: Verb -> onSet(label.text.toString(), value.text.toString(), verb) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.hairline) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (line == null) {
                val name = stringResource(R.string.cast_property_label)
                Text(name, style = Paper.type.label, color = colors.muted)
                PaperField(
                    state = label,
                    label = name,
                    placeholder = stringResource(R.string.cast_property_label_hint),
                    style = Paper.type.cardName,
                    underlined = true,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (suggestions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        suggestions.forEach { suggestion ->
                            ChoicePill(
                                suggestion,
                                picked = label.text.toString() == suggestion,
                                onClick = { label.setTextAndPlaceCursorAtEnd(suggestion) },
                                style = Paper.type.button,
                            )
                        }
                    }
                }
            } else {
                Text(line.label.uppercase(), style = Paper.type.label, color = colors.muted)
            }
            val valueName = stringResource(R.string.cast_property_value)
            if (line == null) Text(valueName, style = Paper.type.label, color = colors.muted)
            PaperField(
                state = value,
                label = if (line == null) valueName else line.label,
                style = Paper.type.cardName,
                underlined = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Way(R.string.cast_from_now_on, R.string.cast_from_now_on_note, ink = true, enabled = ready) {
                set(Verb.FromNowOn)
            }
            Way(R.string.cast_fix_record, R.string.cast_fix_record_note, ink = false, enabled = ready) {
                set(Verb.FixTheRecord)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                onRetract?.let { GhostTextButton(stringResource(R.string.cast_never_so), onClick = it) }
                Spacer(Modifier.weight(1f))
                SheetButton(stringResource(R.string.cast_cancel), onClick = onDismiss)
            }
        }
    }
}

/** One way to mean a change, the button and what it means beside it. */
@Composable
internal fun Way(
    @StringRes title: Int,
    @StringRes note: Int,
    ink: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SheetButton(
            stringResource(title),
            onClick = onClick,
            ink = ink,
            enabled = enabled,
            modifier = Modifier.width(150.dp),
        )
        Text(
            stringResource(note),
            style = Paper.type.caption,
            color = Paper.colors.muted,
            modifier = Modifier.weight(1f),
        )
    }
}

private const val NEW = ""
