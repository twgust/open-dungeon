package dev.opendungeon.feature.newstory.ui.start

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.newstory.domain.Notice
import dev.opendungeon.feature.newstory.domain.StartScreen
import dev.opendungeon.feature.newstory.domain.StartState
import dev.opendungeon.feature.newstory.ui.R
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.delay

@Composable
fun StartRoute(
    onLeave: () -> Unit,
    onModels: () -> Unit,
    onBegin: (StoryId) -> Unit,
    viewModel: StartViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.onIntent(StartIntent.Open) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            StartEffect.Leave -> onLeave()
            is StartEffect.Begin -> onBegin(effect.story)
            StartEffect.OpenModels -> onModels()
        }
    }
    StartScreen(state, viewModel::onIntent)
}

/**
 * Stateless: setting a story up, one screen at a time. The overview lists the four parts; each opens to its words, and
 * its words open to be edited in full.
 */
@Composable
fun StartScreen(state: StartUiState, onIntent: (StartIntent) -> Unit, modifier: Modifier = Modifier) {
    BackHandler { onIntent(StartIntent.Back) }
    Box(
        modifier
            .fillMaxSize()
            .background(Paper.colors.paper)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .imePadding(),
    ) {
        when (state) {
            StartUiState.Loading -> Unit
            is StartUiState.Unreadable -> Unreadable(state, onIntent)
            is StartUiState.Ready -> Ready(state.start, onIntent)
        }
    }
}

@Composable
private fun Ready(state: StartState, onIntent: (StartIntent) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        AnimatedContent(
            targetState = state.screen,
            // A screen is redrawn in place as it changes; only going to another screen fades.
            contentKey = { screen -> screenKey(screen) },
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "start",
        ) { screen ->
            when (screen) {
                StartScreen.Overview -> OverviewBody(state, onIntent)
                is StartScreen.PartOpen -> PartBody(screen, onIntent)
                is StartScreen.Cards -> CardsBody(screen, onIntent)
                is StartScreen.Limits -> LimitsPage(screen, onIntent)
                is StartScreen.Editing -> EditorBody(screen, onIntent)
            }
        }
        NoticeLine(
            notice = state.notice,
            onIntent = onIntent,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 96.dp),
        )
    }
}

/** Which screen this is, apart from what it shows: each part, and each text being edited, is a screen of its own. */
private fun screenKey(screen: StartScreen): Any = when (screen) {
    is StartScreen.PartOpen -> screen.part
    is StartScreen.Editing -> screen.target
    else -> screen::class
}

@Composable
private fun LimitsPage(screen: StartScreen.Limits, onIntent: (StartIntent) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack = { onIntent(StartIntent.Back) })
        PageTitle(stringResource(R.string.start_limits))
        LimitsBody(
            limits = screen.limits,
            onChange = { onIntent(StartIntent.SetLimits(it)) },
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        )
    }
}

@Composable
private fun Unreadable(state: StartUiState.Unreadable, onIntent: (StartIntent) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack = { onIntent(StartIntent.Back) })
        Text(
            failureMessages().of(state.error),
            style = Paper.type.body,
            color = Paper.colors.lead,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(24.dp),
        )
    }
}

/** The row at the top of every screen: back at the start, and [end] at the end. */
@Composable
internal fun TopRow(onBack: () -> Unit, end: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GhostIconButton(PaperIcons.Back, stringResource(R.string.start_back), onClick = onBack)
        Spacer(Modifier.weight(1f))
        end()
    }
}

/** A screen's name, large, under its top row. */
@Composable
internal fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = Paper.type.prompt,
        color = Paper.colors.ink,
        modifier = modifier.padding(horizontal = 24.dp).semantics { heading() },
    )
}

/**
 * The change just made, with its undo when it has one. It goes by itself after a while, since leaving it is keeping
 * the change.
 */
@Composable
private fun NoticeLine(notice: Notice?, onIntent: (StartIntent) -> Unit, modifier: Modifier = Modifier) {
    val intents by rememberUpdatedState(onIntent)
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(NOTICE_MILLIS)
            intents(StartIntent.DismissNotice)
        }
    }
    val failures = failureMessages()
    val message = when (notice) {
        null -> null
        is Notice.SavedAsPreset -> stringResource(R.string.notice_saved_as, notice.name)
        Notice.Saved -> stringResource(R.string.notice_saved)
        is Notice.Picked -> stringResource(R.string.notice_picked, notice.name)
        is Notice.DeletedPreset -> stringResource(R.string.notice_deleted, notice.name)
        is Notice.DeletedCard -> stringResource(R.string.notice_deleted, notice.name)
        is Notice.NotSaved -> failures.of(notice.error)
    }
    val undo = stringResource(R.string.notice_undo).takeUnless { notice is Notice.NotSaved }
    UndoNotice(message, undo = undo, onUndo = { onIntent(StartIntent.Undo) }, modifier = modifier)
}

private const val NOTICE_MILLIS = 5_000L
