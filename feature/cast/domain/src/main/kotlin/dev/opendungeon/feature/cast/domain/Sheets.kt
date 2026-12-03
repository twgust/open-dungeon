package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.StoryId

/*
 * What the people screens show: the story's cards as the player wrote them, nothing derived from play.
 */

/** Everyone in a story, the player's character first, and the places, things and lore it keeps cards for. */
public data class PeopleSheet(
    val story: StoryId,
    val title: String?,
    val people: List<PersonRow>,
    /** In the order the player added them. */
    val lore: List<LoreCard> = emptyList(),
)

/** One person on the people list. */
public data class PersonRow(
    val id: CharacterId,
    val you: Boolean,
    val name: String?,
    val role: String?,
    /** Their properties' values, in their order: "sixteen · a girl"; `null` when they have none. */
    val summary: String?,
)

/** One person's card, as the person screen shows and edits it. */
public data class PersonSheet(val story: StoryId, val id: CharacterId, val you: Boolean, val card: Character)
