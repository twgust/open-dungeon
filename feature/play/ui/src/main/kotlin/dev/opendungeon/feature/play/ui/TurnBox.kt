package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.ActionPill
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.InkSplitButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.ui.rememberEditedText
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.PlayState
import dev.opendungeon.feature.play.domain.Primary
import dev.opendungeon.feature.play.domain.Refusal
import dev.opendungeon.feature.play.domain.SceneLine
import dev.opendungeon.feature.play.domain.Secondary
import dev.opendungeon.feature.play.domain.TurnField

/**
 * The player's turn at the page's end, as one compact block: where it is played, the direction waiting for the next
 * beat, the turn itself with how it is meant at its start, what just changed, and the acts. With [withActions] false
 * the block is only the turn, because an open note or edit keeps its own answers docked under the page.
 */
@Composable
internal fun TurnBox(
    state: PlayState,
    hint: Refusal?,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    withActions: Boolean,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val turn = state.turn
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        state.scene?.let { SceneText(it, onIntent) }
        if (withActions) state.guide?.let { GuideChip(it, onIntent) }
        if (choosing && turn.enabled) {
            ModeChoices(turn.mode) { mode ->
                choosing = false
                onIntent(PlayIntent.ChooseMode(mode))
            }
        }
        TurnInput(turn, onModes = { choosing = !choosing }, onIntent)
        if (withActions) {
            StatusLine(state, hint, failures, onIntent, start = 0.dp, end = 0.dp)
            TurnActions(state, onIntent)
        }
    }
}

/**
 * Where the next turn is played: when, and who is there to see and hear it. Tapping it opens the story's people, to
 * look closer at any of them.
 */
@Composable
private fun SceneText(scene: SceneLine, onIntent: (PlayIntent) -> Unit) {
    val time = scene.time
    val names = scene.with.takeIf { it.isNotEmpty() }?.let { namesOf(it) }
    val text = when {
        time != null && names != null -> stringResource(R.string.play_scene_time_with, time, names)
        time != null -> stringResource(R.string.play_scene_time_alone, time)
        names != null -> stringResource(R.string.play_scene_with, names)
        else -> stringResource(R.string.play_scene_alone)
    }
    Text(
        text,
        style = Paper.type.caption.copy(fontSize = 13.sp),
        color = Paper.colors.muted,
        modifier = Modifier
            .heightIn(min = 32.dp)
            .clickable(
                onClickLabel = stringResource(R.string.play_scene_open),
                role = Role.Button,
                onClick = { onIntent(PlayIntent.OpenPeople) },
            )
            .wrapContentHeight(Alignment.CenterVertically),
    )
}

/** "Ilse", "Ilse and Oren", "Ilse, Oren and Kael". */
@Composable
private fun namesOf(names: List<String>): String = if (names.size == 1) {
    names.single()
} else {
    stringResource(R.string.play_scene_names, names.dropLast(1).joinToString(", "), names.last())
}

/** The direction waiting for the next beat, on a quiet band. Tapping it edits it; the cross takes it back. */
@Composable
private fun GuideChip(guide: String, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.track)
            .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 44.dp)
                .clickable(
                    onClickLabel = stringResource(R.string.play_edit_guide),
                    role = Role.Button,
                    onClick = { onIntent(PlayIntent.OpenGuide) },
                ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.play_guide_next), style = Paper.type.label, color = colors.muted)
            Text(
                guide,
                style = Paper.type.body.copy(fontSize = 17.sp, fontStyle = FontStyle.Italic),
                color = colors.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        GhostIconButton(
            PaperIcons.Close,
            stringResource(R.string.play_remove_guide),
            onClick = { onIntent(PlayIntent.RemoveGuide) },
            iconSize = 12,
        )
    }
}

/** How a turn can be meant, shown when the player asks to change it; picking one puts the choice away again. */
@Composable
private fun ModeChoices(picked: TurnMode, onPick: (TurnMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TurnMode.entries.forEach { mode ->
            ChoicePill(
                stringResource(mode.label()),
                picked = mode == picked,
                onClick = { onPick(mode) },
                style = Paper.type.button,
            )
        }
    }
}

/**
 * The turn as one rounded field: how it is meant at its start, then the words, one line that grows as the player
 * writes, so the story above keeps the screen. It waits, read-only, while a model writes.
 */
@Composable
private fun TurnInput(turn: TurnField, onModes: () -> Unit, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    val text = rememberEditedText(turn.text) { onIntent(PlayIntent.TypeTurn(it)) }
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (turn.enabled) 1f else DISABLED_ALPHA)
            .clip(RoundedCornerShape(24.dp))
            .background(colors.card)
            .border(1.dp, colors.hairline, RoundedCornerShape(24.dp))
            .padding(4.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        ModeChip(turn.mode, enabled = turn.enabled, onClick = onModes)
        PaperField(
            state = text,
            label = stringResource(R.string.play_you),
            placeholder = stringResource(turn.mode.hint()),
            style = styleOf(Beat.Kind.Turn, turn.mode).copy(lineHeight = TURN_LINE_HEIGHT.em),
            maxLength = turn.maxLength,
            readOnly = !turn.enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 44.dp, max = TURN_MAX_HEIGHT.dp)
                .padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 6.dp),
        )
    }
}

