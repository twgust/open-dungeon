package dev.opendungeon.feature.cast.ui

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CardText
import dev.opendungeon.feature.cast.domain.NewKnowledge
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.Removed
import dev.opendungeon.feature.cast.domain.Verb

/** The person screen's three faces. */
enum class PersonTab { Who, Now, Knows }

/**
 * What the person screen renders: the book's [sheet] at the point [at] (`null` for now), with the author's
 * view on or off, on the [tab] the player picked. [missing] once the person is known to be gone. [removed] is what
 * was just removed, while it is offered back.
 */
data class PersonUiState(
    val sheet: PersonSheet? = null,
    val missing: Boolean = false,
    val tab: PersonTab = PersonTab.Who,
    val at: Int? = null,
    val authorView: Boolean = false,
    val removed: Removed? = null,
)

sealed interface PersonIntent {
    data class Open(val story: StoryId, val person: CharacterId) : PersonIntent

    data class SelectTab(val tab: PersonTab) : PersonIntent

    /** The story-time scrubber moved to the point of order [at]; the last point is now. */
    data class Scrub(val at: Int) : PersonIntent

    data object ToggleAuthorView : PersonIntent

    data class SaveCard(val text: CardText) : PersonIntent

    data class SetProperty(val label: String, val value: String, val verb: Verb) : PersonIntent

    /** [fact] was never so, for anyone. */
    data class NeverSo(val fact: FactId) : PersonIntent

    /** This person never learned [fact] the way [perception] says. */
    data class NeverKnew(val fact: FactId, val perception: PerceptionId) : PersonIntent

    /** Bring back what was just removed. */
    data object Undo : PersonIntent

    data class KnewAllAlong(val fact: FactId) : PersonIntent

    data class LearnsNow(val fact: FactId) : PersonIntent

    data class Confirm(val perception: PerceptionId) : PersonIntent

    /** Add [knowledge] to what this person knows. */
    data class AddKnowledge(val knowledge: NewKnowledge) : PersonIntent

    /** Keep [fact] always in this person's mind, or no longer. */
    data class Pin(val fact: FactId, val pinned: Boolean) : PersonIntent

    /** Let go of an edit that lost its place. */
    data class Dismiss(val op: OpId) : PersonIntent

    data object Back : PersonIntent
}

sealed interface PersonEffect {
    data object Leave : PersonEffect

    /** A change could not be kept, for [error]; the sheet still shows the story as stored. */
    data class ShowFailure(val error: StorageError) : PersonEffect

    /** What was removed could not be brought back, for [error]; it stays removed. */
    data class ShowUndoFailure(val error: StorageError) : PersonEffect
}
