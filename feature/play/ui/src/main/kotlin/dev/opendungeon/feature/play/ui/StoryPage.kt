package dev.opendungeon.feature.play.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.appendInlineContent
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.ui.rememberEditedText
import dev.opendungeon.domain.context.Recap
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.feature.play.domain.ComposerState
import dev.opendungeon.feature.play.domain.Cost
import dev.opendungeon.feature.play.domain.PlayBeat
import dev.opendungeon.feature.play.domain.PlayState
import dev.opendungeon.feature.play.domain.SceneLine
import dev.opendungeon.feature.play.domain.TurnField
import dev.opendungeon.feature.play.domain.Versions
import dev.opendungeon.feature.play.domain.Writing
import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.time.Duration

/**
 * The story, straight on the page: beats separated by hairlines, the newest at the bottom, then the
 * player's turn. The list is laid out from the bottom up, so it opens on the newest beat and stays there
 * while a model writes, without scrolling the reader away from an older beat they went back to.
 *
 * The turn is part of the page, not pinned under it: it shows at the page's end, with [controls] under it, only
 * when [turn] says it is the player's to play, so reading further up gives the story the whole screen.
 * [room] keeps the page's end clear of whatever floats over it.
 */
@Composable
internal fun StoryPage(
    state: PlayState,
    list: LazyListState,
    turn: Boolean,
    onIntent: (PlayIntent) -> Unit,
    modifier: Modifier = Modifier,
    room: Dp = 0.dp,
    controls: @Composable () -> Unit = {},
) {
    // Asking for a beat brings the bottom back into view: the reader wants to see it arrive.
    LaunchedEffect(state.writing != null) {
        if (state.writing != null) list.animateScrollToItem(0)
    }
    LazyColumn(
        state = list,
        reverseLayout = true,
        verticalArrangement = Arrangement.Top,
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 28.dp, bottom = room),
        modifier = modifier.fillMaxWidth().fadingTop(),
    ) {
        // Laid out bottom up: the first item here is the last on the page.
        if (turn) {
            item(key = TURN_KEY, contentType = TURN_KEY) {
                Column(Modifier.fillMaxWidth()) {
                    Rule()
                    TurnInput(state.turn, state.scene, onIntent)
                    controls()
                }
            }
        }
        state.recap?.let { recap ->
            item(key = RECAP_KEY, contentType = RECAP_KEY) {
                RecapCard(recap, onDismiss = { onIntent(PlayIntent.DismissRecap) })
            }
        }
        val writing = state.writing
        if (writing != null && !writing.again) {
            item(key = WRITING_KEY, contentType = WRITING_KEY) {
                Column(Modifier.fillMaxWidth()) {
                    Rule()
                    WritingText(writing, onStop = { onIntent(PlayIntent.Stop) })
                }
            }
        }
        beats(state, onIntent)
    }
}

private fun LazyListScope.beats(state: PlayState, onIntent: (PlayIntent) -> Unit) {
    val last = state.beats.lastIndex
    for (index in last downTo 0) {
        val beat = state.beats[index]
        item(key = beat.id.value, contentType = BEAT_KEY) {
            Column(Modifier.fillMaxWidth()) {
                if (index > 0) Rule()
                when (beat.look) {
                    PlayBeat.Look.Editing -> BeatEditor(beat, state.composer, onIntent)
                    PlayBeat.Look.Rewritten -> state.writing?.let {
                        WritingText(it, onStop = { onIntent(PlayIntent.Stop) })
                    }
                    PlayBeat.Look.Plain, PlayBeat.Look.Faded -> BeatText(
                        beat,
                        onTap = { onIntent(PlayIntent.EditBeat(beat.id)) },
                        // The last beat a model wrote swipes through its versions, past the newest to a new one.
                        onSwipe = if (index == last && state.retryOffered) {
                            { forward -> onIntent(if (forward) PlayIntent.NextVersion else PlayIntent.PreviousVersion) }
                        } else {
                            null
                        },
                    )
                }
                if (index == last && state.retryOffered) RetryRow(state.versions, onIntent)
                if (index == last && state.writing == null) state.cost?.let { CostLine(it) }
            }
        }
    }
}

