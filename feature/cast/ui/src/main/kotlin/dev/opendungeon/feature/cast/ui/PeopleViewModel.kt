package dev.opendungeon.feature.cast.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CastBook
import dev.opendungeon.feature.cast.domain.LoreBook
import dev.opendungeon.feature.cast.domain.RemovalFailure
import dev.opendungeon.feature.cast.domain.Removals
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
 * A translator: the book's people sheet and what the removals offer back become UI state, taps become navigation,
 * adding someone or writing a lore card goes to the book, and taking something out goes to the removals.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class PeopleViewModel(private val book: CastBook, private val cards: LoreBook, removalsFactory: Removals.Factory) :
    MviViewModel<PeopleUiState, PeopleIntent, PeopleEffect>(PeopleUiState()) {

    private var following: Pair<StoryId, Job>? = null

    private val removals = removalsFactory.create(viewModelScope)

    init {
        removals.offered.onEach { removed -> reduce { copy(removed = removed) } }.launchIn(viewModelScope)
        removals.failures.onEach { failure ->
            sendEffect(
                when (failure) {
                    is RemovalFailure.Remove -> PeopleEffect.ShowFailure(failure.error)
                    is RemovalFailure.Undo -> PeopleEffect.ShowUndoFailure(failure.error)
                },
            )
        }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: PeopleIntent) = when (intent) {
        is PeopleIntent.Open -> open(intent.story)
        is PeopleIntent.OpenPerson -> sendEffect(PeopleEffect.OpenPerson(intent.person))
        is PeopleIntent.AddPerson -> add(intent.name, intent.role)
        is PeopleIntent.PutLore -> change {
            cards.putLore(it, intent.lore, intent.kind, intent.name, intent.description)
        }
        is PeopleIntent.TakeOff -> remove { removals.takeOff(it, intent.lore) }
        is PeopleIntent.NoteLore -> change { cards.noteLore(it, intent.lore, intent.text, intent.verb) }
        is PeopleIntent.NeverSo -> remove { removals.neverSo(it, intent.fact) }
        PeopleIntent.Undo -> removals.undo()
        PeopleIntent.Back -> sendEffect(PeopleEffect.Leave)
    }

    /** Runs [removal] on the story shown; what it took is offered back through the state. */
    private fun remove(removal: (StoryId) -> Unit) {
        following?.first?.let(removal)
    }

    /** Runs [write] on the story shown; the sheet follows by itself, so only a failure is told. */
    private fun change(write: suspend (StoryId) -> Outcome<*, StorageError>) {
        val story = following?.first ?: return
        viewModelScope.launch {
            val outcome = write(story)
            if (outcome is Outcome.Failure) {
                sendEffect(PeopleEffect.ShowFailure(outcome.error))
            }
        }
    }

    private fun add(name: String, role: String) {
        val story = following?.first ?: return
        viewModelScope.launch {
            when (val outcome = book.addPerson(story, name, role)) {
                is Outcome.Success -> outcome.value?.let { sendEffect(PeopleEffect.OpenPerson(it)) }
                is Outcome.Failure -> sendEffect(PeopleEffect.ShowFailure(outcome.error))
            }
        }
    }

    private fun open(story: StoryId) {
        if (following?.first == story) return
        following?.second?.cancel()
        val job = book.people(story)
            .onEach { sheet -> reduce { copy(sheet = sheet, missing = sheet == null) } }
            .launchIn(viewModelScope)
        following = story to job
    }
}
