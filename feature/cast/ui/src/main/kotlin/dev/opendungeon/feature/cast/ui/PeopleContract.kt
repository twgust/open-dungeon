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

    data object Back : PeopleIntent
}

sealed interface PeopleEffect {
    data class OpenPerson(val person: CharacterId) : PeopleEffect

    data object Leave : PeopleEffect
}