private val BeatStyle: TextStyle
    @Composable get() = Paper.type.body.copy(fontSize = 20.sp, lineHeight = 1.42.em)

/**
 * A turn is the player's voice, a shade softer than the story around it: italic when done, said or thought, upright
 * when the player wrote the story's own words.
 */
@Composable
private fun styleOf(kind: Beat.Kind, mode: TurnMode): TextStyle =
    if (kind == Beat.Kind.Turn && mode != TurnMode.Story) BeatStyle.copy(fontStyle = FontStyle.Italic) else BeatStyle

/**
 * What a turn says on the page: a line said stands in quotes, unless the player quoted it already, and one said to
 * some alone says to whom.
 */
@Composable
private fun shownText(beat: PlayBeat): String {
    val said = beat.kind == Beat.Kind.Turn && beat.mode == TurnMode.Say
    val line = if (said && beat.text.firstOrNull() !in QUOTES.toSet()) "\u201C${beat.text}\u201D" else beat.text
    return if (said && beat.to.isNotEmpty()) {
        stringResource(R.string.play_said_to, beat.to.joinToString(), line)
    } else {
        line
    }
}

/**
 * A beat as text. Tapping it opens it for editing in place; when [onSwipe] is given, a swipe to the left asks for
 * the next version and one to the right for the one before.
 */
@Composable
private fun BeatText(beat: PlayBeat, onTap: () -> Unit, onSwipe: ((forward: Boolean) -> Unit)? = null) {
    val colors = Paper.colors
    val interactions = remember { MutableInteractionSource() }
    val swiping = if (onSwipe == null) {
        Modifier
    } else {
        Modifier.pointerInput(onSwipe) {
            var dragged = 0f
            detectHorizontalDragGestures(
                onDragStart = { dragged = 0f },
                onDragEnd = { if (abs(dragged) > SWIPE_DISTANCE.dp.toPx()) onSwipe(dragged < 0) },
            ) { _, amount -> dragged += amount }
        }
    }
    Text(
        text = if (beat.kind == Beat.Kind.Turn) AnnotatedString(shownText(beat)) else storyText(shownText(beat)),
        style = styleOf(beat.kind, beat.mode),
        color = when {
            beat.kind != Beat.Kind.Turn -> colors.ink
            beat.mode == TurnMode.Think -> colors.muted
            else -> colors.inkSoft
        },
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (beat.look == PlayBeat.Look.Faded) FADED_ALPHA else 1f)
            .then(swiping)
            .clickable(
                interactionSource = interactions,
                indication = null,
                onClickLabel = stringResource(R.string.play_edit_beat),
                role = Role.Button,
                onClick = onTap,
            ),
    )
}

/** A beat open for editing: its words in a field, in place, ready to type. */
@Composable
private fun BeatEditor(beat: PlayBeat, composer: ComposerState?, onIntent: (PlayIntent) -> Unit) {
    val text = rememberEditedText(composer?.text ?: beat.text) { onIntent(PlayIntent.TypeNote(it)) }
    val focus = remember { FocusRequester() }
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focus.requestFocus()
            focused = true
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.play_editing), style = Paper.type.label, color = Paper.colors.ink)
        PaperField(
            state = text,
            label = stringResource(R.string.play_editing),
            placeholder = stringResource(R.string.play_editing_hint),
            style = styleOf(beat.kind, beat.mode),
            maxLength = composer?.maxLength,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().heightIn(min = 150.dp).focusRequester(focus),
        )
    }
}

/**
 * What a model is writing: a pulsing "Writing…" until its first words, then the words with a caret.
 * A tap stops it, keeping what is written.
 */