/** How the turn is meant, at the start of its field. Tapping it shows the other ways. */
@Composable
private fun ModeChip(mode: TurnMode, enabled: Boolean, onClick: () -> Unit) {
    val colors = Paper.colors
    val name = stringResource(mode.label())
    val description = stringResource(R.string.play_mode_change, name)
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .background(colors.track)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(start = 14.dp, end = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, style = Paper.type.button, color = colors.ink)
        Icon(PaperIcons.Chevron, contentDescription = null, tint = colors.muted, modifier = Modifier.size(14.dp))
    }
}

/** Under the turn: Guide on the left; on the right, back a beat and on a beat, as on a player. */
@Composable
private fun TurnActions(state: PlayState, onIntent: (PlayIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        when (val secondary = state.secondary) {
            is Secondary.Guide -> ActionPill(
                text = stringResource(
                    if (secondary.replacing) R.string.play_edit_guide else R.string.play_guide_button,
                ),
                icon = null,
                onClick = { onIntent(PlayIntent.OpenGuide) },
                enabled = secondary.enabled,
            )
            Secondary.Cancel -> ActionPill(
                text = stringResource(R.string.play_cancel),
                icon = null,
                onClick = { onIntent(PlayIntent.Cancel) },
            )
        }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.rewindOffered) RewindButton(onClick = { onIntent(PlayIntent.Rewind) })
            when (val primary = state.primary) {
                is Primary.Advance -> ContinueButton(primary.sends, onIntent)
                // An open note docks its own bar, and a beat being written floats its Stop; neither shows here.
                is Primary.Submit, Primary.Stop -> Unit
            }
        }
    }
}

/** Takes the last beat back, one step; the status line under the turn offers Undo. */
@Composable
private fun RewindButton(onClick: () -> Unit) {
    val colors = Paper.colors
    val description = stringResource(R.string.play_rewind)
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .border(1.dp, colors.hairline, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(PaperIcons.Rewind, contentDescription = null, tint = colors.ink, modifier = Modifier.size(20.dp))
    }
}

/**
 * Continue, or Send once there is a turn: the people in the scene answer. Its second part opens the other ways on, in
 * which the narrator opens the beat instead; each acts at once, sending the turn too.
 */
@Composable
internal fun ContinueButton(sends: Boolean, onIntent: (PlayIntent) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        InkSplitButton(
            description = stringResource(if (sends) R.string.play_send else R.string.play_continue),
            icon = PaperIcons.Forward,
            onClick = { onIntent(PlayIntent.Advance) },
            moreDescription = stringResource(R.string.play_narrate),
            onMore = { open = true },
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = Paper.colors.card,
        ) {
            Text(
                stringResource(R.string.play_narrate_title),
                style = Paper.type.label,
                color = Paper.colors.muted,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 2.dp),
            )
            NARRATED.forEach { (lead, title, note) ->
                DropdownMenuItem(
                    text = {
                        Column(Modifier.padding(vertical = 6.dp)) {
                            Text(stringResource(title), style = Paper.type.button, color = Paper.colors.ink)
                            Text(stringResource(note), style = Paper.type.caption, color = Paper.colors.muted)
                        }
                    },
                    onClick = {
                        open = false
                        onIntent(PlayIntent.Narrate(lead))
                    },
                )
            }
        }
    }
}

/** Each way the narrator can open a beat, with its title and what it does. */
private val NARRATED = listOf(
    Triple(BeatLead.SomethingHappens, R.string.play_narrate_happens, R.string.play_narrate_happens_note),
    Triple(BeatLead.DescribeScene, R.string.play_narrate_describe, R.string.play_narrate_describe_note),
    Triple(BeatLead.TimePasses, R.string.play_narrate_time, R.string.play_narrate_time_note),
)

private fun TurnMode.label(): Int = when (this) {
    TurnMode.Do -> R.string.play_mode_do
    TurnMode.Say -> R.string.play_mode_say
    TurnMode.Think -> R.string.play_mode_think
    TurnMode.Story -> R.string.play_mode_story
}

private fun TurnMode.hint(): Int = when (this) {
    TurnMode.Do -> R.string.play_you_hint
    TurnMode.Say -> R.string.play_say_hint
    TurnMode.Think -> R.string.play_think_hint
    TurnMode.Story -> R.string.play_story_hint
}

/** A long turn scrolls inside its field past a few lines, so the story above keeps most of the page. */
private const val TURN_MAX_HEIGHT = 168
private const val DISABLED_ALPHA = 0.4f

/** Tighter than the story's own lines, so one line of turn sits centred in its field. */
private const val TURN_LINE_HEIGHT = 1.35f
