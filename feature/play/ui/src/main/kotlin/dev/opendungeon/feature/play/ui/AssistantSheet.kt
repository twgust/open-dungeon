package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.assistant.AssistantLine
import dev.opendungeon.domain.assistant.AssistantNotice
import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.assistant.Change
import dev.opendungeon.domain.assistant.DiffField
import dev.opendungeon.domain.assistant.DiffLine
import dev.opendungeon.domain.assistant.Proposal
import dev.opendungeon.domain.assistant.ProposalState
import dev.opendungeon.domain.assistant.StoryAssistant
import dev.opendungeon.domain.drafting.DraftingError
import java.math.RoundingMode

/**
 * The assistant beside the story, on a sheet from the bottom: the conversation, each proposed change in its place
 * as a diff to approve or reject, and the line to ask on. Nothing in the story changes until a change is approved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantSheet(
    state: AssistantState,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Paper.colors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.card,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.hairline) },
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.play_assistant_title),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(state.about(), style = Paper.type.caption, color = colors.muted)
            Conversation(state, onIntent, Modifier.weight(1f, fill = false))
            state.notice?.let { Notice(it, failures, onDismiss = { onIntent(PlayIntent.DismissAssistantNotice) }) }
            AskLine(working = state.working, onIntent = onIntent)
        }
    }
}

/** Which model helps and what it has cost, or what to do when none can. */
@Composable
private fun AssistantState.about(): String {
    val helping = model ?: return stringResource(R.string.play_assistant_help)
    return if (spent.signum() == 0) {
        stringResource(R.string.play_assistant_model, helping)
    } else {
        stringResource(R.string.play_assistant_model_spent, helping, spent.setScale(SPENT_DIGITS, RoundingMode.UP))
    }
}

@Composable
private fun Conversation(state: AssistantState, onIntent: (PlayIntent) -> Unit, modifier: Modifier = Modifier) {
    val list = rememberLazyListState()
    LaunchedEffect(state.lines.size, list) {
        if (state.lines.isNotEmpty()) list.animateScrollToItem(state.lines.lastIndex)
    }
    LazyColumn(
        state = list,
        modifier = modifier.fillMaxWidth().heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.lines.isEmpty()) {
            item {
                Text(stringResource(R.string.play_assistant_empty), style = Paper.type.body, color = Paper.colors.muted)
            }
        }
        itemsIndexed(state.lines) { _, line ->
            when (line) {
                is AssistantLine.Player -> PlayerLine(line.text)
                is AssistantLine.Assistant -> Text(line.text, style = Paper.type.body, color = Paper.colors.ink)
                is AssistantLine.Proposed -> state.proposal(line.proposal)?.let { ProposalCard(it, onIntent) }
            }
        }
    }
}

@Composable
private fun PlayerLine(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            style = Paper.type.body,
            color = Paper.colors.ink,
            modifier = Modifier
                .padding(start = 40.dp)
                .background(Paper.colors.paper, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

/** A proposed change, field by field: what it held struck through, what it would hold beneath. */
@Composable
private fun ProposalCard(proposal: Proposal, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier
            .fillMaxWidth()
            .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(proposal.change.headline(), style = Paper.type.label, color = colors.muted)
        proposal.diff.forEach { DiffRow(it) }
        when (proposal.state) {
            ProposalState.Pending -> Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.play_assistant_reject), onClick = {
                    onIntent(PlayIntent.Reject(proposal.id))
                })
                SheetButton(
                    stringResource(R.string.play_assistant_approve),
                    onClick = { onIntent(PlayIntent.Approve(proposal.id)) },
                    ink = true,
                )
            }
            else -> Text(proposal.state.said(), style = Paper.type.caption, color = colors.muted)
        }
    }
}

@Composable
private fun DiffRow(line: DiffLine) {
    val colors = Paper.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(line.field.label(), style = Paper.type.caption, color = colors.muted)
        line.before?.takeIf(String::isNotBlank)?.let {
            Text(
                it,
                style = Paper.type.body.copy(textDecoration = TextDecoration.LineThrough),
                color = colors.faint,
            )
        }
        Text(
            line.after?.takeIf(String::isNotBlank) ?: stringResource(R.string.play_assistant_cleared),
            style = Paper.type.body,
            color = if (line.after.isNullOrBlank()) colors.muted else colors.ink,
        )
    }
}

