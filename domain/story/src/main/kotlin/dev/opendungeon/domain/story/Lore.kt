package dev.opendungeon.domain.story

/**
 * A card for something in the story that is not a person: a place, a thing, a group or a piece of lore, as the
 * player writes it. The card is the author's, edited in place.
 */
public data class LoreCard(
    val id: LoreId,
    val kind: LoreKind,
    val name: String,
    /** What it is and what matters about it, in the player's words; `null` when the name says enough. */
    val description: String? = null,
    /**
     * The words that bring this card into a beat when the latest beats mention one, comma-separated as the player
     * wrote them; `null` until they wrote any, which leaves it to the card's name.
     */
    val triggers: String? = null,
) {
    init {
        require(name.isNotBlank()) { "A card is called something" }
        require(description == null || description.isNotBlank()) { "A blank description is none" }
        require(triggers == null || triggers.isNotBlank()) { "Blank triggers are none" }
    }

    public companion object {
        /** Longest name: one line on the card. */
        public const val MAX_NAME_LENGTH: Int = 80

        /** Longest description: a paragraph the narrator reads every beat, not an encyclopedia entry. */
        public const val MAX_DESCRIPTION_LENGTH: Int = 1_000

        /** Longest triggers: a handful of names and words. */
        public const val MAX_TRIGGERS_LENGTH: Int = 200

        /** A card from what the player typed, trimmed and cut to length; `null` when the name is blank. */
        public fun of(id: LoreId, kind: LoreKind, name: String, description: String, triggers: String = ""): LoreCard? {
            val called = name.trim().take(MAX_NAME_LENGTH).trim().takeIf(String::isNotEmpty) ?: return null
            val about = description.trim().take(MAX_DESCRIPTION_LENGTH).trim().takeIf(String::isNotEmpty)
            return LoreCard(id, kind, called, about, triggers(triggers))
        }

        /**
         * [text] as a card keeps its triggers: cut to length, `null` when blank. Spaces inside are kept, since a
         * trigger is matched as written, spaces and all.
         */
        public fun triggers(text: String): String? = text.take(MAX_TRIGGERS_LENGTH).takeIf(String::isNotBlank)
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
