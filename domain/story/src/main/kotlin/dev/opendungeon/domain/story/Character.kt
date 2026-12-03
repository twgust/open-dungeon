package dev.opendungeon.domain.story

/**
 * A person in the story, as the author writes them: who they are and how they sound. One shape serves cast
 * cards, the composer form and the player's own character, so every field is optional and screens show what is
 * filled. Nothing here assumes a human: a galactic emperor and a talking cat fill the same card.
 *
 * The whole card is the author's, edited in place, before and during play.
 */
public data class Character(
    val id: CharacterId,
    /** What they are to the story, e.g. "a disgraced smuggler" or "the emperor's cat". */
    val role: String? = null,
    val name: String? = null,
    /** What is true of them when the story begins, each under its own label: age, species, rank, anything. */
    val properties: List<Property> = emptyList(),
    val personality: List<String> = emptyList(),
    val wants: String? = null,
    val flaw: String? = null,
    val goodAt: String? = null,
    val voice: Voice = Voice(),
    /** Behaviours, each with what sets it off. */
    val habits: List<Habit> = emptyList(),
    /** How they look that does not change, one item each, so a prompt can pick one rather than all. */
    val features: List<Feature> = emptyList(),
    val secret: Secret = Secret.None,
    /**
     * The words that bring this card into a beat when the latest beats mention one, comma-separated as the player
     * wrote them; `null` until they wrote any, which leaves it to the card's name.
     */
    val triggers: String? = null,
) {
    init {
        require(triggers == null || triggers.isNotBlank()) { "Blank triggers are none" }
        val labels = properties.map { it.key }
        require(labels.size == labels.toSet().size) { "Each property has its own label" }
    }

    /** The property labelled [label], whatever its case. */
    public fun property(label: String): Property? = properties.firstOrNull { it.key == Property.keyOf(label) }

    /** A copy with [label] set to [value], kept where it was; a blank value removes it. */
    public fun withProperty(label: String, value: String?): Character {
        val text = value?.takeIf(String::isNotBlank)
        val existing = property(label)
        val kept = when {
            text == null -> properties - listOfNotNull(existing).toSet()
            existing == null -> properties + Property(label.trim(), text)
            else -> properties.map { if (it == existing) it.copy(value = text) else it }
        }
        return copy(properties = kept)
    }

    public operator fun get(line: CharacterLine): String? = when (line) {
        CharacterLine.Role -> role
        CharacterLine.Name -> name
        CharacterLine.Age -> property(Property.AGE)?.value
        CharacterLine.Gender -> property(Property.GENDER)?.value
        CharacterLine.Appearance -> features.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text }
        CharacterLine.Personality -> personality.takeIf { it.isNotEmpty() }?.joinToString(", ")
        CharacterLine.Speech -> voice.style
        CharacterLine.VoiceLine -> voice.examples.firstOrNull()
        CharacterLine.Wants -> wants
        CharacterLine.Flaw -> flaw
        CharacterLine.Habit -> habits.firstOrNull()?.toString()
        CharacterLine.GoodAt -> goodAt
    }

    /**
     * Returns a copy with [line] set to [text], kept exactly as typed so a field being edited reads back
     * what it holds; blank text clears the line. [CharacterLine.Personality] is the exception: it is a
     * list, split at commas, so it reads back normalised. A line that stands for the first of several items
     * (a voice line, a habit) sets that one and keeps the rest.
     */
    public fun with(line: CharacterLine, text: String?): Character {
        val value = text?.takeIf(String::isNotBlank)
        return when (line) {
            CharacterLine.Role -> copy(role = value)
            CharacterLine.Name -> copy(name = value)
            CharacterLine.Age -> withProperty(Property.AGE, value)
            CharacterLine.Gender -> withProperty(Property.GENDER, value)
            CharacterLine.Appearance -> copy(features = listOfNotNull(value?.let(::Feature)))
            CharacterLine.Personality -> copy(
                personality = value?.split(',')?.map(String::trim)?.filter(String::isNotEmpty).orEmpty(),
            )
            CharacterLine.Speech -> copy(voice = voice.copy(style = value))
            CharacterLine.VoiceLine -> copy(voice = voice.copy(examples = voice.examples.replaceFirst(value)))
            CharacterLine.Wants -> copy(wants = value)
            CharacterLine.Flaw -> copy(flaw = value)
            CharacterLine.Habit -> copy(habits = habits.replaceFirst(value?.let { Habit(it) }))
            CharacterLine.GoodAt -> copy(goodAt = value)
        }
    }

    /** The card without its properties and secret: the lines the assistant writes. */
    public fun card(): Character = copy(properties = emptyList(), secret = Secret.None)

    private fun <T> List<T>.replaceFirst(item: T?): List<T> = listOfNotNull(item) + drop(1)
}

/**
 * Something true of a character under a label of the author's choosing. [label] is shown as written;
 * [key] is how two labels are told apart, so "Age" and "age " are one property.
 */
public data class Property(val label: String, val value: String) {
    init {
        require(label.isNotBlank()) { "A property has a label" }
        require(value.isNotBlank()) { "A property has a value" }
    }

    val key: String get() = keyOf(label)

    public companion object {
        public const val AGE: String = "Age"
        public const val GENDER: String = "Gender"

        /** Labels offered when adding a property: common enough to suggest, never required. */
        public val SUGGESTED: List<String> = listOf(AGE, GENDER, "Species", "Body", "Title", "Where", "Has", "Health")

        public fun keyOf(label: String): String = label.trim().lowercase()
    }
}

/** How someone sounds: a style, lines that rotate so none is parroted, tics, and what they never say. */
public data class Voice(
    val style: String? = null,
    val examples: List<String> = emptyList(),
    val tics: List<String> = emptyList(),
    val neverSays: List<String> = emptyList(),
) {
    val isEmpty: Boolean get() = style == null && examples.isEmpty() && tics.isEmpty() && neverSays.isEmpty()
}

/** A behaviour and what sets it off: "counts the coins twice", "when she is lying". */
public data class Habit(val behaviour: String, val trigger: String? = null) {
    init {
        require(behaviour.isNotBlank()) { "A habit does something" }
    }

    override fun toString(): String = listOfNotNull(behaviour, trigger).joinToString(" ")
}

/** A part of how someone looks. A [pinned] feature is always in mind; the rest come up when they matter. */
public data class Feature(val text: String, val pinned: Boolean = false) {
    init {
        require(text.isNotBlank()) { "A feature describes something" }
    }
}

/** The lines the creation wizard edits on a card, one text each. The secret is deliberately not one of them. */
public enum class CharacterLine {
    Role,
    Name,
    Age,
    Gender,
    Appearance,
    Personality,
    Speech,
    VoiceLine,
    Wants,
    Flaw,
    Habit,
    GoodAt,
}

/** What a character hides. A [Sealed] secret is never shown to the player; only story prompts read it. */
public sealed interface Secret {
    public data object None : Secret

    public data class Known(val text: String) : Secret

    public data class Sealed(val text: String) : Secret
}