@Composable
private fun Notice(notice: AssistantNotice, failures: FailureMessages, onDismiss: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            when (notice) {
                AssistantNotice.NoModel -> stringResource(R.string.play_assistant_no_model)
                is AssistantNotice.NoTools -> stringResource(R.string.play_assistant_no_tools, notice.model)
                is AssistantNotice.Failed -> failures.of(DraftingError.Generation(notice.error))
                AssistantNotice.TooLong -> stringResource(R.string.play_assistant_too_long)
                AssistantNotice.WaitForBeat -> stringResource(R.string.play_assistant_wait)
                is AssistantNotice.Storage -> failures.of(notice.error)
            },
            style = Paper.type.caption,
            color = Paper.colors.ink,
            modifier = Modifier.weight(1f),
        )
        GhostTextButton(stringResource(R.string.play_assistant_dismiss), onClick = onDismiss)
    }
}

/** The request, sent with the button or the keyboard; while one is under way, the button stops it. */
@Composable
private fun AskLine(working: Boolean, onIntent: (PlayIntent) -> Unit) {
    val text = rememberTextFieldState()
    val send = {
        if (!working && text.text.isNotBlank()) {
            onIntent(PlayIntent.Ask(text.text.toString()))
            text.clearText()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val label = stringResource(R.string.play_assistant_ask)
        PaperField(
            state = text,
            label = label,
            placeholder = stringResource(R.string.play_assistant_ask_hint),
            maxLength = StoryAssistant.MAX_ASK_LENGTH,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction = ImeAction.Send,
            ),
            onKeyboardAction = send,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 140.dp),
        )
        if (working) {
            SheetButton(stringResource(R.string.play_assistant_stop), onClick = { onIntent(PlayIntent.StopAssisting) })
        } else {
            SheetButton(label, onClick = send, ink = true, enabled = text.text.isNotBlank())
        }
    }
}

@Composable
private fun Change.headline(): String = when (this) {
    is Change.AddPerson -> stringResource(R.string.play_assistant_add_person)
    is Change.EditPerson -> stringResource(R.string.play_assistant_edit_person, before.name ?: before.role.orEmpty())
    is Change.AddLore -> stringResource(R.string.play_assistant_add_lore)
    is Change.EditLore -> stringResource(R.string.play_assistant_edit_lore, before.name)
    is Change.RemoveLore -> stringResource(R.string.play_assistant_remove_lore)
    is Change.ReviseSetup -> stringResource(R.string.play_assistant_revise_setup)
    is Change.RewriteBeat -> stringResource(R.string.play_assistant_rewrite_beat)
}

@Composable
private fun ProposalState.said(): String = when (this) {
    ProposalState.Pending -> ""
    ProposalState.Applied -> stringResource(R.string.play_assistant_applied)
    ProposalState.Rejected -> stringResource(R.string.play_assistant_rejected)
    ProposalState.Outdated -> stringResource(R.string.play_assistant_outdated)
}

@Composable
private fun DiffField.label(): String = stringResource(
    when (this) {
        DiffField.Name -> R.string.play_assistant_field_name
        DiffField.Role -> R.string.play_assistant_field_role
        DiffField.Traits -> R.string.play_assistant_field_traits
        DiffField.Wants -> R.string.play_assistant_field_wants
        DiffField.Flaw -> R.string.play_assistant_field_flaw
        DiffField.GoodAt -> R.string.play_assistant_field_good_at
        DiffField.Speech -> R.string.play_assistant_field_speech
        DiffField.Says -> R.string.play_assistant_field_says
        DiffField.Looks -> R.string.play_assistant_field_looks
        DiffField.Habit -> R.string.play_assistant_field_habit
        DiffField.Kind -> R.string.play_assistant_field_kind
        DiffField.Description -> R.string.play_assistant_field_description
        DiffField.Premise -> R.string.play_setup_premise
        DiffField.Tone -> R.string.play_setup_tone
        DiffField.Setting -> R.string.play_setup_setting
        DiffField.OwnLimits -> R.string.play_setup_limit_note
        DiffField.Text -> R.string.play_assistant_field_text
    },
)

/** Cents and a little: a request costs fractions of one. */
private const val SPENT_DIGITS = 4