@Composable
private fun WritingText(writing: Writing, onStop: () -> Unit) {
    val colors = Paper.colors
    val transition = rememberInfiniteTransition(label = "writing")
    val pulse by transition.animateFloat(
        initialValue = WAITING_DIM,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(PULSE_MILLIS), RepeatMode.Reverse),
        label = "writing pulse",
    )
    val words = writing.text
    val modifier = Modifier
        .fillMaxWidth()
        .clickable(
            onClickLabel = stringResource(R.string.play_stop_and_keep),
            role = Role.Button,
            onClick = onStop,
        )
    if (words == null) {
        Text(
            stringResource(R.string.play_writing),
            style = BeatStyle.copy(fontStyle = FontStyle.Italic),
            color = colors.faint.copy(alpha = pulse),
            modifier = modifier,
        )
    } else {
        val shown = buildAnnotatedString {
            append(storyText(words))
            appendInlineContent(CARET)
        }
        Text(shown, style = BeatStyle, color = colors.ink, inlineContent = mapOf(CARET to caret()), modifier = modifier)
    }
}

/** A thin blinking caret where the model's next words will appear. */
@Composable
private fun caret(): InlineTextContent {
    val ink = Paper.colors.ink
    return InlineTextContent(Placeholder(4.sp, 1.em, PlaceholderVerticalAlign.TextCenter)) {
        val beat by rememberInfiniteTransition(label = "caret").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(BLINK_MILLIS, easing = LinearEasing)),
            label = "caret blink",
        )
        Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.CenterEnd) {
            Spacer(
                Modifier
                    .width(1.5.dp)
                    .fillMaxHeight(CARET_HEIGHT)
                    .alpha(if (beat < HALF) 1f else 0f)
                    .background(ink),
            )
        }
    }
}

/** Under the last beat a model wrote: write it again, as it is or for a reason. */
@Composable
private fun RetryRow(versions: Versions?, onIntent: (PlayIntent) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).offset(x = (-10).dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WandTextButton(stringResource(R.string.play_retry), onClick = { onIntent(PlayIntent.Retry) })
        GhostTextButton(
            stringResource(R.string.play_retry_with_reason),
            onClick = { onIntent(PlayIntent.OpenReason) },
            emphasised = true,
        )
        if (versions != null) {
            Spacer(Modifier.weight(1f))
            VersionPicker(versions, onIntent)
        }
    }
}

/** Where the story stood when the player left it: when, with whom, and what lately came to hold. */
@Composable
private fun RecapCard(recap: Recap, onDismiss: () -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(colors.card)
            .padding(start = 18.dp, end = 4.dp, top = 6.dp, bottom = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.play_recap_title),
                style = Paper.type.label,
                color = colors.muted,
                modifier = Modifier.weight(1f),
            )
            GhostIconButton(PaperIcons.Close, stringResource(R.string.play_recap_dismiss), onClick = onDismiss)
        }
        val lines = listOfNotNull(
            listOfNotNull(recap.time, stringResource(R.string.play_recap_when, awayLabel(recap.awayFor)))
                .joinToString(" · "),
            recap.present.takeIf { it.isNotEmpty() }?.let {
                stringResource(R.string.play_recap_with, it.joinToString(", "))
            },
        )
        Column(Modifier.padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { Text(it, style = Paper.type.body, color = colors.ink) }
            recap.lately.forEach { Text("· $it", style = Paper.type.caption, color = colors.muted) }
        }
    }
}

/** "2 days" or "7 hours": how long the story went unplayed, roughly. */
@Composable
private fun awayLabel(away: Duration): String {
    val days = away.inWholeDays.toInt()
    return if (days > 0) {
        pluralStringResource(R.plurals.play_recap_days, days, days)
    } else {
        val hours = away.inWholeHours.toInt()
        pluralStringResource(R.plurals.play_recap_hours, hours, hours)
    }
}

/** What writing cost: the last beat, every version of it, when a model wrote it, and the story in all. */
@Composable
private fun CostLine(cost: Cost) {
    val story = stringResource(R.string.play_cost_story, cost.story.asDollars())
    Text(
        cost.lastBeat?.let { stringResource(R.string.play_cost_beat, it.asDollars(), story) } ?: story,
        style = Paper.type.caption,
        color = Paper.colors.faint,
        modifier = Modifier.padding(top = 4.dp),
    )
}

