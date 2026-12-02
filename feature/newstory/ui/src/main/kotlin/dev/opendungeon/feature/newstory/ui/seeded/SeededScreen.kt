package dev.opendungeon.feature.newstory.ui.seeded

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.BeginButton
import dev.opendungeon.core.designsystem.component.DieButton
import dev.opendungeon.core.designsystem.component.FloatingDockRoom
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.NextArrow
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.designsystem.component.ProgressLine
import dev.opendungeon.core.designsystem.component.StepTransition
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.drafting.Seed
import dev.opendungeon.domain.story.CreationStep
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.newstory.domain.seeded.SeededBody
import dev.opendungeon.feature.newstory.domain.seeded.SeededState
import dev.opendungeon.feature.newstory.domain.seeded.SeededStep
import dev.opendungeon.feature.newstory.ui.LeaveSheet
import dev.opendungeon.feature.newstory.ui.R
import dev.opendungeon.feature.newstory.ui.failureMessages
import dev.opendungeon.feature.newstory.ui.step.ModelLineText
import dev.opendungeon.feature.newstory.ui.step.OwnWords
import dev.opendungeon.feature.newstory.ui.step.WizardDock
import dev.opendungeon.feature.newstory.ui.step.ownWords
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun SeededRoute(
    onLeave: () -> Unit,
    onModels: () -> Unit,
    onBegin: (StoryId) -> Unit,
    viewModel: SeededViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failures = failureMessages()
    LaunchedEffect(viewModel) { viewModel.onIntent(SeededIntent.Open) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            SeededEffect.Leave -> onLeave()
            is SeededEffect.Begin -> onBegin(effect.story)
            SeededEffect.OpenModels -> onModels()
            is SeededEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(failures.of(effect.failure))
            }
        }
    }
    SeededScreen(state = state, notices = notices, onIntent = viewModel::onIntent)
}

/** Stateless: the same paper page as the custom wizard, rewritten for each seeded step. */
@Composable
fun SeededScreen(
    state: SeededUiState,
    notices: SnackbarHostState,
    onIntent: (SeededIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onIntent(SeededIntent.Back) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Paper.colors.paper)
            // The page runs under the system bar at the foot; the dock floating there keeps clear of it.
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            when (state) {
                SeededUiState.Loading -> ProgressLine(progress = 0f)
                is SeededUiState.Ready -> StepPage(state.wizard, onIntent)
            }
        }
        PaperNotices(notices, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ColumnScope.StepPage(state: SeededState, onIntent: (SeededIntent) -> Unit) {
    ProgressLine(progress = state.progress)
    // The shelf is the seed step's only setting, so it sits in the top bar rather than taking rows of the page.
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp)) {
        GhostIconButton(
            PaperIcons.Back,
            stringResource(R.string.wizard_back),
            onClick = { onIntent(SeededIntent.Back) },
            modifier = Modifier.align(Alignment.CenterStart),
        )
        (state.body as? SeededBody.Seed)?.let { body ->
            ShelfMenu(
                body.shelves,
                onPick = { onIntent(SeededIntent.PickShelf(it)) },
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
    StepTransition(state = state, stepOf = SeededState::step, modifier = Modifier.weight(1f)) { shown ->
        Box(Modifier.fillMaxSize()) {
            Stage(shown, onIntent, Modifier.fillMaxSize())
            Dock(shown, onIntent, Modifier.align(Alignment.BottomCenter))
        }
    }
    if (state.confirmingLeave) {
        LeaveSheet(note = R.string.seeded_leave_note, onAnswer = { onIntent(SeededIntent.AnswerLeave(it)) })
    }
}

/**
 * The step's body. The seed holds its sentence still and rolls only the words for its blank; the later steps are
 * read top to bottom, so the whole page scrolls. Either way the page runs on under the dock with room to clear it.
 */
@Composable
private fun Stage(state: SeededState, onIntent: (SeededIntent) -> Unit, modifier: Modifier = Modifier) {
    val writer: @Composable () -> Unit = {
        state.writer?.let { ModelLineText(it, onChoose = { onIntent(SeededIntent.ChooseModel) }) }
    }
    when (val body = state.body) {
        is SeededBody.Seed -> SeedBody(
            body,
            onIntent,
            modifier = modifier.padding(top = state.step.topPadding),
            footer = writer,
        )
        is SeededBody.People -> ReadingStage(state.step, writer, modifier) { PeopleBody(body, onIntent) }
        is SeededBody.Limits -> ReadingStage(state.step, writer, modifier) { SeededLimitsBody(body, onIntent) }
        is SeededBody.Making -> ReadingStage(state.step, writer, modifier) { MakingBody(body) }
    }
}

/** A step read from the top down: the whole page scrolls, ending in the writer and the room for the dock. */
@Composable
private fun ReadingStage(
    step: SeededStep,
    writer: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 32.dp, end = 32.dp, top = step.topPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        content()
        writer()
        FloatingDockRoom()
    }
}

/** The pen's words of the player's own: for the picked blank, or their own limits. */
@Composable
private fun ownWordsOf(state: SeededState, onIntent: (SeededIntent) -> Unit): OwnWords? {
    if (!state.controls.takesOwnWords) return null
    return when (val body = state.body) {
        is SeededBody.Seed -> body.suggestions?.let { shown ->
            OwnWords(
                label = stringResource(shown.kind.ownLabel),
                hint = stringResource(R.string.seeded_own_hint),
                key = shown.blank,
                onUse = { onIntent(SeededIntent.FillBlank(shown.blank, it)) },
                maxLength = Seed.MAX_FILL_LENGTH,
            )
        }
        // The limits are the custom wizard's step, so their own words are too.
        is SeededBody.Limits -> ownWords(CreationStep.Limits, onUse = { onIntent(SeededIntent.Own(it)) })
        is SeededBody.People, is SeededBody.Making -> null
    }
}

@Composable
private fun Dock(state: SeededState, onIntent: (SeededIntent) -> Unit, modifier: Modifier = Modifier) {
    val controls = state.controls
    WizardDock(
        own = ownWordsOf(state, onIntent),
        modifier = modifier,
        center = {
            if (controls.canStop) {
                GhostTextButton(
                    stringResource(R.string.wizard_stop),
                    onClick = { onIntent(SeededIntent.Stop) },
                    emphasised = true,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (state.step == SeededStep.Seed) {
                DieButton(
                    contentDescription = stringResource(R.string.seeded_die),
                    onClick = { onIntent(SeededIntent.RollSeed) },
                    enabled = controls.canRoll,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        },
        end = {
            when {
                controls.begins -> BeginButton(
                    stringResource(R.string.wizard_begin),
                    onClick = { onIntent(SeededIntent.Begin) },
                    enabled = controls.canAdvance,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
                state.step != SeededStep.Making -> NextArrow(
                    contentDescription = stringResource(R.string.wizard_next),
                    onClick = { onIntent(SeededIntent.Next) },
                    enabled = controls.canAdvance,
                    modifier = Modifier.align(Alignment.CenterEnd),
                )
            }
        },
    )
}

/** The seed stands alone in the middle of the page; the later steps lead with it at the top. */
private val SeededStep.topPadding: Dp
    get() = when (this) {
        SeededStep.Seed -> 56.dp
        SeededStep.People, SeededStep.Limits -> 40.dp
        SeededStep.Making -> 24.dp
    }
