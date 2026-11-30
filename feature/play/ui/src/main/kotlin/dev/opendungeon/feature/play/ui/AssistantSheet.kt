package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.assistant.AssistantLine
import dev.opendungeon.domain.assistant.AssistantNotice
import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.assistant.DiffField
import dev.opendungeon.domain.assistant.DiffLine
import dev.opendungeon.domain.assistant.Proposal
import dev.opendungeon.domain.assistant.ProposalState
import dev.opendungeon.domain.assistant.StoryAssistant
import dev.opendungeon.domain.assistant.StoryPart
import dev.opendungeon.domain.assistant.Target
import dev.opendungeon.domain.drafting.DraftingError

/**
 * The assistant beside the story, on a sheet from the bottom. The parts of the story it can change head the sheet;
 * each proposed change wears the same part, with the item it touches, above its diff to approve or reject.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AssistantSheet(
    state: AssistantState,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    onDismiss: () -> Unit,
) {
    PaperSheet(onDismiss = onDismiss) {
        AssistantPanel(state, failures, onIntent)
    }
}

/** What the sheet holds: the parts, the conversation, a notice when there is one, and the line to ask on. */
@Composable
internal fun AssistantPanel(state: AssistantState, failures: FailureMessages, onIntent: (PlayIntent) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Parts()
        if (state.lines.isNotEmpty()) Conversation(state, onIntent, Modifier.weight(1f, fill = false))
        state.notice?.let { Notice(it, failures, onDismiss = { onIntent(PlayIntent.DismissAssistantNotice) }) }
        AskLine(working = state.working, onIntent = onIntent)
    }
}

/** What the assistant can change. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Parts() {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StoryPart.entries.forEach { PartTag(it) }
    }
}

/** A part of the story as a quiet tag, marked when a change adds to it or takes from it. */
@Composable
private fun PartTag(part: StoryPart, action: Target.Action? = null) {
    val colors = Paper.colors
    val mark = when (action) {
        Target.Action.Add -> "+ "
        Target.Action.Remove -> "\u2212 "
        Target.Action.Edit, null -> ""
    }
    Text(
        mark + part.label(),
        style = Paper.type.caption,
        color = colors.inkSoft,
        maxLines = 1,
        modifier = Modifier
            .border(1.dp, colors.hairline, CircleShape)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    )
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

/**
 * A proposed change: the part and item it lands on, then field by field what it held struck through and what it
 * would hold beneath. Once rejected or outdated only the label stays, faded.
 */
@Composable
private fun ProposalCard(proposal: Proposal, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    val settled = proposal.state == ProposalState.Rejected || proposal.state == ProposalState.Outdated
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (settled) SETTLED_ALPHA else 1f)
            .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TargetRow(proposal.target, proposal.state)
        if (!settled) proposal.diff.filterNot { it.naming(proposal.target) }.forEach { DiffRow(it) }
        if (proposal.state == ProposalState.Pending) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                SheetButton(stringResource(R.string.play_assistant_reject), onClick = {
                    onIntent(PlayIntent.Reject(proposal.id))
                })
                SheetButton(
                    stringResource(R.string.play_assistant_approve),
                    onClick = { onIntent(PlayIntent.Approve(proposal.id)) },
                    ink = true,
                )
            }
        }
    }
}

/** A new item's name, which its label already shows. */
private fun DiffLine.naming(target: Target): Boolean =
    target.action == Target.Action.Add && field == DiffField.Name && after == target.item

@Composable
private fun TargetRow(target: Target, state: ProposalState) {
    val colors = Paper.colors
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PartTag(target.part, target.action)
        Text(
            target.item.orEmpty(),
            style = Paper.type.body,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        state.said()?.let { Text(it, style = Paper.type.caption, color = colors.muted) }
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
            underlined = true,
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

/** How a decided change ended; nothing while it waits for the player. */
@Composable
private fun ProposalState.said(): String? = when (this) {
    ProposalState.Pending -> null
    ProposalState.Applied -> stringResource(R.string.play_assistant_applied)
    ProposalState.Rejected -> stringResource(R.string.play_assistant_rejected)
    ProposalState.Outdated -> stringResource(R.string.play_assistant_outdated)
}

@Composable
private fun StoryPart.label(): String = stringResource(
    when (this) {
        StoryPart.People -> R.string.play_assistant_part_people
        StoryPart.Places -> R.string.play_assistant_part_places
        StoryPart.Lore -> R.string.play_assistant_part_lore
        StoryPart.Setup -> R.string.play_assistant_part_setup
        StoryPart.Beats -> R.string.play_assistant_part_beats
    },
)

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

/** A change that was not made stays in the conversation, faded. */
private const val SETTLED_ALPHA = 0.5f
