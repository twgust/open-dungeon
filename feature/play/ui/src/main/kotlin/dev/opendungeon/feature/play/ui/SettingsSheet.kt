package dev.opendungeon.feature.play.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.CoverImage
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.feature.play.domain.CoverLine
import dev.opendungeon.feature.play.domain.ModelLine
import dev.opendungeon.feature.play.domain.SummaryLine

/**
 * Everything that steers how beats are written, on one sheet from the bottom: the model, length, how much is talk,
 * pace, what may be shown, and the player's standing note. Nothing changes until it is kept; [onModel] leaves to
 * choose the model, the sheet's other changes put away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(
    style: StoryStyle,
    limits: ContentLimits,
    model: ModelLine?,
    summary: SummaryLine?,
    cover: CoverLine,
    onRepaint: () -> Unit,
    onPainter: () -> Unit,
    onKeep: (StoryStyle, ContentLimits) -> Unit,
    onModel: () -> Unit,
    onSummaryModel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = Paper.colors
    var length by rememberSaveable { mutableStateOf(style.length) }
    var staging by rememberSaveable { mutableStateOf(style.staging) }
    var context by rememberSaveable { mutableIntStateOf(style.context) }
    val note = rememberTextFieldState(style.note.orEmpty())
    var desire by rememberSaveable { mutableStateOf(limits.desire) }
    var violence by rememberSaveable { mutableStateOf(limits.violence) }
    PaperSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.play_settings_title),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            CoverChoice(cover, onRepaint, onPainter)
            ModelChoice(model, onModel)
            SummaryChoice(summary, onSummaryModel)
            Choices(R.string.play_style_staging, Staging.entries, staging, { stringResource(it.label()) }) {
                staging = it
            }
            // The cast moves in short beats of their own, so how long a narrator's beat runs is the narrator's alone.
            if (staging == Staging.Narrator) {
                Choices(R.string.play_style_length, StoryStyle.Length.entries, length, { stringResource(it.label()) }) {
                    length = it
                }
            }
            Choices(R.string.play_style_context, contexts(style.context), context, { contextLabel(it) }) {
                context = it
            }
            Choices(R.string.play_setup_desire, ContentLimits.Desire.entries, desire, { stringResource(it.label()) }) {
                desire =
                    it
            }
            Choices(R.string.play_setup_violence, ContentLimits.Violence.entries, violence, {
                stringResource(it.label())
            }) {
                violence = it
            }
            val noteLabel = stringResource(R.string.play_style_note)
            Text(noteLabel, style = Paper.type.label, color = colors.muted, modifier = Modifier.padding(top = 8.dp))
            PaperField(
                state = note,
                label = noteLabel,
                placeholder = stringResource(R.string.play_style_note_hint),
                style = Paper.type.body.copy(lineHeight = 1.4.em),
                maxLength = StoryStyle.MAX_NOTE_LENGTH,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp, max = 132.dp),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.play_cancel), onClick = onDismiss)
                SheetButton(
                    stringResource(R.string.play_style_keep),
                    onClick = {
                        onKeep(
                            StoryStyle(length, note.text.toString(), context, staging),
                            limits.copy(desire, violence),
                        )
                    },
                    ink = true,
                )
            }
        }
    }
}

/**
 * The story's cover, small, with the way to paint it anew and to choose who paints; while one is painted the picture breathes, and a painting
 * that failed says so where the button stands.
 */
@Composable
private fun CoverChoice(cover: CoverLine, onRepaint: () -> Unit, onPainter: () -> Unit) {
    val colors = Paper.colors
    val breathing by rememberInfiniteTransition(label = "painting").animateFloat(
        initialValue = 1f,
        targetValue = BREATH_LOW,
        animationSpec = infiniteRepeatable(tween(BREATH_MS), RepeatMode.Reverse),
        label = "breath",
    )
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.play_cover), style = Paper.type.label, color = colors.muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CoverImage(
                file = cover.image?.file,
                description = null,
                modifier = Modifier
                    .size(width = 56.dp, height = 84.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .alpha(if (cover.painting) breathing else 1f),
            )
            Spacer(Modifier.weight(1f))
            if (cover.failed && !cover.painting) {
                Text(stringResource(R.string.play_cover_failed), style = Paper.type.caption, color = colors.muted)
            }
            GhostTextButton(stringResource(R.string.play_cover_painter), onClick = onPainter)
            GhostTextButton(
                stringResource(R.string.play_cover_repaint),
                onClick = onRepaint,
                enabled = !cover.painting,
            )
        }
    }
}

/** The model that writes the story, and whose choice it is, with the way to choose another for this story. */
@Composable
private fun ModelChoice(model: ModelLine?, onModel: () -> Unit) {
    val colors = Paper.colors
    Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(R.string.play_style_model), style = Paper.type.label, color = colors.muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    model?.name ?: stringResource(R.string.play_style_model_none),
                    style = Paper.type.cardText,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (model != null) {
                    Text(
                        stringResource(
                            if (model.own) R.string.play_style_model_own else R.string.play_style_model_every,
                        ),
                        style = Paper.type.caption,
                        color = colors.muted,
                    )
                }
            }
            GhostTextButton(stringResource(R.string.play_style_model_change), onClick = onModel)
        }
    }
}

/**
 * The model that keeps the summary: in full ink once chosen for it, faint and slanted while it follows the story's
 * own model.
 */
@Composable
private fun SummaryChoice(summary: SummaryLine?, onChange: () -> Unit) {
    val colors = Paper.colors
    Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(R.string.play_style_summary), style = Paper.type.label, color = colors.muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            val chosen = summary?.chosen == true
            Text(
                summary?.name ?: stringResource(R.string.play_style_model_none),
                style = if (chosen) Paper.type.cardText else Paper.type.cardText.copy(fontStyle = FontStyle.Italic),
                color = if (chosen) colors.ink else colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            GhostTextButton(stringResource(R.string.play_style_model_change), onClick = onChange)
        }
    }
}

/** One knob: its name, then a pill per setting, the one in use picked. */
@Composable
internal fun <T> Choices(
    @StringRes title: Int,
    options: List<T>,
    picked: T,
    label: @Composable (T) -> String,
    onPick: (T) -> Unit,
) {
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), style = Paper.type.label, color = Paper.colors.muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                ChoicePill(
                    label(option),
                    picked = option == picked,
                    onClick = { onPick(option) },
                    style = Paper.type.button,
                )
            }
        }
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

private const val THOUSAND = 1_000

private fun Staging.label(): Int = when (this) {
    Staging.Narrator -> R.string.play_style_staging_narrator
    Staging.Ensemble -> R.string.play_style_staging_cast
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
