package dev.opendungeon.feature.cast.ui

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PersonSheet

/** What the person screen renders: the book's [sheet]; [missing] once the person is known to be gone. */
data class PersonUiState(val sheet: PersonSheet? = null, val missing: Boolean = false)

sealed interface PersonIntent {
    data class Open(val story: StoryId, val person: CharacterId) : PersonIntent

    /** Write the card over with [text], in the card's own words. */
    data class SaveCard(val text: String) : PersonIntent

    data object Back : PersonIntent
}

sealed interface PersonEffect {
    data object Leave : PersonEffect

    /** A change could not be kept, for [error]; the sheet still shows the story as stored. */
    data class ShowFailure(val error: StorageError) : PersonEffect
}
