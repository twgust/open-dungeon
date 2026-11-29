package dev.opendungeon.feature.cast.ui

import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CardText
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.Verb

/** The person screen's three faces. */
enum class PersonTab { Who, Now, Knows }

/**
 * What the person screen renders: the book's [sheet] at the point [at] (`null` for now), with the author's
 * view on or off, on the [tab] the player picked. [missing] once the person is known to be gone.
 */
data class PersonUiState(
    val sheet: PersonSheet? = null,
    val missing: Boolean = false,
    val tab: PersonTab = PersonTab.Who,
    val at: Int? = null,
    val authorView: Boolean = false,
)

sealed interface PersonIntent {
    data class Open(val story: StoryId, val person: CharacterId) : PersonIntent

    data class SelectTab(val tab: PersonTab) : PersonIntent

    /** The story-time scrubber moved to the point of order [at]; the last point is now. */
    data class Scrub(val at: Int) : PersonIntent

    data object ToggleAuthorView : PersonIntent

    data class SaveCard(val text: CardText) : PersonIntent

    data class SetProperty(val label: String, val value: String, val verb: Verb) : PersonIntent

    data class Retract(val fact: FactId) : PersonIntent

    data class NeverKnew(val perception: PerceptionId) : PersonIntent

    data class KnewAllAlong(val fact: FactId) : PersonIntent

    data class LearnsNow(val fact: FactId) : PersonIntent

    data class Confirm(val perception: PerceptionId) : PersonIntent

    /** Let go of an edit that lost its place. */
    data class Dismiss(val op: OpId) : PersonIntent

    data object Back : PersonIntent
}

sealed interface PersonEffect {
    data object Leave : PersonEffect

    /** A change could not be kept, for [error]; the sheet still shows the story as stored. */
    data class ShowFailure(val error: StorageError) : PersonEffect
}
