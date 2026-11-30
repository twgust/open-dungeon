package dev.opendungeon.feature.cast.ui

import androidx.annotation.StringRes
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.OwnPill
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.feature.cast.domain.KnownSince
import dev.opendungeon.feature.cast.domain.NewKnowledge
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.Subject

/** The way to add to what [name] knows, at the foot of what they know, and the sheet it opens. */
@Composable
internal fun AddKnowledge(sheet: PersonSheet, name: String, onIntent: (PersonIntent) -> Unit) {
    var adding by rememberSaveable(sheet.id.value) { mutableStateOf(false) }
    OwnPill(
        if (sheet.you) {
            stringResource(R.string.cast_add_knowledge_you)
        } else {
            stringResource(R.string.cast_add_knowledge, name)
        },
        onClick = { adding = true },
        modifier = Modifier.padding(top = 16.dp),
    )
    if (adding) {
        KnowledgeSheet(
            sheet = sheet,
            name = name,
            onAdd = { knowledge ->
                onIntent(PersonIntent.AddKnowledge(knowledge))
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
}

/**
 * Something to add to what someone knows: its words, whom or what it is about, whether it is so or only their
 * belief, when they did not belong to the player's character, since when they know it, and whether to keep it
 * always in mind. What may be chosen is the sheet's to say.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KnowledgeSheet(sheet: PersonSheet, name: String, onAdd: (NewKnowledge) -> Unit, onDismiss: () -> Unit) {
    val colors = Paper.colors
    val words = rememberTextFieldState()

    /** The index of what it is about among the sheet's choices; [NOBODY] for nobody in particular. */
    var about by rememberSaveable { mutableIntStateOf(NOBODY) }
    var untrue by rememberSaveable { mutableStateOf(false) }
    var since by rememberSaveable { mutableStateOf(KnownSince.AllAlong) }
    var pinned by rememberSaveable { mutableStateOf(false) }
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
                if (sheet.you) {
                    stringResource(R.string.cast_knowledge_title_you)
                } else {
                    stringResource(R.string.cast_knowledge_title, name)
                },
                style = Paper.type.cardName,
                color = colors.ink,
            )
            PaperField(
                state = words,
                label = stringResource(R.string.cast_knowledge_words),
                placeholder = stringResource(R.string.cast_knowledge_words_hint),
                style = Paper.type.cardText,
                underlined = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth(),
            )
            Heading(R.string.cast_knowledge_about)
            Choices {
                sheet.aboutChoices.forEachIndexed { index, subject ->
                    ChoicePill(subject.name(), picked = about == index, onClick = { about = index })
                }
                ChoicePill(
                    stringResource(R.string.cast_knowledge_about_nobody),
                    picked = about == NOBODY,
                    onClick = { about = NOBODY },
                )
            }
            if (sheet.canBelieve) {
                Heading(R.string.cast_knowledge_so)
                Choices {
                    ChoicePill(
                        stringResource(R.string.cast_knowledge_true),
                        picked = !untrue,
                        onClick = { untrue = false },
                    )
                    ChoicePill(
                        stringResource(R.string.cast_knowledge_belief, name),
                        picked = untrue,
                        onClick = { untrue = true },
                    )
                }
                if (untrue) {
                    Text(
                        stringResource(R.string.cast_knowledge_belief_note, name),
                        style = Paper.type.caption,
                        color = colors.muted,
                    )
                }
            }
            Heading(R.string.cast_knowledge_since)
            Choices {
                ChoicePill(
                    stringResource(R.string.cast_knew_all_along),
                    picked = since == KnownSince.AllAlong,
                    onClick = { since = KnownSince.AllAlong },
                )
                ChoicePill(
                    stringResource(R.string.cast_learns_now),
                    picked = since == KnownSince.Now,
                    onClick = { since = KnownSince.Now },
                )
            }
            Choices {
                ChoicePill(stringResource(R.string.cast_knowledge_pin), picked = pinned, onClick = { pinned = !pinned })
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SheetButton(stringResource(R.string.cast_cancel), onClick = onDismiss)
                Spacer(Modifier.weight(1f))
                SheetButton(
                    stringResource(R.string.cast_knowledge_add),
                    onClick = {
                        val subject = sheet.aboutChoices.getOrNull(about)
                        onAdd(NewKnowledge(words.text.toString(), subject, untrue, since, pinned))
                    },
                    ink = true,
                    enabled = words.text.isNotBlank(),
                )
            }
        }
    }
}

@Composable
private fun Heading(
    @StringRes title: Int,
) {
    Text(
        stringResource(title),
        style = Paper.type.label,
        color = Paper.colors.muted,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun Choices(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        content()
    }
}

@Composable
private fun Subject.name(): String = when (this) {
    is Subject.Person -> name ?: stringResource(R.string.cast_someone)
    is Subject.Lore -> name
    Subject.World -> stringResource(R.string.cast_knowledge_about_nobody)
}

private const val NOBODY = -1
