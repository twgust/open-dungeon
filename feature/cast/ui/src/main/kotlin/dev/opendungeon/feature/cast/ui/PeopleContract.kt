package dev.opendungeon.feature.cast.ui

import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PeopleSheet

/** What the people list renders: `null` while it opens; [missing] once the story is known to be gone. */
data class PeopleUiState(val sheet: PeopleSheet? = null, val missing: Boolean = false)

sealed interface PeopleIntent {
    /** The screen is showing [story]'s people. */
    data class Open(val story: StoryId) : PeopleIntent

    data class OpenPerson(val person: CharacterId) : PeopleIntent

    /** Bring someone new into the story, called [name] or known as [role]; their sheet opens once they are in. */
    data class AddPerson(val name: String, val role: String) : PeopleIntent

    data object Back : PeopleIntent
}

sealed interface PeopleEffect {
    data class OpenPerson(val person: CharacterId) : PeopleEffect

    data object Leave : PeopleEffect

    /** Someone could not be added; [full] when the phone has no room. */
    data class ShowFailure(val full: Boolean) : PeopleEffect
}
