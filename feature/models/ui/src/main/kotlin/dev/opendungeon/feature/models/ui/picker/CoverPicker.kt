package dev.opendungeon.feature.models.ui.picker

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.core.ui.errorMessages
import dev.opendungeon.feature.models.domain.CoverPicker
import dev.opendungeon.feature.models.domain.CoverPickerEvent
import dev.opendungeon.feature.models.domain.CoverPickerState
import dev.opendungeon.feature.models.ui.BusyLine
import dev.opendungeon.feature.models.ui.PageHeader
import dev.opendungeon.feature.models.ui.R
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

sealed interface CoverPickerIntent {
    data class Choose(val id: ModelId) : CoverPickerIntent

    data object Refresh : CoverPickerIntent
}

sealed interface CoverPickerEffect {
    /** The painter is kept: back to where the player came from. */
    data object Leave : CoverPickerEffect

    data class ShowFailure(val error: DataError) : CoverPickerEffect
}

/** A translator: intents go to the picker as verbs, its state comes back as UI state, its events as effects. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class CoverPickerViewModel(pickerFactory: CoverPicker.Factory) :
    MviViewModel<CoverPickerState, CoverPickerIntent, CoverPickerEffect>(CoverPickerState()) {

    private val picker = pickerFactory.create(viewModelScope)

    init {
        picker.state.onEach { state -> reduce { state } }.launchIn(viewModelScope)
        picker.events.onEach { event ->
            sendEffect(
                when (event) {
                    is CoverPickerEvent.Chosen -> CoverPickerEffect.Leave
                    is CoverPickerEvent.Failed -> CoverPickerEffect.ShowFailure(event.error)
                },
            )
        }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: CoverPickerIntent) = when (intent) {
        is CoverPickerIntent.Choose -> picker.choose(intent.id)
        CoverPickerIntent.Refresh -> picker.refresh()
    }
}

@Composable
fun CoverPickerRoute(onBack: () -> Unit, viewModel: CoverPickerViewModel = metroViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val messages = errorMessages()
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            CoverPickerEffect.Leave -> onBack()
            is CoverPickerEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(messages.of(effect.error))
            }
        }
    }
    CoverPickerScreen(state, notices, viewModel::onIntent, onBack)
}

/** Stateless: the models that paint covers, the one in use marked. */
@Composable
fun CoverPickerScreen(
    state: CoverPickerState,
    notices: SnackbarHostState,
    onIntent: (CoverPickerIntent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.fillMaxSize().background(Paper.colors.paper).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            if (state.loading) BusyLine() else Spacer(Modifier.height(2.dp))
            PageHeader(title = stringResource(R.string.cover_picker_title), onBack = onBack) {
                GhostTextButton(
                    text = stringResource(R.string.picker_refresh),
                    onClick = { onIntent(CoverPickerIntent.Refresh) },
                    enabled = !state.loading,
                )
            }
            state.failed?.let { Missing(it, onRetry = { onIntent(CoverPickerIntent.Refresh) }) }
            LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                items(state.models, key = { it.id.value }) { model ->
                    ChoiceRow(model.id == state.chosen, onClick = { onIntent(CoverPickerIntent.Choose(model.id)) }) {
                        Text(
                            model.name,
                            style = Paper.type.cardText,
                            color = Paper.colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            model.id.value,
                            style = Paper.type.caption,
                            color = Paper.colors.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = Paper.colors.divider)
                }
            }
        }
        PaperNotices(notices, Modifier.align(Alignment.BottomCenter))
    }
}