/**
 * An amount in dollars, as precise as it needs to be read: cents from a dollar up, two significant digits below,
 * where a beat's cost usually is.
 */
private fun BigDecimal.asDollars(): String {
    val shown = if (this >= BigDecimal.ONE) {
        setScale(2, RoundingMode.HALF_UP)
    } else {
        round(MathContext(2, RoundingMode.HALF_UP)).stripTrailingZeros()
    }
    return "$" + shown.toPlainString()
}

/** Which version of the last beat shows, with the way to the one before and the one after. */
@Composable
private fun VersionPicker(versions: Versions, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    Row(verticalAlignment = Alignment.CenterVertically) {
        GhostIconButton(
            PaperIcons.Back,
            stringResource(R.string.play_version_before),
            onClick = { onIntent(PlayIntent.PreviousVersion) },
            enabled = versions.shown > 1,
            iconSize = 14,
        )
        Text(
            stringResource(R.string.play_version, versions.shown, versions.count),
            style = Paper.type.caption,
            color = colors.muted,
        )
        GhostIconButton(
            PaperIcons.Next,
            stringResource(
                if (versions.shown < versions.count) R.string.play_version_after else R.string.play_version_new,
            ),
            onClick = { onIntent(PlayIntent.NextVersion) },
            iconSize = 14,
        )
    }
}

/** A quiet text button with the wand, for a quiet act that has a model write. */
@Composable
private fun WandTextButton(text: String, onClick: () -> Unit) {
    val colors = Paper.colors
    Row(
        Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PaperIcons.Wand, contentDescription = null, tint = colors.ink, modifier = Modifier.size(16.dp))
        Text(text, style = Paper.type.button, color = colors.ink)
    }
}

/**
 * The player's next turn, under the story: where it is played, then how it is meant (done, said, thought or the
 * story's own words). It waits, read-only, while a model writes.
 */
@Composable
private fun TurnInput(turn: TurnField, scene: SceneLine?, onIntent: (PlayIntent) -> Unit) {
    val text = rememberEditedText(turn.text) { onIntent(PlayIntent.TypeTurn(it)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        scene?.let { SceneText(it, onIntent) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            TurnMode.entries.forEach { mode ->
                ChoicePill(
                    stringResource(mode.label()),
                    picked = turn.mode == mode,
                    onClick = { onIntent(PlayIntent.ChooseMode(mode)) },
                    style = Paper.type.button,
                    enabled = turn.enabled,
                )
            }
        }
        PaperField(
            state = text,
            label = stringResource(R.string.play_you),
            placeholder = stringResource(turn.mode.hint()),
            style = styleOf(Beat.Kind.Turn, turn.mode),
            maxLength = turn.maxLength,
            readOnly = !turn.enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .alpha(if (turn.enabled) 1f else FADED_ALPHA),
        )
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

/** How far a beat is dragged sideways before it counts as a swipe. */
private const val SWIPE_DISTANCE = 72

/** Marks a line may already open with, so a said line is never quoted twice. */
private const val QUOTES = "\"\u201C\u2018'\u00AB"

/** The hairline between beats. */
@Composable
private fun Rule() {
    Box(
        Modifier
            .padding(vertical = 22.dp)
            .fillMaxWidth()
            .height(1.dp)
            .background(Paper.colors.divider),
    )
}

/** The story fades out under the header instead of being cut by it. */
private fun Modifier.fadingTop(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, endY = FADE_DP.dp.toPx()),
            blendMode = BlendMode.DstIn,
        )
    }

private const val TURN_KEY = "turn"
private const val RECAP_KEY = "recap"
private const val WRITING_KEY = "writing"
private const val BEAT_KEY = "beat"
private const val CARET = "caret"
private const val CARET_HEIGHT = 0.8f
private const val HALF = 0.5f
private const val BLINK_MILLIS = 1000
private const val PULSE_MILLIS = 700
private const val WAITING_DIM = 0.35f
private const val FADED_ALPHA = 0.4f
private const val FADE_DP = 32
