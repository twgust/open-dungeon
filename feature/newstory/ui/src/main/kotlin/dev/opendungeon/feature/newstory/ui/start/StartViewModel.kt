package dev.opendungeon.feature.newstory.ui.start

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.feature.newstory.domain.StartOutcome
import dev.opendungeon.feature.newstory.domain.StoryStart
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * A translator: intents go to setting up as verbs, its state comes back as UI state and its outcomes as effects.
 * Every rule, and every choice of what a screen shows, lives in [StoryStart].
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class StartViewModel(startFactory: StoryStart.Factory) :
    MviViewModel<StartUiState, StartIntent, StartEffect>(StartUiState.Loading) {

    private val start = startFactory.create(viewModelScope)

    init {
        start.state.filterNotNull().onEach { state -> reduce { StartUiState.Ready(state) } }.launchIn(viewModelScope)
        start.outcomes.onEach(::onOutcome).launchIn(viewModelScope)
    }

    override fun onIntent(intent: StartIntent) = when (intent) {
        StartIntent.Open -> start.open()
        is StartIntent.OpenPart -> start.openPart(intent.part)
        StartIntent.OpenCards -> start.openCards()
        StartIntent.OpenLimits -> start.openLimits()
        StartIntent.Back -> start.back()
        is StartIntent.Pick -> start.pick(intent.preset)
        StartIntent.Edit -> start.edit()
        is StartIntent.EditCard -> start.editCard(intent.card)
        is StartIntent.NewCard -> start.newCard(intent.kind)
        is StartIntent.Type -> start.type(intent.text)
        StartIntent.Save -> start.save()
        StartIntent.Cancel -> start.cancel()
        is StartIntent.Discard -> start.discard(intent.confirmed)
        StartIntent.DeleteCard -> start.deleteCard()
        is StartIntent.Rename -> start.rename(intent.preset)
        is StartIntent.TypeName -> start.typeName(intent.name)
        is StartIntent.FinishRename -> start.finishRename(intent.confirmed)
        is StartIntent.DeletePreset -> start.deletePreset(intent.preset)
        StartIntent.Undo -> start.undo()
        StartIntent.DismissNotice -> start.dismissNotice()
        is StartIntent.SetLimits -> start.setLimits(intent.limits)
        StartIntent.Begin -> start.begin()
        // Choosing a model is the models screen's work; going there is navigation, not a rule.
        StartIntent.ChooseModel -> sendEffect(StartEffect.OpenModels)
    }

    private fun onOutcome(outcome: StartOutcome) = when (outcome) {
        StartOutcome.Left -> sendEffect(StartEffect.Leave)
        is StartOutcome.Begun -> sendEffect(StartEffect.Begin(outcome.story))
        is StartOutcome.Failed -> reduce { StartUiState.Unreadable(outcome.error) }
    }
}
