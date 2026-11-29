package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.ledger.StoryLedgers
import dev.opendungeon.domain.story.IdGenerator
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
 * Removes by writing, never by erasing: a ledger removal appends the player's correction and its undo appends a
 * withdrawal of it, so the log stays append-only and every device folds the same story from it. A card is taken off
 * the story and, on undo, put back before the card that followed it.
 *
 * A removal is offered back only once it is kept, so Undo never names something storage did not take. The undo
 * window only decides how long it is offered: what was removed is already stored as removed.
 */
internal class DefaultRemovals(
    private val scope: CoroutineScope,
    private val ledgers: StoryLedgers,
    private val logs: LedgerRepository,
    private val stories: StoryRepository,
    private val ids: IdGenerator,
    private val undoWindow: Duration = UNDO_WINDOW,
) : Removals {

    /** A removal kept, with what it takes to undo it. */
    private sealed interface Taken {
        val story: StoryId
        val shown: Removed

        /** Undone by withdrawing [op], the correction that made it. */
        data class Correction(override val story: StoryId, val op: OpId, override val shown: Removed) : Taken

        /** Undone by putting [card] back before [before], the card that followed it, if any. */
        data class Card(override val story: StoryId, val card: LoreCard, val before: LoreId?) : Taken {
            override val shown: Removed = Removed.Card(card.name)
        }
    }

    private val taken = MutableStateFlow<Taken?>(null)

    /** Ends the offer of [taken]. */
    private var offer: Job? = null

    override val offered: StateFlow<Removed?> =
        taken.map { it?.shown }.stateIn(scope, SharingStarted.Eagerly, null)

    private val failureChannel = Channel<RemovalFailure>(Channel.BUFFERED)
    override val failures: Flow<RemovalFailure> = failureChannel.receiveAsFlow()

    override fun neverSo(story: StoryId, fact: FactId) {
        scope.launch {
            if (current(story)?.ledger?.entry(fact) == null) return@launch
            correct(story, LedgerOp.Retract(OpId(ids.next()), Source.Player, fact), Removed.Fact)
        }
    }

    override fun neverKnew(story: StoryId, fact: FactId, perception: PerceptionId) {
        scope.launch {
            val read = current(story) ?: return@launch
            val learned = read.ledger.perceptions(fact).firstOrNull { it.id == perception } ?: return@launch
            val who = read.story.setup.people.firstOrNull { it.id == learned.who }
            val shown = Removed.Knowing(who?.name ?: who?.role)
            correct(story, LedgerOp.Unperceive(OpId(ids.next()), Source.Player, perception), shown)
        }
    }

    override fun takeOff(story: StoryId, lore: LoreId) {
        scope.launch {
            val cards = current(story)?.story?.setup?.lore ?: return@launch
            val at = cards.indexOfFirst { it.id == lore }.takeIf { it >= 0 } ?: return@launch
            when (val outcome = stories.removeLore(story, lore)) {
                is Outcome.Success -> offer(Taken.Card(story, cards[at], cards.getOrNull(at + 1)?.id))
                is Outcome.Failure -> failureChannel.send(RemovalFailure.Remove(outcome.error))
            }
        }
    }

    override fun undo() {
        val undone = taken.value ?: return
        offer?.cancel()
        taken.value = null
        scope.launch {
            val outcome: Outcome<Unit, StorageError> = when (undone) {
                is Taken.Correction ->
                    logs.append(undone.story, listOf(LedgerOp.Withdraw(OpId(ids.next()), Source.Player, undone.op)))
                is Taken.Card -> stories.putLore(undone.story, undone.card, undone.before)
            }
            if (outcome is Outcome.Failure) failureChannel.send(RemovalFailure.Undo(outcome.error))
        }
    }

    private suspend fun correct(story: StoryId, op: LedgerOp, shown: Removed) {
        when (val outcome = logs.append(story, listOf(op))) {
            is Outcome.Success -> offer(Taken.Correction(story, op.id, shown))
            is Outcome.Failure -> failureChannel.send(RemovalFailure.Remove(outcome.error))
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

    private suspend fun current(story: StoryId): StoryLedger? = ledgers(story).first()

    private companion object {
        /** As long as a deleted story is offered back, so every Undo in the app lingers alike. */
        val UNDO_WINDOW = 6.seconds
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultRemovalsFactory(
    private val ledgers: StoryLedgers,
    private val logs: LedgerRepository,
    private val stories: StoryRepository,
    private val ids: IdGenerator,
) : Removals.Factory {
    override fun create(scope: CoroutineScope): Removals = DefaultRemovals(scope, ledgers, logs, stories, ids)
}
