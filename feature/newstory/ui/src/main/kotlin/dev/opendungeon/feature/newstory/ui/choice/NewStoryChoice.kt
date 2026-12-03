package dev.opendungeon.feature.newstory.ui.choice

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.feature.newstory.domain.CreationPaths
import dev.opendungeon.feature.newstory.domain.DraftSketch
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.launch

/** Where the way into a story stands: a draft left half set up is offered back before a new story starts. */
data class ChoiceUiState(val stage: ChoiceStage = ChoiceStage.Reading)

sealed interface ChoiceStage {
    /** Finding out whether a draft waits, so the question shows only when there is one. */
    data object Reading : ChoiceStage

    /** A story was left half set up: resume it, or start a new one. [failed] when letting it go did not work. */
    data class Resume(val draft: DraftSketch, val failed: Boolean = false) : ChoiceStage
}

sealed interface ChoiceIntent {
    /** The screen is showing. */
    data object Open : ChoiceIntent

    data object ResumeDraft : ChoiceIntent

    data object StartNew : ChoiceIntent

    data object Back : ChoiceIntent
}

sealed interface ChoiceEffect {
    /** On to setting up: the draft resumed, or a new one. */
    data object OpenStart : ChoiceEffect

    data object Leave : ChoiceEffect
}

/** Asks whether a draft waits and turns taps into navigation. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NewStoryChoiceViewModel(private val paths: CreationPaths) :
    MviViewModel<ChoiceUiState, ChoiceIntent, ChoiceEffect>(ChoiceUiState()) {

    override fun onIntent(intent: ChoiceIntent) = when (intent) {
        ChoiceIntent.Open -> read()
        ChoiceIntent.ResumeDraft -> sendEffect(ChoiceEffect.OpenStart)
        ChoiceIntent.StartNew -> startNew()
        ChoiceIntent.Back -> sendEffect(ChoiceEffect.Leave)
    }

    private fun read() {
        if (state.value.stage != ChoiceStage.Reading) return
        viewModelScope.launch {
            when (val draft = paths.draft()) {
                null -> sendEffect(ChoiceEffect.OpenStart)
                else -> reduce { copy(stage = ChoiceStage.Resume(draft)) }
            }
        }
    }

    private fun startNew() {
        val asked = state.value.stage as? ChoiceStage.Resume ?: return
        viewModelScope.launch {
            when (paths.discardDraft()) {
                is Outcome.Success -> sendEffect(ChoiceEffect.OpenStart)
                is Outcome.Failure -> reduce { copy(stage = asked.copy(failed = true)) }
            }
        }
    }
}
