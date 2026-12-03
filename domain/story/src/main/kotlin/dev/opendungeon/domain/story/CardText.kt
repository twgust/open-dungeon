package dev.opendungeon.domain.story

/**
 * A card as the player writes it: one text, a line for each thing about it, each line under a label such as
 * "Name: Rin Kurosawa". Empty lines and labels left empty say nothing, so a blank template is no card at all.
 *
 * The shape follows what works for story cards: the name first, then a few short lines of what sets the subject apart,
 * as the narrator already knows what is common and gives the start and the end of a card the most weight.
 */
public object CardText {
    public const val NAME: String = "Name"
    public const val ROLE: String = "Role"
    public const val LOOKS: String = "Looks"
    public const val PERSONALITY: String = "Personality"
    public const val SPEECH: String = "Speech"
    public const val SAYS: String = "Says"
    public const val TICS: String = "Verbal tics"
    public const val NEVER_SAYS: String = "Never says"
    public const val WANTS: String = "Wants"
    public const val FLAW: String = "Flaw"
    public const val GOOD_AT: String = "Good at"
    public const val HABIT: String = "Habit"
    public const val SECRET: String = "Secret"

    /** The words that bring a card into a beat: see [Character.triggers]. Never part of what the narrator reads. */
    public const val TRIGGERS: String = "Triggers"

    /** What an unlabelled line of a person's card is kept as. */
    public const val ABOUT: String = "About"

    /** Longest card text: a short card is read in full every beat; a long one is skimmed. */
    public const val MAX_LENGTH: Int = 2_000

    /**
     * The person [text] describes, as card [id]; `null` when it names nobody and says nothing. Labels it does not
     * know are kept as properties under their own label.
     */
    public fun person(id: CharacterId, text: String): Character? {
        val lines = lines(text)
        if (lines.isEmpty()) return null
        var card = Character(id)
        lines.forEach { (label, value) ->
            card = when (label?.let(Property::keyOf)) {
                key(NAME) -> card.copy(name = value)
                key(ROLE) -> card.copy(role = value)
                key(LOOKS) -> card.copy(features = card.features + Feature(value))
                key(PERSONALITY) -> card.copy(personality = card.personality + value.split(',').mapNotNull(::word))
                key(SPEECH) -> card.copy(voice = card.voice.copy(style = value))
                key(SAYS) -> card.copy(voice = card.voice.copy(examples = card.voice.examples + value.split(" / ")))
                key(TICS) -> card.copy(
                    voice = card.voice.copy(
                        tics =
                            card.voice.tics + value.split(',').mapNotNull(::word),
                    ),
                )
                key(NEVER_SAYS) -> card.copy(
                    voice = card.voice.copy(neverSays = card.voice.neverSays + value.split(',').mapNotNull(::word)),
                )
                key(WANTS) -> card.copy(wants = value)
                key(FLAW) -> card.copy(flaw = value)
                key(GOOD_AT) -> card.copy(goodAt = value)
                key(HABIT) -> card.copy(habits = card.habits + Habit(value))
                key(SECRET) -> card.copy(secret = Secret.Known(value))
                key(TRIGGERS) -> card.copy(triggers = LoreCard.triggers(value))
                else -> card.withMore(label ?: ABOUT, value)
            }
        }
        return card
    }

    /** [card] as the player reads and edits it: a labelled line for everything it says, its name first. */
    public fun of(card: Character): String = listOfNotNull(entry(card), card.triggers?.let { "$TRIGGERS: $it" })
        .filter(String::isNotEmpty)
        .joinToString("\n")

