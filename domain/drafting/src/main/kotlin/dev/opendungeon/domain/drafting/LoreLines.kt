package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreKind

/** The places, things, groups and lore the player keeps cards for, as story prompts list them. */
internal object LoreLines {

    /** [cards] as a prompt section, each with its kind and its description as written; `null` while there are none. */
    fun of(cards: List<LoreCard>): String? {
        if (cards.isEmpty()) return null
        return buildString {
            append("Places, things and lore in the story:")
            cards.forEach { card ->
                append("\n- ").append(card.name).append(" (").append(card.kind.word).append(')')
                card.description?.let { append(": ").append(it.replace("\n", "\n  ")) }
            }
        }
    }

    private val LoreKind.word: String
        get() = when (this) {
            LoreKind.Place -> "a place"
            LoreKind.Thing -> "a thing"
            LoreKind.Group -> "a group"
            LoreKind.Lore -> "lore"
        }
}
