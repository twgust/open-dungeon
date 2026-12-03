package dev.opendungeon.domain.story

/**
 * A blank card to start from: the lines worth filling for one kind of subject, each label waiting for its words.
 * Shaped after what holds up in long play: a few short, specific lines of what sets the subject apart.
 */
public data class CardTemplate(val kind: Kind, val text: String) {

    /** What a template makes: the player's character, someone else, or a lore card of a kind. */
    public enum class Kind(public val lore: LoreKind?) {
        You(null),
        Person(null),
        Place(LoreKind.Place),
        Faction(LoreKind.Group),
        Thing(LoreKind.Thing),
        Species(LoreKind.Lore),
        WorldRule(LoreKind.Lore),
    }

    public companion object {
        public val ALL: List<CardTemplate> = listOf(
            CardTemplate(
                Kind.You,
                labels(CardText.NAME, "Age", CardText.LOOKS, CardText.PERSONALITY, CardText.GOOD_AT, CardText.WANTS),
            ),
            CardTemplate(
                Kind.Person,
                labels(
                    CardText.NAME,
                    CardText.ROLE,
                    "Age",
                    CardText.LOOKS,
                    CardText.PERSONALITY,
                    CardText.SPEECH,
                    CardText.WANTS,
                    CardText.FLAW,
                    CardText.SECRET,
                    CardText.TRIGGERS,
                ),
            ),
            CardTemplate(
                Kind.Place,
                labels(
                    CardText.NAME,
                    "What it is",
                    "Looks and sounds",
                    "Who is found there",
                    "What happens there",
                    CardText.TRIGGERS,
                ),
            ),
            CardTemplate(
                Kind.Faction,
                labels(
                    CardText.NAME,
                    "What they are",
                    CardText.WANTS,
                    "Led by",
                    "How they work",
                    "Allies and rivals",
                    CardText.TRIGGERS,
                ),
            ),
            CardTemplate(
                Kind.Thing,
                labels(CardText.NAME, "What it is", CardText.LOOKS, "What it does", "Who has it", CardText.TRIGGERS),
            ),
            CardTemplate(
                Kind.Species,
                labels(
                    CardText.NAME,
                    "What they are",
                    "Body and size",
                    "How they behave",
                    "Where they live",
                    CardText.TRIGGERS,
                ),
            ),
            CardTemplate(
                Kind.WorldRule,
                labels(CardText.NAME, "How it works", "Who knows", "Limits and costs", CardText.TRIGGERS),
            ),
        )

        public fun of(kind: Kind): CardTemplate = ALL.first { it.kind == kind }

        private fun labels(vararg labels: String) = labels.joinToString("\n") { "$it: " }
    }
}
