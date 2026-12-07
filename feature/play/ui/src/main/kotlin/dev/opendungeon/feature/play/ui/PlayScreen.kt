package dev.opendungeon.feature.play.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.ActionPill
import dev.opendungeon.core.designsystem.component.FloatingIconButton
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.assistant.AssistantState
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.feature.play.domain.ChronicleState
import dev.opendungeon.feature.play.domain.ComposerState
import dev.opendungeon.feature.play.domain.LeaveAnswer
import dev.opendungeon.feature.play.domain.Play
import dev.opendungeon.feature.play.domain.PlayFailure
import dev.opendungeon.feature.play.domain.PlayState
import dev.opendungeon.feature.play.domain.Primary
import dev.opendungeon.feature.play.domain.Refusal
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PlayRoute(
    story: StoryId,
    onLeave: () -> Unit,
    onModels: () -> Unit,
    onStoryModel: () -> Unit,
    onCoverModel: () -> Unit,
    onSummaryModel: () -> Unit,
    storyOverview: StoryOverview,
    viewModel: PlayViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failures = failureMessages()
    var hint by remember { mutableStateOf<Hint?>(null) }
    var unexpected by remember { mutableStateOf<Throwable?>(null) }
    LaunchedEffect(viewModel, story) { viewModel.onIntent(PlayIntent.Open(story)) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(HINT_MILLIS)
            hint = null
        }
    }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            PlayEffect.Leave -> onLeave()
            PlayEffect.OpenModels -> onModels()
            PlayEffect.OpenStoryModel -> onStoryModel()
            PlayEffect.OpenCoverModel -> onCoverModel()
            PlayEffect.OpenSummaryModel -> onSummaryModel()
            // A new hint restarts the wait, even when it says the same thing again.
            is PlayEffect.ShowRefusal -> hint = Hint(effect.reason, serial = (hint?.serial ?: 0) + 1)
            // A bug is shown whole, to be reported; a failure that was expected is a passing notice.
            is PlayEffect.ShowFailure -> when (val failure = effect.failure) {
                is PlayFailure.Unexpected -> unexpected = failure.cause
                is PlayFailure.Storage, is PlayFailure.Drafting -> {
                    notices.currentSnackbarData?.dismiss()
                    notices.showSnackbar(failures.of(failure))
                }
            }
        }
    }
    unexpected?.let { cause -> UnexpectedDialog(cause, onDismiss = { unexpected = null }) }
    PlayScreen(
        story = story,
        state = state,
        hint = hint?.reason,
        notices = notices,
        failures = failures,
        storyOverview = storyOverview,
        onIntent = viewModel::onIntent,
    )
}

/** A refusal said back on the line above the bar for a moment. */
private data class Hint(val reason: Refusal, val serial: Int)

/** Stateless: the story on one paper page, the newest beat at the bottom, the player's turn under it. */
@Composable
internal fun PlayScreen(
    story: StoryId,
    state: PlayUiState,
    hint: Refusal?,
    notices: SnackbarHostState,
    failures: FailureMessages,
    storyOverview: StoryOverview,
    onIntent: (PlayIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onIntent(PlayIntent.Back) }
    var menu by rememberSaveable { mutableStateOf<Menu?>(null) }
    val playing = (state.play as? Play.Playing)?.state
    Box(modifier.fillMaxSize()) {
        PlayPage(story, state, hint, notices, failures, onIntent, onMenu = { menu = it })
        // The story is a page of its own over play, not a sheet: everything it is fits on it.
        if (playing != null && menu == Menu.Story) {
            StoryLayer(
                setup = playing.setup,
                chronicle = playing.chronicle,
                busy = state.chronicle.busy,
                overview = storyOverview,
                onKeep = { revision -> onIntent(PlayIntent.ReviseSetup(revision)) },
                actions = SoFarActions(
                    onRewrite = { passage, text -> onIntent(PlayIntent.RewritePassage(passage, text)) },
                    onAdd = { text -> onIntent(PlayIntent.AddToChronicle(text)) },
                    onResummarize = { onIntent(PlayIntent.Resummarize) },
                    onCondense = { onIntent(PlayIntent.Condense) },
                ),
                onClose = { menu = null },
            )
        }
    }
    if (playing != null) {
        MenuSheet(menu, playing, state.assistant, state.chronicle, failures, onIntent, onClose = { menu = null })
    }
}

/** The play page itself: the header with its menu over the story, or what keeps the story from showing. */
@Composable
private fun PlayPage(
    story: StoryId,
    state: PlayUiState,
    hint: Refusal?,
    notices: SnackbarHostState,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    onMenu: (Menu) -> Unit,
) {
    val playing = (state.play as? Play.Playing)?.state
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper.colors.paper)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Header(
                // Back closes an open edit, guide or rewrite first, as system back does.
                onBack = { onIntent(if (playing?.composer != null) PlayIntent.Cancel else PlayIntent.Back) },
                menu = menuOf(playing),
                onMenu = onMenu,
            )
            when (val play = state.play) {
                // Reading a story takes a moment; an empty page is calmer than a flash of a spinner.
                Play.Opening -> Unit
                Play.Missing -> MissingPage(onBack = { onIntent(PlayIntent.Back) })
                is Play.Unreadable -> UnreadablePage(
                    cause = failures.of(play.error),
                    onTryAgain = { onIntent(PlayIntent.Open(story)) },
                )
                is Play.Playing -> PlayingPage(play.state, hint, failures, onIntent)
            }
        }
        PaperNotices(notices, Modifier.align(Alignment.BottomCenter))
    }
}

