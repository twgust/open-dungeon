package dev.opendungeon.feature.play.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.ui.rememberEditedText
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.ComposerState
import dev.opendungeon.feature.play.domain.PlayState
import dev.opendungeon.feature.play.domain.Primary
import dev.opendungeon.feature.play.domain.Refusal
import dev.opendungeon.feature.play.domain.ScenePerson
import dev.opendungeon.feature.play.domain.TurnField

/**
 * The player's turn at the page's end. At rest it is where the next turn is played, the guide waiting for the next
 * beat, what just changed, and three acts: take a turn, continue, retry. Taking a turn opens one field with one way
 * of writing in it at a time: a turn done, said, thought or told, or a guide for the next beat. With [withActions]
 * false only the scene shows, because a beat open for editing keeps its own answers docked under the page.
 */
@Composable
internal fun TurnBox(
    state: PlayState,
    hint: Refusal?,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    withActions: Boolean,
) {
    var taking by rememberSaveable { mutableStateOf(false) }
    // After an action sent in a story the cast tells, the field stays ready for the line that may follow, until put away.
    var putAway by rememberSaveable(state.beats.size) { mutableStateOf(false) }
    val guiding = state.composer?.takeIf { it.kind == ComposerState.Kind.Guide }
    val open = withActions && (taking || guiding != null || state.turn.wantsField(putAway))
    // Back puts an open turn away, as Cancel does, before it leaves the story.
    BackHandler(enabled = taking) {
        taking = false
        onIntent(if (guiding != null) PlayIntent.Cancel else PlayIntent.TypeTurn(""))
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (withActions && guiding == null) state.guide?.let { GuideChip(it, onIntent) }
        if (open) {
            WayRow(state.turn.mode, guiding = guiding != null, enabled = state.turn.enabled) { way ->
                switchWay(way, guiding = guiding != null, onIntent)
            }
            if (guiding != null) GuideInput(guiding, onIntent) else TurnInput(state.turn, focusNow = taking, onIntent)
        }
        if (withActions) {
            StatusLine(state, hint, failures, onIntent, start = 0.dp, end = 0.dp)
            if (open) {
                OpenActions(state, guiding = guiding != null, onClose = {
                    taking = false
                    putAway = true
                }, onIntent)
            } else if (state.primary is Primary.Advance) {
                AtRest(state, onTake = { taking = true }, onIntent)
            }
        }
    }
}

/** The field shows for words typed, and for the line that may follow an action, until that is put away. */
private fun TurnField.wantsField(putAway: Boolean): Boolean = text.isNotEmpty() || (lineMayFollow && !putAway)

/** At rest: who is in the scene, while the cast tells the story, over the acts. */
@Composable
private fun AtRest(state: PlayState, onTake: () -> Unit, onIntent: (PlayIntent) -> Unit) {
    state.scene?.takeIf { it.isNotEmpty() }?.let { SceneRow(it, enabled = state.turn.enabled, onIntent) }
    RestActions(state, onTake, onIntent)
}

