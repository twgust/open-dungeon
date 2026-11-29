package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Taking things out of a story from where they are shown: a fact, what someone knows, a lore card. Every removal
 * can be undone for a few seconds, so none asks first. Callers say what the player removed; the removals decide
 * whether it is there to remove and what undoing it means. A removal naming something already gone does nothing.
 *
 * Nothing a removal takes is lost from the record. A fact or a knowing is struck by a correction in the ledger
 * log, which an undo withdraws; a card goes from the story, and an undo puts it back in its old place.
 */
public interface Removals {

    /** What was removed last, while it is offered back: until undone, the next removal, or a few seconds pass. */
    public val offered: StateFlow<Removed?>

    /** Removals and undos that could not be kept. The story shows itself as stored meanwhile. */
    public val failures: Flow<RemovalFailure>

    /** [fact] was never so, for anyone: it leaves the story's record, and whatever it replaced holds again. */
    public fun neverSo(story: StoryId, fact: FactId)

    /** The one who learned [fact] by [perception] never did: they forget it, and a later telling still stands. */
    public fun neverKnew(story: StoryId, fact: FactId, perception: PerceptionId)

    /** Takes the card [lore] off the story. What the ledger holds of it stays the story's record. */
    public fun takeOff(story: StoryId, lore: LoreId)

    /** Brings back what [offered] names, as it was. */
    public fun undo()

    /** Makes removals whose offers live as long as [scope], typically a screen's. */
    public fun interface Factory {
        public fun create(scope: CoroutineScope): Removals
    }
}

/** What a removal took, as the player is told it. */
public sealed interface Removed {
    /** A fact is no longer part of the story. */
    public data object Fact : Removed

    /** Someone no longer knows something; [who] is their name, when they have one. */
    public data class Knowing(val who: String?) : Removed

    /** The lore card called [name] is off the story. */
    public data class Card(val name: String) : Removed
}

/** A removal, or its undo, that could not be kept. */
public sealed interface RemovalFailure {
    public val error: StorageError

    /** Nothing was removed. */
    public data class Remove(override val error: StorageError) : RemovalFailure

    /** It stays removed. */
    public data class Undo(override val error: StorageError) : RemovalFailure
}
