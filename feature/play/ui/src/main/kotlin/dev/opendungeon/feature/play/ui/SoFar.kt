package dev.opendungeon.feature.play.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId

/**
 * What has happened so far, on a page of its own over the story: a line per event, oldest first, opened at the
 * newest, since where the story stands is what is read first. Each passage is the lines one stretch of the story
 * added; tapping one opens its lines on their own page, to correct, add to or clear. Lines folded from many passages
 * are set in italics, as the story's older past.
 *
 * Under the lines, always at hand: add a line of one's own, have the model keep what just happened, summarize again
 * from the start, and condense. Nothing is summarized unless asked for here. While the model writes the circle turns,
 * and asking for more waits until it stops.
 */
@Composable
internal fun SoFarPage(chronicle: List<Passage>, busy: Boolean, actions: SoFarActions, onBack: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val open = chronicle.firstOrNull { it.id.value == editing }
    BackHandler(onBack = onBack)
    val name = stringResource(R.string.play_so_far)
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Paper.colors.paper).safeDrawingPadding()) {
            PageTop(name, onBack)
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState(initial = Int.MAX_VALUE))
                    .padding(start = 28.dp, end = 28.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                chronicle.forEach { passage ->
                    PassageLines(passage, onClick = { editing = passage.id.value })
                }
            }
            Actions(chronicle, busy, actions, onAdd = { adding = true })
        }
        when {
            open != null -> PartPage(
                name = name,
                text = open.lines.joinToString("\n"),
                maxLength = MAX_PASSAGE_LENGTH,
                onKeep = { text ->
                    actions.onRewrite(open.id, text)
                    editing = null
                },
                onBack = { editing = null },
            )
            adding -> PartPage(
                name = name,
                text = "",
                maxLength = MAX_PASSAGE_LENGTH,
                onKeep = { text ->
                    actions.onAdd(text)
                    adding = false
                },
                onBack = { adding = false },
            )
        }
    }
}

/** Add, summarize again and condense, bottom centre. */
@Composable
private fun Actions(chronicle: List<Passage>, busy: Boolean, actions: SoFarActions, onAdd: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
    ) {
        SoFarAct(PaperIcons.Plus, stringResource(R.string.play_so_far_add), onClick = onAdd)
        // The main thing done here, set in ink: the model reads what just happened into a line.
        SoFarAct(
            PaperIcons.Wand,
            stringResource(R.string.play_so_far_capture),
            enabled = !busy,
            primary = true,
            onClick = actions.onCapture,
        )
        SoFarAct(
            PaperIcons.Retry,
            stringResource(R.string.play_so_far_resummarize),
            enabled = !busy,
            turning = busy,
            onClick = actions.onResummarize,
        )
        SoFarAct(
            PaperIcons.Condense,
            stringResource(R.string.play_so_far_condense),
            enabled = !busy && chronicle.isNotEmpty(),
            onClick = actions.onCondense,
        )
    }
}

/** A passage's lines, one under another; all of them open it. */
@Composable
private fun PassageLines(passage: Passage, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val style = if (passage.arc) Paper.type.body.copy(fontStyle = FontStyle.Italic) else Paper.type.body
        passage.lines.forEach { line ->
            Text(line, style = style, color = if (passage.arc) Paper.colors.inkSoft else Paper.colors.ink)
        }
    }
}

/** A round icon button, named for those who cannot see it; [turning] spins its icon, for work under way. */
@Composable
private fun SoFarAct(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    turning: Boolean = false,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = Paper.colors
    Box(
        Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(if (primary) colors.ink else Color.Transparent)
            .border(1.dp, if (primary) colors.ink else colors.hairline, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val angle = if (turning) {
            rememberInfiniteTransition(label = "turning").animateFloat(
                initialValue = 0f,
                targetValue = FULL_TURN,
                animationSpec = infiniteRepeatable(tween(TURN_MILLIS, easing = LinearEasing), RepeatMode.Restart),
                label = "angle",
            ).value
        } else {
            0f
        }
        Icon(
            icon,
            contentDescription = null,
            tint = if (primary) colors.paper else colors.ink,
            modifier = Modifier
                .size(22.dp)
                .rotate(angle)
                .alpha(if (enabled || turning) 1f else DISABLED_ALPHA),
        )
    }
}

/** A few lines of events, with room to spare: a passage is one stretch of the story, not a chapter. */
private const val MAX_PASSAGE_LENGTH = Passage.MAX_LINE_LENGTH * 6

private const val FULL_TURN = 360f
private const val TURN_MILLIS = 1_200
private const val DISABLED_ALPHA = 0.4f