/** Switches the field to [way], or to the guide for null. Leaving the guide puts its unsent words away. */
private fun switchWay(way: TurnMode?, guiding: Boolean, onIntent: (PlayIntent) -> Unit) {
    when {
        way == null -> if (!guiding) onIntent(PlayIntent.OpenGuide)
        guiding -> {
            onIntent(PlayIntent.Cancel)
            onIntent(PlayIntent.ChooseMode(way))
        }
        else -> onIntent(PlayIntent.ChooseMode(way))
    }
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
            Icon(PaperIcons.Wand, contentDescription = null, tint = colors.muted, modifier = Modifier.size(16.dp))
            Text(
                guide,
                style = Paper.type.story.copy(fontSize = 16.sp, fontStyle = FontStyle.Italic),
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

/**
 * The ways of writing in the field, as plain words over it: the four ways a turn is meant, then a guide for the next
 * beat. The one in use is in ink and underlined; picking another switches the field to it. [onPick] gets null for
 * the guide.
 */
@Composable
private fun WayRow(mode: TurnMode, guiding: Boolean, enabled: Boolean, onPick: (TurnMode?) -> Unit) {
    Row(Modifier.fillMaxWidth().offset(x = (-10).dp).alpha(if (enabled) 1f else DISABLED_ALPHA)) {
        TurnMode.entries.forEach { way ->
            WayTab(stringResource(way.label()), picked = !guiding && way == mode, enabled) { onPick(way) }
        }
        Spacer(Modifier.weight(1f))
        WayTab(stringResource(R.string.play_guide_button), picked = guiding, enabled) { onPick(null) }
    }
}

@Composable
private fun WayTab(name: String, picked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = Paper.colors
    Box(
        Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .selectable(selected = picked, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name,
            style = Paper.type.button,
            color = if (picked) colors.ink else colors.muted,
            textDecoration = if (picked) TextDecoration.Underline else null,
        )
    }
}

/**
 * Who of the cast is in the scene for the next turn, while the cast tells the story: one row of names, those there in
 * ink and the rest faded. Tapping a name moves them in or out.
 */
@Composable
private fun SceneRow(scene: List<ScenePerson>, enabled: Boolean, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
    ) {
        scene.forEach { person ->
            val said = stringResource(if (person.here) R.string.play_scene_in else R.string.play_scene_out, person.name)
            Box(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .toggleable(value = person.here, enabled = enabled, role = Role.Switch) {
                        onIntent(PlayIntent.MoveInOrOut(person.id))
                    }
                    .semantics { contentDescription = said }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    person.name,
                    style = Paper.type.button,
                    color = if (person.here) colors.ink else colors.muted,
                    modifier = Modifier.alpha(if (person.here) 1f else DISABLED_ALPHA),
                )
            }
        }
    }
}

/** The turn's words, one line that grows as the player writes. It takes the keyboard when the player opens it. */
@Composable
private fun TurnInput(turn: TurnField, focusNow: Boolean, onIntent: (PlayIntent) -> Unit) {
    val text = rememberEditedText(turn.text) { onIntent(PlayIntent.TypeTurn(it)) }
    WritingField(
        text = text,
        placeholder = stringResource(turn.mode.hint()),
        style = styleOf(Beat.Kind.Turn, turn.mode),
        maxLength = turn.maxLength,
        enabled = turn.enabled,
        focusNow = focusNow,
    )
}

/** The guide's words in the same field, for the next beat only. */
@Composable
private fun GuideInput(composer: ComposerState, onIntent: (PlayIntent) -> Unit) {
    val text = rememberEditedText(composer.text) { onIntent(PlayIntent.TypeNote(it)) }
    WritingField(
        text = text,
        placeholder = stringResource(R.string.play_guide_hint),
        style = Paper.type.story,
        maxLength = composer.maxLength,
        enabled = true,
        focusNow = true,
    )
}

/** One plain rounded field in the story's own type, which scrolls past a few lines so the story keeps the page. */
@Composable
private fun WritingField(
    text: TextFieldState,
    placeholder: String,
    style: TextStyle,
    maxLength: Int,
    enabled: Boolean,
    focusNow: Boolean,
) {
    val colors = Paper.colors
    val focus = remember { FocusRequester() }
    LaunchedEffect(focusNow) { if (focusNow) focus.requestFocus() }
    PaperField(
        state = text,
        label = stringResource(R.string.play_you),
        placeholder = placeholder,
        style = style.copy(lineHeight = TURN_LINE_HEIGHT.em),
        maxLength = maxLength,
        readOnly = !enabled,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.hairline, RoundedCornerShape(16.dp))
            .heightIn(min = 52.dp, max = TURN_MAX_HEIGHT.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .focusRequester(focus),
    )
}

