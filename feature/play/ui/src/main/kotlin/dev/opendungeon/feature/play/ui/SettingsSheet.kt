package dev.opendungeon.feature.play.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.CoverImage
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.IntensityRadioRow
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.PaperSlider
import dev.opendungeon.core.designsystem.component.TextRadioRow
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.feature.play.domain.CoverLine
import dev.opendungeon.feature.play.domain.ModelLine
import dev.opendungeon.feature.play.domain.Sampler
import dev.opendungeon.feature.play.domain.SamplerLine
import dev.opendungeon.feature.play.domain.SummaryLine
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

/**
 * Everything that steers how beats are written, on one sheet from the bottom: the cover and the model that writes,
 * who tells the story and at what length, how much it remembers, how the model samples, what may be shown, and the
 * author's note. Every change holds the moment it is made, so there is nothing to save: the sheet shows the story as
 * it stands, and swiping it away is all there is to leaving. The note opens on its own page, kept on the way back.
 */
@Composable
internal fun SettingsSheet(
    style: StoryStyle,
    limits: ContentLimits,
    model: ModelLine?,
    summary: SummaryLine?,
    cover: CoverLine,
    onStyle: (StoryStyle) -> Unit,
    onLimits: (ContentLimits) -> Unit,
    onTune: (Sampler, Double) -> Unit,
    onRepaint: () -> Unit,
    onPainter: () -> Unit,
    onModel: () -> Unit,
    onSummaryModel: () -> Unit,
    onDismiss: () -> Unit,
) {
    var writingNote by rememberSaveable { mutableStateOf(false) }
    PaperSheet(onDismiss = onDismiss) {
        if (writingNote) {
            val current by rememberUpdatedState(style)
            NotePage(
                note = style.note.orEmpty(),
                onKeep = { note -> if (note != current.note.orEmpty()) onStyle(current.copy(note = note)) },
                onDone = { writingNote = false },
            )
        } else {
            Knobs(
                style = style,
                limits = limits,
                model = model,
                summary = summary,
                cover = cover,
                onStyle = onStyle,
                onLimits = onLimits,
                onTune = onTune,
                onRepaint = onRepaint,
                onPainter = onPainter,
                onModel = onModel,
                onSummaryModel = onSummaryModel,
                onNote = { writingNote = true },
            )
        }
    }
}

@Composable
private fun Knobs(
    style: StoryStyle,
    limits: ContentLimits,
    model: ModelLine?,
    summary: SummaryLine?,
    cover: CoverLine,
    onStyle: (StoryStyle) -> Unit,
    onLimits: (ContentLimits) -> Unit,
    onTune: (Sampler, Double) -> Unit,
    onRepaint: () -> Unit,
    onPainter: () -> Unit,
    onModel: () -> Unit,
    onSummaryModel: () -> Unit,
    onNote: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 28.dp, end = 28.dp, bottom = 24.dp),
    ) {
        Text(
            stringResource(R.string.play_settings_title),
            style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
            color = Paper.colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Writer(model, cover, onRepaint, onPainter, onModel, Modifier.padding(top = 16.dp))
        Knob(R.string.play_style_summary) { Summarizer(summary, onSummaryModel) }
        Knob(R.string.play_style_staging) {
            TextRadioRow(
                options = Staging.entries.map { stringResource(it.label()) },
                picked = style.staging.ordinal,
                onPick = { onStyle(style.copy(staging = Staging.entries[it])) },
            )
        }
        // The cast moves in short beats of their own, so how long a narrated beat runs is for narrated beats alone.
        if (style.staging != Staging.Ensemble) {
            Knob(R.string.play_style_length) {
                TextRadioRow(
                    options = StoryStyle.Length.entries.map { stringResource(it.label()) },
                    picked = style.length.ordinal,
                    onPick = { onStyle(style.copy(length = StoryStyle.Length.entries[it])) },
                )
            }
        }
        Memory(style.context, onPick = { onStyle(style.copy(context = it)) })
        model?.samplers?.forEach { line -> SamplerRow(line, onTune) }
        Knob(R.string.play_setup_desire) {
            IntensityRadioRow(
                glyph = PaperIcons.Chili,
                levels = ContentLimits.Desire.entries.map { stringResource(it.label()) },
                picked = limits.desire.ordinal,
                onPick = { onLimits(limits.copy(desire = ContentLimits.Desire.entries[it])) },
            )
        }
        Knob(R.string.play_setup_violence) {
            IntensityRadioRow(
                glyph = PaperIcons.Drop,
                levels = ContentLimits.Violence.entries.map { stringResource(it.label()) },
                picked = limits.violence.ordinal,
                onPick = { onLimits(limits.copy(violence = ContentLimits.Violence.entries[it])) },
            )
        }
        Note(style.note, onNote)
    }
}

/** A knob's name in small capitals, over the knob. */
@Composable
private fun Knob(
    @StringRes name: Int,
    content: @Composable () -> Unit,
) {
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KnobName(name, value = null)
        content()
    }
}

