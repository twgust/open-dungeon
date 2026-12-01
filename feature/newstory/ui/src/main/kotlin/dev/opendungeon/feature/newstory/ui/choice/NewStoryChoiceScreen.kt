package dev.opendungeon.feature.newstory.ui.choice

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.Ornament
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.feature.newstory.domain.DraftSketch
import dev.opendungeon.feature.newstory.ui.R
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun NewStoryChoiceRoute(
    onSeedPath: () -> Unit,
    onCustomPath: () -> Unit,
    onLeave: () -> Unit,
    viewModel: NewStoryChoiceViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.onIntent(ChoiceIntent.Open) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            ChoiceEffect.OpenSeeded -> onSeedPath()
            ChoiceEffect.OpenCustom -> onCustomPath()
            ChoiceEffect.Leave -> onLeave()
        }
    }
    NewStoryChoiceScreen(state, viewModel::onIntent)
}

/**
 * Stateless: the way into a story as two cards that share the screen. A story left half made is offered back first,
 * as resume or start anew; then the two paths, the fast one first.
 */
@Composable
fun NewStoryChoiceScreen(state: ChoiceUiState, onIntent: (ChoiceIntent) -> Unit, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Column(modifier.fillMaxSize().background(colors.paper).safeDrawingPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GhostIconButton(PaperIcons.Back, stringResource(R.string.wizard_back), onClick = {
                onIntent(ChoiceIntent.Back)
            })
        }
        Text(
            stringResource(R.string.choice_title),
            style = Paper.type.prompt.copy(fontSize = 46.sp),
            color = colors.ink,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp).semantics { heading() },
        )
        Ornament(Modifier.padding(top = 14.dp, bottom = 24.dp))
        AnimatedContent(
            targetState = state.stage,
            contentKey = { it::class },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "choice",
            modifier = Modifier.weight(1f),
        ) { stage ->
            Column(
                Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (stage) {
                    ChoiceStage.Reading -> Unit
                    is ChoiceStage.Resume -> ResumeCards(stage, onIntent)
                    ChoiceStage.Paths -> PathCards(onIntent)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ResumeCards(stage: ChoiceStage.Resume, onIntent: (ChoiceIntent) -> Unit) {
    PathCard(
        name = stringResource(R.string.choice_resume),
        icon = PaperIcons.Pen,
        onClick = { onIntent(ChoiceIntent.ResumeDraft) },
    ) {
        DraftLines(stage.draft)
    }
    PathCard(
        name = stringResource(R.string.choice_start_new),
        icon = PaperIcons.Wand,
        onClick = { onIntent(ChoiceIntent.StartNew) },
    ) {
        if (stage.failed) {
            Text(stringResource(R.string.choice_start_new_failed), style = Paper.type.body, color = Paper.colors.lead)
        }
    }
}

@Composable
private fun ColumnScope.PathCards(onIntent: (ChoiceIntent) -> Unit) {
    PathCard(
        name = stringResource(R.string.choice_seeded),
        icon = PaperIcons.Die,
        onClick = { onIntent(ChoiceIntent.Seeded) },
    ) {
        Text(stringResource(R.string.choice_seeded_note), style = Paper.type.body, color = Paper.colors.muted)
    }
    PathCard(
        name = stringResource(R.string.choice_custom),
        icon = PaperIcons.Pen,
        onClick = { onIntent(ChoiceIntent.Custom) },
    ) {
        Text(stringResource(R.string.choice_custom_note), style = Paper.type.body, color = Paper.colors.muted)
    }
}

/** The draft as far as it got: its genres in small capitals, and its premise as the story would tell it. */
@Composable
private fun ColumnScope.DraftLines(draft: DraftSketch) {
    val colors = Paper.colors
    if (draft.genres.isNotEmpty()) {
        Text(draft.genres.joinToString("  ·  ").uppercase(), style = Paper.type.label, color = colors.muted)
    }
    draft.premise?.let {
        Text(
            it,
            style = Paper.type.story.copy(fontStyle = FontStyle.Italic, fontSize = 17.sp),
            color = colors.inkSoft,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * One way in, as a card the whole of which is the button: its mark in a ring at the top, a faint print of the same
 * mark behind, and its large name with [below] at the foot.
 */
@Composable
private fun ColumnScope.PathCard(
    name: String,
    icon: ImageVector,
    onClick: () -> Unit,
    below: @Composable ColumnScope.() -> Unit,
) {
    val colors = Paper.colors
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.hairline, shape)
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = colors.ink.copy(alpha = PRINT_ALPHA),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 36.dp, y = 36.dp).size(220.dp),
        )
        Box(
            Modifier
                .padding(24.dp)
                .size(52.dp)
                .border(1.dp, colors.dashed, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.inkSoft, modifier = Modifier.size(24.dp))
        }
        Column(
            Modifier.align(Alignment.BottomStart).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(name, style = Paper.type.cardName.copy(fontSize = 38.sp, lineHeight = 1.1.em), color = colors.ink)
            below()
        }
    }
}

private const val PRINT_ALPHA = 0.05f