/**
 * The acts at rest, as one row of icons in the middle, always in reach: back a beat, take a turn, write the last beat
 * again, and forward. Forward always goes on with the story, and never brings back what was taken back: undo does
 * that. Holding it offers the narrator's ways on instead, each acting at once.
 */
@Composable
private fun RestActions(state: PlayState, onTake: () -> Unit, onIntent: (PlayIntent) -> Unit) {
    var narrating by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAct(PaperIcons.Rewind, stringResource(R.string.play_rewind), enabled = state.rewindOffered) {
            onIntent(PlayIntent.Rewind)
        }
        IconAct(PaperIcons.Pen, stringResource(R.string.play_take_turn), onClick = onTake)
        IconAct(PaperIcons.Retry, stringResource(R.string.play_retry), enabled = state.retryOffered) {
            onIntent(PlayIntent.OpenReason)
        }
        Box {
            IconAct(
                PaperIcons.Forward,
                stringResource(R.string.play_forward),
                onLongClick = { narrating = true },
                longClickLabel = stringResource(R.string.play_narrate),
                onClick = { onIntent(PlayIntent.Advance) },
            )
            NarratorMenu(open = narrating, onClose = { narrating = false }, onIntent)
        }
    }
}

/** One act at rest: an icon on a quiet round button, greyed when there is nothing for it to do. */
@Composable
private fun IconAct(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
    onClick: () -> Unit,
) {
    val colors = Paper.colors
    Box(
        Modifier
            .size(56.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(CircleShape)
            .border(1.dp, colors.hairline, CircleShape)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = colors.ink, modifier = Modifier.size(22.dp))
    }
}

/**
 * Under the open field: Cancel puts it away, Send sends what it holds, a turn or a guide. Send waits, greyed, while the
 * field is empty: going on without a turn is forward's, so an empty turn is never sent as if it were one.
 */
@Composable
private fun OpenActions(state: PlayState, guiding: Boolean, onClose: () -> Unit, onIntent: (PlayIntent) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BarButton(
            PaperIcons.Close,
            stringResource(R.string.play_cancel),
            onClick = {
                onClose()
                onIntent(if (guiding) PlayIntent.Cancel else PlayIntent.TypeTurn(""))
            },
            Modifier.weight(1f),
        )
        val sends = (state.primary as? Primary.Advance)?.sends == true
        // Right after an action, an empty field goes on without a line: the turn is the action alone.
        val goesOn = !guiding && !sends && state.turn.lineMayFollow
        BarButton(
            PaperIcons.Forward,
            stringResource(if (goesOn) R.string.play_continue else R.string.play_send),
            onClick = {
                onClose()
                onIntent(if (guiding) PlayIntent.Submit else PlayIntent.Advance)
            },
            Modifier.weight(1f),
            enabled = if (guiding) (state.primary as? Primary.Submit)?.enabled == true else sends || goesOn,
            ink = true,
        )
    }
}

/** One named act under the story: an icon and a word on a quiet outlined block, or on ink for the one that sends. */
@Composable
private fun BarButton(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    ink: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
) {
    val colors = Paper.colors
    val shape = RoundedCornerShape(14.dp)
    val content = if (ink) colors.onInk else colors.ink
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else DISABLED_ALPHA)
            .clip(shape)
            .background(if (ink) colors.ink else colors.card)
            .border(1.dp, if (ink) colors.ink else colors.hairline, shape)
            .combinedClickable(
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = longClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        Text(text, style = Paper.type.button, color = content, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The narrator's ways on, offered by holding Continue; each acts at once. */
@Composable
private fun NarratorMenu(open: Boolean, onClose: () -> Unit, onIntent: (PlayIntent) -> Unit) {
    DropdownMenu(
        expanded = open,
        onDismissRequest = onClose,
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
                    onClose()
                    onIntent(PlayIntent.Narrate(lead))
                },
            )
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
