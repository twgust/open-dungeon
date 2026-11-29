package dev.opendungeon.feature.cast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.StoryClock
import dev.opendungeon.feature.cast.domain.TimeMark
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlin.math.roundToInt

@Composable
fun PersonRoute(
    story: StoryId,
    person: CharacterId,
    onLeave: () -> Unit,
    viewModel: PersonViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failed = stringResource(R.string.cast_failed)
    val full = stringResource(R.string.cast_failed_full)
    val undoFailed = stringResource(R.string.cast_undo_failed)
    LaunchedEffect(viewModel, story, person) { viewModel.onIntent(PersonIntent.Open(story, person)) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            PersonEffect.Leave -> onLeave()
            is PersonEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(if (effect.error == StorageError.Full) full else failed)
            }
            is PersonEffect.ShowUndoFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(if (effect.error == StorageError.Full) full else undoFailed)
            }
        }
    }
    PersonScreen(state, notices, viewModel::onIntent)
}

/** Stateless: one person, on three faces: who they are, what is true of them, and what they know. */
@Composable
internal fun PersonScreen(
    state: PersonUiState,
    notices: SnackbarHostState,
    onIntent: (PersonIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onIntent(PersonIntent.Back) }
    val colors = Paper.colors
    Box(modifier.fillMaxSize().background(colors.paper).safeDrawingPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GhostIconButton(
                    PaperIcons.Back,
                    stringResource(R.string.cast_back),
                    onClick = { onIntent(PersonIntent.Back) },
                )
                Box(Modifier.weight(1f))
                ChoicePill(
                    stringResource(R.string.cast_author_view),
                    picked = state.authorView,
                    onClick = { onIntent(PersonIntent.ToggleAuthorView) },
                    style = Paper.type.button,
                )
            }
            val sheet = state.sheet
            when {
                state.missing -> Gone(stringResource(R.string.cast_missing_person))
                sheet != null -> PersonPage(sheet, state.tab, onIntent)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter)) {
            PaperNotices(notices)
            UndoBar(state.removed, onUndo = { onIntent(PersonIntent.Undo) })
        }
    }
}

@Composable
private fun PersonPage(sheet: PersonSheet, tab: PersonTab, onIntent: (PersonIntent) -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(
            rememberScrollState(),
        ).padding(start = 24.dp, end = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (sheet.you) Text(stringResource(R.string.cast_you), style = Paper.type.label, color = colors.muted)
            Text(
                sheet.card.name ?: sheet.card.role ?: stringResource(R.string.cast_someone),
                style = Paper.type.cardName.copy(fontSize = 34.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            sheet.card.role?.takeIf { sheet.card.name != null }?.let {
                Text(it, style = Paper.type.cardText.copy(fontSize = 18.sp), color = colors.lead)
            }
            // What is true of them at the point shown, age first when they have one: "fifty · selkie".
            sheet.now.mapNotNull { it.value }.takeIf { it.isNotEmpty() }?.let { values ->
                Text(values.joinToString(" · "), style = Paper.type.button, color = colors.muted)
            }
        }
        if (sheet.authorView) {
            Text(stringResource(R.string.cast_author_view_on), style = Paper.type.caption, color = colors.ink)
        }
        Tabs(tab, you = sheet.you, onIntent)
        if (tab != PersonTab.Who) Scrubber(sheet.time, onScrub = { onIntent(PersonIntent.Scrub(it)) })
        when (tab) {
            PersonTab.Who -> WhoTab(sheet, onIntent)
            PersonTab.Now -> NowTab(sheet, onIntent)
            PersonTab.Knows -> KnowsTab(sheet, onIntent)
        }
    }
}

@Composable
private fun Tabs(selected: PersonTab, you: Boolean, onIntent: (PersonIntent) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PersonTab.entries.forEach { tab ->
            val label = when (tab) {
                PersonTab.Who -> if (you) R.string.cast_tab_who_you else R.string.cast_tab_who
                PersonTab.Now -> R.string.cast_tab_now
                PersonTab.Knows -> if (you) R.string.cast_tab_knows_you else R.string.cast_tab_knows
            }
            ChoicePill(
                stringResource(label),
                picked = tab == selected,
                onClick = { onIntent(PersonIntent.SelectTab(tab)) },
                style = Paper.type.button,
            )
        }
    }
}

/** Story time: drag back through the beats to see what was true, and known, then. */
@Composable
private fun Scrubber(clock: StoryClock, onScrub: (Int) -> Unit) {
    val colors = Paper.colors
    val showing = timeLabel(clock.showing, isNow = clock.isNow)
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(showing, style = Paper.type.label, color = colors.ink)
        if (clock.marks.size > 1) {
            val description = stringResource(R.string.cast_time_scrub)
            val last = clock.marks.lastIndex.toFloat()
            val slider = remember(clock.marks.size) {
                SliderState(
                    value = clock.at.toFloat(),
                    steps = (clock.marks.size - 2).coerceAtLeast(0),
                    trackRange =
                        0f..last,
                )
            }
            SideEffect { slider.value = clock.at.toFloat() }
            Slider(
                state = slider,
                onValueChange = { onScrub(it.roundToInt()) },
                colors = SliderDefaults.colors(
                    thumbColor = colors.ink,
                    activeTrackColor = colors.ink,
                    inactiveTrackColor = colors.track,
                    activeTickColor = colors.onInk,
                    inactiveTickColor = colors.hairline,
                ),
                modifier = Modifier.semantics {
                    contentDescription = description
                    stateDescription = showing
                },
            )
        }
    }
}

/** "Sunday noon · beat 3", "Before the story", with "now" when it is the latest point. */
@Composable
internal fun timeLabel(mark: TimeMark, isNow: Boolean = false): String {
    val label = when {
        mark.isStart -> stringResource(R.string.cast_time_start)
        else -> listOfNotNull(mark.time, stringResource(R.string.cast_time_beat, mark.order)).joinToString(" · ")
    }
    return if (isNow) "$label · ${stringResource(R.string.cast_time_now)}" else label
}