/** A knob's name, and at the far end the value it is at when the knob itself does not show it in words. */
@Composable
private fun KnobName(
    @StringRes name: Int,
    value: String?,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), style = Paper.type.label, color = Paper.colors.muted, modifier = Modifier.weight(1f))
        if (value != null) Text(value, style = Paper.type.own, color = Paper.colors.lead)
    }
}

/**
 * The cover, small, and the model that writes beside it. The cover opens its two actions, painting anew and choosing
 * who paints; while one is painted it breathes, and a painting that failed leaves a mark on it. The rest of the row
 * opens the choice of model.
 */
@Composable
private fun Writer(
    model: ModelLine?,
    cover: CoverLine,
    onRepaint: () -> Unit,
    onPainter: () -> Unit,
    onModel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Paper.colors
    val modelName = stringResource(R.string.play_style_model)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CoverButton(cover, onRepaint, onPainter)
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable(role = Role.Button, onClickLabel = modelName, onClick = onModel)
                .padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    model?.name ?: stringResource(R.string.play_style_model_none),
                    style = Paper.type.pill,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                model?.maker?.let { maker ->
                    Text(maker, style = Paper.type.caption, color = colors.faint, maxLines = 1)
                }
            }
            Icon(PaperIcons.Open, contentDescription = null, tint = colors.faint, modifier = Modifier.size(20.dp))
        }
    }
}

/**
 * The model that keeps the summary, opening the choice of it: in full ink once chosen for it, faint and slanted while
 * it follows the story's own model.
 */
@Composable
private fun Summarizer(summary: SummaryLine?, onChange: () -> Unit) {
    val colors = Paper.colors
    val chosen = summary?.chosen == true
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                role = Role.Button,
                onClickLabel = stringResource(R.string.play_style_summary),
                onClick = onChange,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            summary?.name ?: stringResource(R.string.play_style_model_none),
            style = if (chosen) Paper.type.pill else Paper.type.pill.copy(fontStyle = FontStyle.Italic),
            color = if (chosen) colors.ink else colors.faint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(PaperIcons.Open, contentDescription = null, tint = colors.faint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun CoverButton(cover: CoverLine, onRepaint: () -> Unit, onPainter: () -> Unit) {
    val colors = Paper.colors
    var open by remember { mutableStateOf(false) }
    val breathing by rememberInfiniteTransition(label = "painting").animateFloat(
        initialValue = 1f,
        targetValue = BREATH_LOW,
        animationSpec = infiniteRepeatable(tween(BREATH_MS), RepeatMode.Reverse),
        label = "breath",
    )
    val coverName = stringResource(R.string.play_cover)
    val failedName = stringResource(R.string.play_cover_failed)
    val failed = cover.failed && !cover.painting
    Box {
        Box(
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(role = Role.Button, onClick = { open = true })
                .semantics { contentDescription = if (failed) "$coverName, $failedName" else coverName },
        ) {
            CoverImage(
                file = cover.image?.file,
                description = null,
                modifier = Modifier
                    .size(width = COVER_WIDTH, height = COVER_HEIGHT)
                    .alpha(if (cover.painting) breathing else 1f),
            )
        }
        if (failed) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 5.dp, y = (-5).dp)
                    .size(10.dp)
                    .background(colors.ink, CircleShape),
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = colors.card,
            shape = RoundedCornerShape(12.dp),
        ) {
            val itemColors = MenuDefaults.itemColors(textColor = colors.ink, disabledTextColor = colors.faint)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.play_cover_repaint), style = Paper.type.button) },
                onClick = {
                    open = false
                    onRepaint()
                },
                enabled = !cover.painting,
                colors = itemColors,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.play_cover_painter), style = Paper.type.button) },
                onClick = {
                    open = false
                    onPainter()
                },
                colors = itemColors,
            )
        }
    }
}

/**
 * How much of the story the narrator is sent, by stops along a line, the story's own among them when it is none of
 * them. It holds where it is let go; the line follows the finger until then.
 */
@Composable
private fun Memory(context: Int, onPick: (Int) -> Unit) {
    val stops = remember(context) { contexts(context) }
    var held by remember(context) { mutableStateOf<Int?>(null) }
    val at = held ?: stops.indexOf(context)
    Column(Modifier.padding(top = 20.dp)) {
        KnobName(R.string.play_style_context, contextLabel(stops[at]))
        PaperSlider(
            value = at.toFloat(),
            onValueChange = { held = it.roundToInt() },
            onValueChangeFinished = { held?.let { if (stops[it] != context) onPick(stops[it]) } },
            valueRange = 0f..stops.lastIndex.toFloat(),
            steps = (stops.size - 2).coerceAtLeast(0),
        )
    }
}

/**
 * One sampler on one line: its name, a slider and the value it is at. Unset, the thumb is hollow where the model's
 * own default sits; it holds where it is let go, which the session may read as unset again.
 */
