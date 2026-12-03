package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Taking lore cards out of a story from where they are shown. Every removal can be undone for a few seconds, so none
 * asks first. A removal naming something already gone does nothing; an undo puts the card back in its old place.
 */
public interface Removals {

    /** What was removed last, while it is offered back: until undone, the next removal, or a few seconds pass. */
    public val offered: StateFlow<Removed?>

    /** Removals and undos that could not be kept. The story shows itself as stored meanwhile. */
    public val failures: Flow<RemovalFailure>

    /** Takes the card [lore] off the story. */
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
