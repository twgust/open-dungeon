package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story

/**
 * The story's premise, tone, setting and limits, to revise as the story goes, on a sheet from the bottom. Nothing
 * changes until it is kept; from then on every beat is written under the revised setup.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SetupSheet(setup: SetupRevision, onKeep: (SetupRevision) -> Unit, onDismiss: () -> Unit) {
    val colors = Paper.colors
    val premise = rememberTextFieldState(setup.premise)
    val tone = rememberTextFieldState(setup.tone)
    val setting = rememberTextFieldState(setup.setting)
    val note = rememberTextFieldState(setup.limits.note.orEmpty())
    var desire by rememberSaveable { mutableStateOf(setup.limits.desire) }
    var violence by rememberSaveable { mutableStateOf(setup.limits.violence) }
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
                stringResource(R.string.play_setup_title),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.play_setup_help), style = Paper.type.caption, color = colors.muted)
            SetupField(premise, R.string.play_setup_premise, R.string.play_setup_premise_hint, lines = true)
            SetupField(tone, R.string.play_setup_tone, R.string.play_setup_tone_hint)
            SetupField(setting, R.string.play_setup_setting, R.string.play_setup_setting_hint)
            Choices(R.string.play_setup_desire, ContentLimits.Desire.entries, desire, { it.label() }) { desire = it }
            Choices(R.string.play_setup_violence, ContentLimits.Violence.entries, violence, { it.label() }) {
                violence = it
            }
            SetupField(note, R.string.play_setup_limit_note, R.string.play_setup_limit_note_hint)
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.play_cancel), onClick = onDismiss)
                SheetButton(
                    stringResource(R.string.play_setup_keep),
                    onClick = {
                        onKeep(
                            SetupRevision(
                                premise = premise.text.toString(),
                                tone = tone.text.toString(),
                                setting = setting.text.toString(),
                                limits = ContentLimits(desire, violence, note.text.toString()),
                            ),
                        )
                    },
                    ink = true,
                )
            }
        }
    }
}

/** One choice in the player's words, under its name. */
@Composable
private fun SetupField(state: TextFieldState, label: Int, hint: Int, lines: Boolean = false) {
    val name = stringResource(label)
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(name, style = Paper.type.label, color = Paper.colors.muted)
        PaperField(
            state = state,
            label = name,
            placeholder = stringResource(hint),
            style = Paper.type.body.copy(lineHeight = 1.4.em),
            singleLine = !lines,
            maxLength = Story.MAX_SETUP_LENGTH,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().then(
                if (lines) Modifier.heightIn(min = 56.dp, max = 160.dp) else Modifier,
            ),
        )
    }
}

private fun ContentLimits.Desire.label(): Int = when (this) {
    ContentLimits.Desire.Unspoken -> R.string.play_setup_desire_unspoken
    ContentLimits.Desire.Close -> R.string.play_setup_desire_close
    ContentLimits.Desire.AllTheWay -> R.string.play_setup_desire_all_the_way
}

private fun ContentLimits.Violence.label(): Int = when (this) {
    ContentLimits.Violence.Offstage -> R.string.play_setup_violence_offstage
    ContentLimits.Violence.Felt -> R.string.play_setup_violence_felt
    ContentLimits.Violence.Shown -> R.string.play_setup_violence_shown
}