/** What waits behind the icon at the top right; none is played every turn. */
private enum class Menu(
    @StringRes val title: Int,
) {
    Story(R.string.play_story),
    Assistant(R.string.play_assistant),
    Settings(R.string.play_settings_title),
    Context(R.string.play_context),
}

/**
 * What the menu offers now: the assistant once the story is open, the story and settings while nothing is written,
 * and what the narrator was sent once a beat was asked for.
 */
private fun menuOf(playing: PlayState?): List<Menu> = when {
    playing == null -> emptyList()
    playing.writing != null -> listOf(Menu.Assistant)
    else -> Menu.entries.filter { it != Menu.Context }
} + listOfNotNull(Menu.Context.takeIf { playing?.sent != null })

/** The sheet for what was picked from the menu, if any; the story opens as a page instead. */
@Composable
private fun MenuSheet(
    open: Menu?,
    playing: PlayState,
    assistant: AssistantState,
    chronicle: ChronicleState,
    failures: FailureMessages,
    onIntent: (PlayIntent) -> Unit,
    onClose: () -> Unit,
) {
    when (open) {
        null, Menu.Story -> Unit
        Menu.Assistant -> AssistantSheet(assistant, failures, onIntent, onDismiss = onClose)
        Menu.Context -> playing.sent?.let { ContextSheet(it, onDismiss = onClose) }
        Menu.Settings -> SettingsSheet(
            style = playing.style,
            limits = playing.setup.limits,
            model = playing.model,
            summary = chronicle.model,
            cover = playing.cover,
            onRepaint = { onIntent(PlayIntent.RepaintCover) },
            onPainter = {
                onClose()
                onIntent(PlayIntent.ChooseCoverModel)
            },
            onKeep = { style, limits ->
                onClose()
                keepSettings(playing, style, limits, onIntent)
            },
            onModel = {
                onClose()
                onIntent(PlayIntent.ChooseStoryModel)
            },
            onSummaryModel = {
                onClose()
                onIntent(PlayIntent.ChooseSummaryModel)
            },
            onDismiss = onClose,
        )
    }
}

/** Keeps what the settings sheet chose: the style, and what may be shown when that changed. */
private fun keepSettings(playing: PlayState, style: StoryStyle, limits: ContentLimits, onIntent: (PlayIntent) -> Unit) {
    onIntent(PlayIntent.SetStyle(style))
    if (limits != playing.setup.limits) onIntent(PlayIntent.ReviseSetup(playing.setup.copy(limits = limits)))
}

/**
 * Back, and at the other end one icon for what is not played every turn: the story itself with its people, the
 * assistant once the story is open, and the settings that steer how it is written.
 */
