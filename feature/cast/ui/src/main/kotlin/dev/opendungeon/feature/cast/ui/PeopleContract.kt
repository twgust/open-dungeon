package dev.opendungeon.feature.cast.ui

import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PeopleSheet
import dev.opendungeon.feature.cast.domain.Verb

/** What the people list renders: `null` while it opens; [missing] once the story is known to be gone. */
data class PeopleUiState(val sheet: PeopleSheet? = null, val missing: Boolean = false)

sealed interface PeopleIntent {
    /** The screen is showing [story]'s people. */
    data class Open(val story: StoryId) : PeopleIntent

    data class OpenPerson(val person: CharacterId) : PeopleIntent

    /** Bring someone new into the story, called [name] or known as [role]; their sheet opens once they are in. */
    data class AddPerson(val name: String, val role: String) : PeopleIntent

    /** Write a lore card: over the card [lore], or as a new one when [lore] is `null`. */
    data class PutLore(val lore: LoreId?, val kind: LoreKind, val name: String, val description: String) :
        PeopleIntent

    data class RemoveLore(val lore: LoreId) : PeopleIntent

    /** Record [text] as true of the card [lore], meant as [verb]. */
    data class NoteLore(val lore: LoreId, val text: String, val verb: Verb) : PeopleIntent

    /** Take [fact] out of the record: it was never so. */
    data class Retract(val fact: FactId) : PeopleIntent

    data object Back : PeopleIntent
}

sealed interface PeopleEffect {
    data class OpenPerson(val person: CharacterId) : PeopleEffect

    data object Leave : PeopleEffect

    /** A change could not be written, for [error]. */
    data class ShowFailure(val error: StorageError) : PeopleEffect
}
