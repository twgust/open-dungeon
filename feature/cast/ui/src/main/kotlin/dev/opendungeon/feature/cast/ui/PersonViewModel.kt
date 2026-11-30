package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CastBook
import dev.opendungeon.feature.cast.domain.RemovalFailure
import dev.opendungeon.feature.cast.domain.Removals
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A translator: intents go to the book as questions and changes, and to the removals as removals and undos; the
 * sheets and what is offered back come back as UI state, a change that could not be kept as an effect. Which point
 * the sheet shows, and whether as author, is the screen's own choice and only asks the book again; every rule about
 * what that shows, and what can be removed, lives in the domain.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PersonViewModel(private val book: CastBook, removalsFactory: Removals.Factory) :
    MviViewModel<PersonUiState, PersonIntent, PersonEffect>(PersonUiState()) {

    private val removals = removalsFactory.create(viewModelScope)

    /** What the sheet asks the book for. */
    private data class Query(val story: StoryId, val person: CharacterId, val at: Int?, val authorView: Boolean)

    private val query = MutableStateFlow<Query?>(null)

    init {
        query.filterNotNull()
            .flatMapLatest { book.person(it.story, it.person, it.at, it.authorView) }
            .onEach { sheet -> reduce { copy(sheet = sheet, missing = sheet == null) } }
            .launchIn(viewModelScope)
        removals.offered.onEach { removed -> reduce { copy(removed = removed) } }.launchIn(viewModelScope)
        removals.failures.onEach { failure ->
            sendEffect(
                when (failure) {
                    is RemovalFailure.Remove -> PersonEffect.ShowFailure(failure.error)
                    is RemovalFailure.Undo -> PersonEffect.ShowUndoFailure(failure.error)
                },
            )
        }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: PersonIntent) {
        val asked = query.value
        when (intent) {
            is PersonIntent.Open -> if (asked?.story to asked?.person != intent.story to intent.person) {
                query.value = Query(intent.story, intent.person, at = null, authorView = false)
            }
            is PersonIntent.SelectTab -> reduce { copy(tab = intent.tab) }
            is PersonIntent.Scrub -> ask { copy(at = intent.at) }
            PersonIntent.ToggleAuthorView -> ask { copy(authorView = !authorView) }
            PersonIntent.Back -> sendEffect(PersonEffect.Leave)
            is PersonIntent.NeverSo -> asked?.let { removals.neverSo(it.story, intent.fact) }
            is PersonIntent.NeverKnew -> asked?.let { removals.neverKnew(it.story, intent.fact, intent.perception) }
            PersonIntent.Undo -> removals.undo()
            else -> asked?.let { change(it, intent) }
        }
    }

    private fun ask(change: Query.() -> Query) {
        query.update { it?.change() }
        query.value?.let { asked -> reduce { copy(at = asked.at, authorView = asked.authorView) } }
    }

    private fun change(asked: Query, intent: PersonIntent) {
        val (story, person) = asked.story to asked.person
        viewModelScope.launch {
            val outcome = when (intent) {
                is PersonIntent.SaveCard -> book.editCard(story, person, intent.text)
                is PersonIntent.SetProperty -> book.setProperty(story, person, intent.label, intent.value, intent.verb)
                is PersonIntent.KnewAllAlong -> book.knewAllAlong(story, person, intent.fact)
                is PersonIntent.LearnsNow -> book.learnsNow(story, person, intent.fact)
                is PersonIntent.Confirm -> book.confirm(story, intent.perception)
                is PersonIntent.Dismiss -> book.dismiss(story, intent.op)
                is PersonIntent.AddKnowledge -> book.addKnowledge(story, person, intent.knowledge)
                is PersonIntent.Pin -> book.pin(story, person, intent.fact, intent.pinned)
                else -> return@launch
            }
            if (outcome is Outcome.Failure) sendEffect(PersonEffect.ShowFailure(outcome.error))
        }
    }
}
