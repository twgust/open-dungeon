package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.story.StorageError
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

/** A translator: the book's people sheet becomes UI state, taps become navigation, and adding someone goes to the book. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PeopleViewModel(private val book: CastBook) :
    MviViewModel<PeopleUiState, PeopleIntent, PeopleEffect>(PeopleUiState()) {

    private var following: Pair<StoryId, Job>? = null

    override fun onIntent(intent: PeopleIntent) = when (intent) {
        is PeopleIntent.Open -> open(intent.story)
        is PeopleIntent.OpenPerson -> sendEffect(PeopleEffect.OpenPerson(intent.person))
        is PeopleIntent.AddPerson -> add(intent.name, intent.role)
        PeopleIntent.Back -> sendEffect(PeopleEffect.Leave)
    }

    private fun add(name: String, role: String) {
        val story = following?.first ?: return
        viewModelScope.launch {
            when (val outcome = book.addPerson(story, name, role)) {
                is Outcome.Success -> outcome.value?.let { sendEffect(PeopleEffect.OpenPerson(it)) }
                is Outcome.Failure -> sendEffect(PeopleEffect.ShowFailure(full = outcome.error == StorageError.Full))
            }
        }
    }

    private fun open(story: StoryId) {
        if (following?.first == story) return
        following?.second?.cancel()
        val job = book.people(story)
            .onEach { sheet -> reduce { PeopleUiState(sheet = sheet, missing = sheet == null) } }
            .launchIn(viewModelScope)
        following = story to job
    }
}