    /** What the narrator reads of [card]: everything it says but its triggers. */
    public fun entry(card: Character): String = buildList {
        card.name?.let { add(NAME to it) }
        card.role?.let { add(ROLE to it) }
        card.properties.forEach { add(it.label to it.value) }
        card.features.forEach { add(LOOKS to it.text) }
        card.personality.takeIf { it.isNotEmpty() }?.let { add(PERSONALITY to it.joinToString(", ")) }
        addAll(voiceLines(card.voice))
        card.wants?.let { add(WANTS to it) }
        card.flaw?.let { add(FLAW to it) }
        card.goodAt?.let { add(GOOD_AT to it) }
        card.habits.forEach { add(HABIT to it.toString()) }
        when (val secret = card.secret) {
            Secret.None -> Unit
            is Secret.Known -> add(SECRET to secret.text)
            is Secret.Sealed -> add(SECRET to secret.text)
        }
    }.joinToString("\n") { (label, value) -> "$label: $value" }

    /** How someone talks, as labelled lines. */
    private fun voiceLines(voice: Voice): List<Pair<String, String>> = listOfNotNull(
        voice.style?.let { SPEECH to it },
        voice.examples.takeIf { it.isNotEmpty() }?.let { SAYS to it.joinToString(" / ") },
        voice.tics.takeIf { it.isNotEmpty() }?.let { TICS to it.joinToString(", ") },
        voice.neverSays.takeIf { it.isNotEmpty() }?.let { NEVER_SAYS to it.joinToString(", ") },
    )

    /**
     * The card [text] describes, as card [id] of [kind]; `null` when it has no name. Everything after the name is its
     * description, as written, without the lines that say nothing, but for its triggers line.
     */
    public fun lore(id: LoreId, kind: LoreKind, text: String): LoreCard? {
        val lines = lines(text)
        val name = lines.firstOrNull { it.first?.let(Property::keyOf) == key(NAME) }?.second ?: return null
        val rest = lines.filterNot { it.first?.let(Property::keyOf) == key(NAME) && it.second == name }
        return lore(id, kind, name, rest.joinToString("\n") { (label, value) -> label?.let { "$it: $value" } ?: value })
    }

    /**
     * The card called [name], as card [id] of [kind], with [about] as written: its description, and its triggers on a
     * line of their own; `null` when the name is blank.
     */
    public fun lore(id: LoreId, kind: LoreKind, name: String, about: String): LoreCard? {
        val (triggers, description) = about.lines().partition { line ->
            LABELLED.matchEntire(line.trim())?.groupValues?.get(1)?.trim()?.let(Property::keyOf) == key(TRIGGERS)
        }
        val written = triggers.lastOrNull()?.substringAfter(':').orEmpty().trim()
        return LoreCard.of(id, kind, name, description.joinToString("\n"), written)
    }

    /** [card] as the player reads and edits it: its name, then everything [about] it. */
    public fun of(card: LoreCard): String = listOf("$NAME: ${card.name}", about(card)).filter(String::isNotEmpty)
        .joinToString("\n")

    /** Everything on [card] after its name, as the player edits it: its description, then its triggers. */
    public fun about(card: LoreCard): String =
        listOfNotNull(card.description, card.triggers?.let { "$TRIGGERS: $it" }).joinToString("\n")

    /** What the narrator reads of [card]: its name, so the entry says what it is about, then its description. */
    public fun entry(card: LoreCard): String = listOfNotNull(card.name, card.description).joinToString(": ")

    /** The lines of [text] that say something, each with its label when it has one. */
    private fun lines(text: String): List<Pair<String?, String>> = text.take(MAX_LENGTH).lines().mapNotNull { line ->
        val labelled = LABELLED.matchEntire(line.trim())
        when {
            labelled != null -> labelled.groupValues[2].trim().takeIf(String::isNotEmpty)?.let {
                labelled.groupValues[1].trim() to it
            }
            else -> line.trim().takeIf(String::isNotEmpty)?.let { null to it }
        }
    }

    private fun Character.withMore(label: String, value: String): Character {
        val before = property(label)?.value
        return withProperty(label, listOfNotNull(before, value).joinToString(" "))
    }

    private fun key(label: String) = Property.keyOf(label)

    private fun word(text: String) = text.trim().takeIf(String::isNotEmpty)

    /** "Label: value", the label a few words at most, so a line of prose with a colon in it stays prose. */
    private val LABELLED = Regex("""^([\p{L}][\p{L}\p{N} '\-]{0,30}):(.*)$""")
}
