package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.StorySetup

/**
 * This setup with each person's properties as [ledger] holds them at [at]: the age, looks or whereabouts the story
 * has given them since it began, under their own labels. Everything else on their cards is as the player wrote it.
 */
public fun StorySetup.asOf(ledger: Ledger, at: Point = ledger.now): StorySetup {
    fun Character.now(): Character = copy(
        properties = ledger.properties(id, at)
            .mapNotNull { entry -> entry.fact.property?.let { Property(it, entry.fact.text) } }
            // Two facts under one label are two people's shared property and one's own; the first set wins.
            .distinctBy(Property::key),
    )
    return copy(protagonist = protagonist?.now(), cast = cast.map { it.now() })
}
