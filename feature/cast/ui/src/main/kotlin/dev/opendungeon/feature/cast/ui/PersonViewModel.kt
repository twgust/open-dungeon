package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CastBook
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch

/**
 * A translator: the book's sheet becomes UI state, a saved card goes to the book, and a change that could not be
 * kept becomes an effect.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PersonViewModel(private val book: CastBook) :
    MviViewModel<PersonUiState, PersonIntent, PersonEffect>(PersonUiState()) {

    private var following: Pair<Pair<StoryId, CharacterId>, Job>? = null

    override fun onIntent(intent: PersonIntent) = when (intent) {
        is PersonIntent.Open -> open(intent.story, intent.person)
        is PersonIntent.SaveCard -> save(intent.text)
        PersonIntent.Back -> sendEffect(PersonEffect.Leave)
    }

    private fun open(story: StoryId, person: CharacterId) {
        if (following?.first == story to person) return
        following?.second?.cancel()
        val job = book.person(story, person)
            .onEach { sheet -> reduce { copy(sheet = sheet, missing = sheet == null) } }
            .launchIn(viewModelScope)
        following = (story to person) to job
    }

    private fun save(text: String) {
        val (story, person) = following?.first ?: return
        viewModelScope.launch {
            val outcome = book.editCard(story, person, text)
            if (outcome is Outcome.Failure) sendEffect(PersonEffect.ShowFailure(outcome.error))
        }
    }
}