@Composable
private fun Header(onBack: () -> Unit, menu: List<Menu>, onMenu: (Menu) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GhostIconButton(PaperIcons.Back, stringResource(R.string.play_back), onClick = onBack)
        Spacer(Modifier.weight(1f))
        if (menu.isNotEmpty()) {
            Box {
                GhostIconButton(PaperIcons.Settings, stringResource(R.string.play_settings), onClick = { open = true })
                DropdownMenu(
                    expanded = open,
                    onDismissRequest = { open = false },
                    shape = RoundedCornerShape(16.dp),
                    containerColor = Paper.colors.card,
                ) {
                    menu.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(item.title), style = Paper.type.button, color = Paper.colors.ink)
                            },
                            onClick = {
                                open = false
                                onMenu(item)
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * The playing page gives the story the screen and shows only what the moment needs. While a model writes, that is
 * one floating Stop. Once it is done, the turn and its controls wait at the page's end, and a reader further up gets a
 * floating way back down instead. An open note or edit is the exception: its answers stay docked under it, in reach
 * while the player types.
 */
@Composable
private fun PlayingPage(state: PlayState, hint: Refusal?, failures: FailureMessages, onIntent: (PlayIntent) -> Unit) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // A beat open for editing keeps its answers docked under the page; a guide is written in the turn's own field, and
    // a rewrite asks on its own sheet.
    val rewrite = state.composer?.takeIf { it.kind == ComposerState.Kind.Reason }
    // Back closes an open edit, guide or rewrite, as Cancel does, before it leaves the story.
    BackHandler(enabled = state.composer != null) { onIntent(PlayIntent.Cancel) }
    val docked = state.composer?.kind == ComposerState.Kind.Edit
    val floating = floatingOf(state, docked, away = list.isAwayFromEnd())
    Box(Modifier.fillMaxSize()) {
        StoryPage(
            state = state,
            list = list,
            turn = docked || state.writing == null,
            onIntent = onIntent,
            modifier = Modifier.fillMaxSize(),
            room = when {
                docked -> DOCKED_ROOM.dp
                floating == Floating.Stop -> FLOATING_ROOM.dp
                else -> 0.dp
            },
        ) {
            TurnBox(state, hint, failures, onIntent, withActions = !docked)
        }
        // An edit's answers float over the page with no band behind them; the page keeps room to scroll clear.
        if (docked) {
            Column(Modifier.align(Alignment.BottomCenter)) {
                StatusLine(state, hint, failures, onIntent)
                PlayBar(state, onIntent)
            }
        }
        FloatingControl(
            floating = floating,
            hint = hint,
            onIntent = onIntent,
            onDown = { scope.launch { list.animateScrollToItem(0) } },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
    rewrite?.let { RewriteSheet(it, canRewrite = (state.primary as? Primary.Submit)?.enabled == true, onIntent) }
    if (state.confirmingLeave) LeaveSheet(onIntent)
}

/** What floats over the page's end, if anything. */
private enum class Floating { None, Stop, Down }

private fun floatingOf(state: PlayState, docked: Boolean, away: Boolean): Floating = when {
    docked -> Floating.None
    state.writing != null -> Floating.Stop
    away -> Floating.Down
    else -> Floating.None
}

/**
 * Whether the reader has gone up from the page's end far enough to lose the turn's controls. The list is laid out
 * bottom up, so its end is its start.
 */
@Composable
private fun LazyListState.isAwayFromEnd(): Boolean {
    val slack = with(LocalDensity.current) { END_SLACK.dp.roundToPx() }
    val away by remember(this, slack) {
        derivedStateOf { firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > slack }
    }
    return away
}

/**
 * Over the middle of the page's end: Stop while a model writes, with why a tap was refused above it, or the way
 * back down to the turn for a reader further up.
 */
@Composable
private fun FloatingControl(
    floating: Floating,
    hint: Refusal?,
    onIntent: (PlayIntent) -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedContent(
        targetState = floating,
        transitionSpec = { fadeIn(tween(FADE_IN_MILLIS)) togetherWith fadeOut(tween(FADE_OUT_MILLIS)) },
        contentAlignment = Alignment.BottomCenter,
        label = "floating control",
        modifier = modifier.padding(bottom = 16.dp),
    ) { shown ->
        when (shown) {
            Floating.Stop -> Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                hint?.let { RefusalNote(it) }
                ActionPill(
                    text = stringResource(R.string.play_stop),
                    icon = PaperIcons.Stop,
                    onClick = { onIntent(PlayIntent.Stop) },
                    running = true,
                )
            }
            Floating.Down -> FloatingIconButton(PaperIcons.Down, stringResource(R.string.play_to_end), onClick = onDown)
            Floating.None -> Unit
        }
    }
}

@Composable
private fun MissingPage(onBack: () -> Unit) {
    NoStory(
        title = stringResource(R.string.play_missing_title),
        note = stringResource(R.string.play_missing_note),
        action = stringResource(R.string.play_back),
        onAction = onBack,
    )
}

@Composable
private fun UnreadablePage(cause: String, onTryAgain: () -> Unit) {
    NoStory(
        title = stringResource(R.string.play_unreadable_title),
        note = cause,
        action = stringResource(R.string.play_open_again),
        onAction = onTryAgain,
    )
}

/** The page when there is no story to show, said plainly, with the one thing that helps. */
@Composable
private fun NoStory(title: String, note: String, action: String, onAction: () -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Text(note, style = Paper.type.button, color = colors.muted)
        GhostTextButton(action, onClick = onAction, emphasised = true, modifier = Modifier.padding(top = 8.dp))
    }
}

/**
 * Leaving while a model writes stops it, so the player says so first, on a sheet from the bottom.
 * Dismissing the sheet is staying.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LeaveSheet(onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    PaperSheet(onDismiss = { onIntent(PlayIntent.AnswerLeave(LeaveAnswer.Stay)) }) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.play_leave_title),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.play_leave_note), style = Paper.type.button, color = colors.muted)
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.play_stay), onClick = {
                    onIntent(PlayIntent.AnswerLeave(LeaveAnswer.Stay))
                })
                SheetButton(
                    stringResource(R.string.play_leave),
                    onClick = { onIntent(PlayIntent.AnswerLeave(LeaveAnswer.Leave)) },
                    ink = true,
                )
            }
        }
    }
}

private const val FADE_IN_MILLIS = 140
private const val FADE_OUT_MILLIS = 90

/** Room under the story for the floating Stop, so the words being written never run under it. */
private const val FLOATING_ROOM = 88

/** Room under the page for an edit's floating answers, so its last lines scroll clear of them. */
private const val DOCKED_ROOM = 104

/** How far up from the page's end the reader may scroll before the way back down floats in. */
private const val END_SLACK = 24

/** Long enough to read a short line, short enough not to linger over the next tap. */
private const val HINT_MILLIS = 2600L
