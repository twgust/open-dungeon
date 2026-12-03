package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A card is taken off the story and, on undo, put back before the card that followed it.
 *
 * A removal is offered back only once it is kept, so Undo never names something storage did not take. The undo
 * window only decides how long it is offered: what was removed is already stored as removed.
 */
internal class DefaultRemovals(
    private val scope: CoroutineScope,
    private val stories: StoryRepository,
    private val undoWindow: Duration = UNDO_WINDOW,
) : Removals {

    /** A card taken off, undone by putting [card] back before [before], the card that followed it, if any. */
    private data class Taken(val story: StoryId, val card: LoreCard, val before: LoreId?) {
        val shown: Removed = Removed.Card(card.name)
    }

    private val taken = MutableStateFlow<Taken?>(null)

    /** Ends the offer of [taken]. */
    private var offer: Job? = null

    override val offered: StateFlow<Removed?> =
        taken.map { it?.shown }.stateIn(scope, SharingStarted.Eagerly, null)

    private val failureChannel = Channel<RemovalFailure>(Channel.BUFFERED)
    override val failures: Flow<RemovalFailure> = failureChannel.receiveAsFlow()

    override fun takeOff(story: StoryId, lore: LoreId) {
        scope.launch {
            val cards = stories.observe(story).first()?.setup?.lore ?: return@launch
            val at = cards.indexOfFirst { it.id == lore }.takeIf { it >= 0 } ?: return@launch
            when (val outcome = stories.removeLore(story, lore)) {
                is Outcome.Success -> offer(Taken(story, cards[at], cards.getOrNull(at + 1)?.id))
                is Outcome.Failure -> failureChannel.send(RemovalFailure.Remove(outcome.error))
            }
        }
    }

    override fun undo() {
        val undone = taken.value ?: return
        offer?.cancel()
        taken.value = null
        scope.launch {
            val outcome = stories.putLore(undone.story, undone.card, undone.before)
            if (outcome is Outcome.Failure) failureChannel.send(RemovalFailure.Undo(outcome.error))
        }
    }

    /** Offers [removal] back for the undo window; a later removal's offer replaces it. */
    private fun offer(removal: Taken) {
        offer?.cancel()
        taken.value = removal
        offer = scope.launch {
            delay(undoWindow)
            taken.update { if (it === removal) null else it }
        }
    }

    private companion object {
        /** As long as a deleted story is offered back, so every Undo in the app lingers alike. */
        val UNDO_WINDOW = 6.seconds
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultRemovalsFactory(private val stories: StoryRepository) : Removals.Factory {
    override fun create(scope: CoroutineScope): Removals = DefaultRemovals(scope, stories)
}