@Composable
private fun SamplerRow(line: SamplerLine, onTune: (Sampler, Double) -> Unit) {
    var held by remember(line) { mutableStateOf<Float?>(null) }
    val shown = held ?: line.shown.toFloat()
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(line.sampler.label()),
            style = Paper.type.label,
            color = Paper.colors.muted,
            modifier = Modifier.width(SAMPLER_NAME_WIDTH),
        )
        PaperSlider(
            value = shown,
            onValueChange = { held = it },
            onValueChangeFinished = { held?.let { onTune(line.sampler, it.toDouble()) } },
            valueRange = line.range.start.toFloat()..line.range.endInclusive.toFloat(),
            set = held != null || line.isSet,
            modifier = Modifier.weight(1f),
        )
        Text(
            samplerValue(line, shown.toDouble()),
            style = Paper.type.own,
            color = if (held != null || line.isSet) Paper.colors.lead else Paper.colors.faint,
            maxLines = 1,
            modifier = Modifier.width(SAMPLER_VALUE_WIDTH).padding(start = 8.dp),
        )
    }
}

/** The author's note, its first lines in the player's voice; all of it opens the note on its own page. */
@Composable
private fun Note(note: String?, onOpen: () -> Unit) {
    val name = stringResource(R.string.play_style_note)
    Column(
        Modifier
            .padding(top = 20.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = name, onClick = onOpen)
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(name, style = Paper.type.label, color = Paper.colors.muted)
        if (note.isNullOrBlank()) {
            Icon(PaperIcons.Pen, contentDescription = null, tint = Paper.colors.faint, modifier = Modifier.size(20.dp))
        } else {
            Text(
                note,
                style = Paper.type.own,
                color = Paper.colors.lead,
                maxLines = NOTE_PREVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The author's note alone on the sheet, the keyboard up. However the page is left, back, done or the sheet swiped
 * away, what was written is kept.
 */
@Composable
private fun NotePage(note: String, onKeep: (String) -> Unit, onDone: () -> Unit) {
    val field = rememberTextFieldState(note)
    val keep by rememberUpdatedState(onKeep)
    DisposableEffect(field) { onDispose { keep(field.text.toString()) } }
    BackHandler(onBack = onDone)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val name = stringResource(R.string.play_style_note)
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GhostIconButton(PaperIcons.Back, stringResource(R.string.play_back), onClick = onDone)
            Text(
                name,
                style = Paper.type.label,
                color = Paper.colors.muted,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            GhostIconButton(
                PaperIcons.Keep,
                stringResource(R.string.play_style_done),
                onClick = onDone,
                tint = Paper.colors.ink,
            )
        }
        PaperField(
            state = field,
            label = name,
            style = Paper.type.body.copy(lineHeight = 1.4.em),
            maxLength = StoryStyle.MAX_NOTE_LENGTH,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .heightIn(min = 160.dp, max = 420.dp)
                .focusRequester(focus),
        )
    }
}

/** The contexts to choose between, with the story's own among them when it is none of them. */
private fun contexts(current: Int): List<Int> = (StoryStyle.CONTEXTS + current).distinct().sorted()

/** "8K", or the tokens themselves when they are not whole thousands. */
@Composable
private fun contextLabel(tokens: Int): String = if (tokens % THOUSAND == 0) {
    stringResource(R.string.play_style_context_thousands, tokens / THOUSAND)
} else {
    tokens.toString()
}

/** A whole sampler as its number, off at 0; any other to two places at most, and one at least: "0.9", "1.0". */
@Composable
private fun samplerValue(line: SamplerLine, value: Double): String = when {
    line.whole && value.roundToInt() == 0 -> stringResource(R.string.play_style_top_k_off)
    line.whole -> value.roundToInt().toString()
    else -> BigDecimal(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        .let { if (it.scale() < 1) it.setScale(1) else it }
        .toPlainString()
}

private const val THOUSAND = 1_000
private const val NOTE_PREVIEW_LINES = 2
private val COVER_WIDTH = 48.dp
private val COVER_HEIGHT = 72.dp
private val SAMPLER_NAME_WIDTH = 64.dp
private val SAMPLER_VALUE_WIDTH = 52.dp

private fun Sampler.label(): Int = when (this) {
    Sampler.Temperature -> R.string.play_style_temperature
    Sampler.TopP -> R.string.play_style_top_p
    Sampler.TopK -> R.string.play_style_top_k
}

private fun Staging.label(): Int = when (this) {
    Staging.Narrator -> R.string.play_style_staging_narrator
    Staging.Ensemble -> R.string.play_style_staging_cast
    Staging.Authored -> R.string.play_style_staging_author
}

private fun StoryStyle.Length.label(): Int = when (this) {
    StoryStyle.Length.Short -> R.string.play_style_short
    StoryStyle.Length.Medium -> R.string.play_style_medium
    StoryStyle.Length.Long -> R.string.play_style_long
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

private const val BREATH_LOW = 0.45f
private const val BREATH_MS = 900
