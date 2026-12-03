package dev.opendungeon.domain.story

/**
 * A card for something in the story that is not a person: a place, a thing, a group or a piece of lore, as the
 * player writes it. The card is the author's, edited in place; what the story makes true of it since, such as who
 * holds the ring now or that the mill burned, is the ledger's, in facts that concern it.
 */
public data class LoreCard(
    val id: LoreId,
    val kind: LoreKind,
    val name: String,
    /** What it is and what matters about it, in the player's words; `null` when the name says enough. */
    val description: String? = null,
) {
    init {
        require(name.isNotBlank()) { "A card is called something" }
        require(description == null || description.isNotBlank()) { "A blank description is none" }
    }

    public companion object {
        /** Longest name: one line on the card. */
        public const val MAX_NAME_LENGTH: Int = 80

        /** Longest description: a paragraph the narrator reads every beat, not an encyclopedia entry. */
        public const val MAX_DESCRIPTION_LENGTH: Int = 1_000

        /** A card from what the player typed, trimmed and cut to length; `null` when the name is blank. */
        public fun of(id: LoreId, kind: LoreKind, name: String, description: String): LoreCard? {
            val called = name.trim().take(MAX_NAME_LENGTH).trim().takeIf(String::isNotEmpty) ?: return null
            val about = description.trim().take(MAX_DESCRIPTION_LENGTH).trim().takeIf(String::isNotEmpty)
            return LoreCard(id, kind, called, about)
        }
    }
}

/** What a lore card is of. */
public enum class LoreKind {
    /** A place: a town, a ship, a room. */
    Place,

    /** A thing: an heirloom, a weapon, a letter. */
    Thing,

    /** A group: a guild, a family, a crew. */
    Group,

    /** Something known of the world: a custom, a law, a legend, how its magic works. */
    Lore,
}
