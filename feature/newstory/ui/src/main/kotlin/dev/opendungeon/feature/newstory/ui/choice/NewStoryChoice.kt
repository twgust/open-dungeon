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

/** Where the way into a story stands: a draft is offered back first, then the two paths. */
data class ChoiceUiState(val stage: ChoiceStage = ChoiceStage.Reading)

sealed interface ChoiceStage {
    /** Finding out whether a draft waits, so neither question shows only to give way to the other. */
    data object Reading : ChoiceStage

    /** A story was left half made: resume it, or start a new one. [failed] when letting it go did not work. */
    data class Resume(val draft: DraftSketch, val failed: Boolean = false) : ChoiceStage

    /** The two paths into a new story. */
    data object Paths : ChoiceStage
}

sealed interface ChoiceIntent {
    /** The screen is showing. */
    data object Open : ChoiceIntent

    data object ResumeDraft : ChoiceIntent

    data object StartNew : ChoiceIntent

    data object Seeded : ChoiceIntent

    data object Custom : ChoiceIntent

    data object Back : ChoiceIntent
}

sealed interface ChoiceEffect {
    data object OpenSeeded : ChoiceEffect

    data object OpenCustom : ChoiceEffect

    data object Leave : ChoiceEffect
}

/** Asks the paths what waits and turns taps into navigation. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class NewStoryChoiceViewModel(private val paths: CreationPaths) :
    MviViewModel<ChoiceUiState, ChoiceIntent, ChoiceEffect>(ChoiceUiState()) {

    override fun onIntent(intent: ChoiceIntent) = when (intent) {
        ChoiceIntent.Open -> read()
        ChoiceIntent.ResumeDraft -> sendEffect(ChoiceEffect.OpenCustom)
        ChoiceIntent.StartNew -> startNew()
        ChoiceIntent.Seeded -> sendEffect(ChoiceEffect.OpenSeeded)
        ChoiceIntent.Custom -> sendEffect(ChoiceEffect.OpenCustom)
        ChoiceIntent.Back -> sendEffect(ChoiceEffect.Leave)
    }

    private fun read() {
        if (state.value.stage != ChoiceStage.Reading) return
        viewModelScope.launch {
            val draft = paths.draft()
            reduce { copy(stage = draft?.let { ChoiceStage.Resume(it) } ?: ChoiceStage.Paths) }
        }
    }

    private fun startNew() {
        val asked = state.value.stage as? ChoiceStage.Resume ?: return
        viewModelScope.launch {
            val stage = when (paths.discardDraft()) {
                is Outcome.Success -> ChoiceStage.Paths
                is Outcome.Failure -> asked.copy(failed = true)
            }
            reduce { copy(stage = stage) }
        }
    }
}
