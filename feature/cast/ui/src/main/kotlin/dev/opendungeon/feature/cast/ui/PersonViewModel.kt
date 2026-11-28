package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CastBook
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
 * A translator: intents go to the book as questions and changes, its sheets come back as UI state, a change
 * that could not be kept as an effect. Which point the sheet shows, and whether as author, is the screen's own
 * choice and only asks the book again; every rule about what that shows lives in the book.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PersonViewModel(private val book: CastBook) :
    MviViewModel<PersonUiState, PersonIntent, PersonEffect>(PersonUiState()) {

    /** What the sheet asks the book for. */
    private data class Query(val story: StoryId, val person: CharacterId, val at: Int?, val authorView: Boolean)

    private val query = MutableStateFlow<Query?>(null)

    init {
        query.filterNotNull()
            .flatMapLatest { book.person(it.story, it.person, it.at, it.authorView) }
            .onEach { sheet -> reduce { copy(sheet = sheet, missing = sheet == null) } }
            .launchIn(viewModelScope)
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
                is PersonIntent.Retract -> book.retract(story, intent.fact)
                is PersonIntent.NeverKnew -> book.neverKnew(story, intent.perception)
                is PersonIntent.KnewAllAlong -> book.knewAllAlong(story, person, intent.fact)
                is PersonIntent.LearnsNow -> book.learnsNow(story, person, intent.fact)
                is PersonIntent.Confirm -> book.confirm(story, intent.perception)
                is PersonIntent.Dismiss -> book.dismiss(story, intent.op)
                else -> return@launch
            }
            if (outcome is Outcome.Failure) {
                sendEffect(
                    PersonEffect.ShowFailure(
                        full =
                            outcome.error == StorageError.Full,
                    ),
                )
            }
        }
    }
}
