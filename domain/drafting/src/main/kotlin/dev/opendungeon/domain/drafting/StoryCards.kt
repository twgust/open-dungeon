package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.StorySetup

/**
 * The cards a beat may be given, as AI Dungeon gives story cards: a card comes in when one of its triggers was said
 * in the latest actions, the most recently and most often mentioned first, whole, as many as fit their share.
 */
internal object StoryCards {

    /** One card: what the narrator reads of it, and the words that bring it in. */
    class Card(val entry: String, val keys: List<String>)

    /**
     * The "World Lore" section for a beat whose story so far is [actions], oldest first, within [budget] tokens;
     * `null` when no card was mentioned or none fits.
     */
    fun section(setup: StorySetup, actions: List<String>, budget: Int): String? {
        val window = actions.takeLast(scanned(budget)).map(String::lowercase)
        val fired = cards(setup).mapIndexedNotNull { order, card ->
            val hits = window.map { action -> card.keys.sumOf { action.occurrences(it) } }
            val latest = hits.indexOfLast { it > 0 }
            if (latest < 0) null else Fired(card, latest, hits.sum(), order)
        }.sortedWith(RANKED)
        var left = budget
        val entries = fired.mapNotNull { (card) ->
            val cost = ContextRules.tokens(card.entry)
            if (cost > left) return@mapNotNull null
            left -= cost
            card.entry
        }
        return entries.takeIf { it.isNotEmpty() }?.joinToString("\n\n", prefix = "$LABEL\n")
    }

    /** Everyone but the player's character, who is always sent, then every lore card, each in the order added. */
    fun cards(setup: StorySetup): List<Card> =
        setup.cast.map { Card(CardText.entry(it), it.keys()) } + setup.lore.map { Card(CardText.entry(it), it.keys()) }

    /** How many of the latest actions are read for triggers: more as the cards have more room. */
    private fun scanned(budget: Int): Int = if (budget > ContextRules.SCAN_WIDENS_ABOVE) {
        budget / ContextRules.SCAN_TOKENS_PER_ACTION
    } else {
        ContextRules.SCAN_ACTIONS
    }

    /** A card a trigger was said for: in which action of the window last, how often in all, and its place. */
    private data class Fired(val card: Card, val latest: Int, val count: Int, val order: Int)

    private val RANKED = compareByDescending<Fired> { it.latest }.thenByDescending { it.count }.thenBy { it.order }

    private const val LABEL = "World Lore:"
}

/**
 * Triggers as AI Dungeon reads them: split at commas, lowercased, spaces kept, since a space is part of a trigger.
 * A card with none written is brought in by its name: a person by their first name, or their role while they have
 * no name; anything else by its name without a leading article.
 */
internal fun Character.keys(): List<String> =
    triggers?.let(::split) ?: listOfNotNull(name?.trim()?.substringBefore(' ') ?: role).map(String::lowercase)

internal fun LoreCard.keys(): List<String> =
    triggers?.let(::split) ?: listOf(ARTICLE.replace(name.trim(), "").lowercase())

private fun split(triggers: String): List<String> =
    triggers.split(',').filter(String::isNotEmpty).map(String::lowercase)

private val ARTICLE = Regex("""^(the|a|an)\s+""", RegexOption.IGNORE_CASE)

/** How often [key] stands in this text, plainly, as a substring. */
internal fun String.occurrences(key: String): Int {
    if (key.isEmpty()) return 0
    var count = 0
    var at = indexOf(key)
    while (at >= 0) {
        count++
        at = indexOf(key, at + key.length)
    }
    return count
}
