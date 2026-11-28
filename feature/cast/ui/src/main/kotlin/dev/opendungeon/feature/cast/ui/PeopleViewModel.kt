package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.mvi.MviViewModel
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

/** A translator: the book's people sheet becomes UI state, and taps become navigation. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PeopleViewModel(private val book: CastBook) :
    MviViewModel<PeopleUiState, PeopleIntent, PeopleEffect>(PeopleUiState()) {

    private var following: Pair<StoryId, Job>? = null

    override fun onIntent(intent: PeopleIntent) = when (intent) {
        is PeopleIntent.Open -> open(intent.story)
        is PeopleIntent.OpenPerson -> sendEffect(PeopleEffect.OpenPerson(intent.person))
        PeopleIntent.Back -> sendEffect(PeopleEffect.Leave)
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
