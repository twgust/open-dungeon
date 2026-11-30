package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId

@JvmInline
public value class FactId(public val value: String)

@JvmInline
public value class PerceptionId(public val value: String)

@JvmInline
public value class OpId(public val value: String)

/** When something happens, as the story puts it: "Sunday afternoon", "the third night out". */
@JvmInline
public value class StoryTime(public val label: String)

/** Where in a story something happens: before it begins, or at one of its beats. */
public sealed interface Moment {
    /** Before the first beat: how things stood when the story was created. */
    public data object Start : Moment

    public data class At(val beat: BeatId) : Moment
}

/**
 * One plain claim about the story, true from [since] until a fact that [replaces] it begins.
 *
 * A fact with a [property] is a property of the people it is [about]: their age, their looks, where they are,
 * what they carry. The label is the player's or the story's own word, never a fixed list, so it fits a galactic
 * emperor as well as a talking cat. A fact without one is something that happened or something known, and may
 * concern places, things or lore the player keeps cards for.
 *
 * An [untrue] fact is a belief: it is not so in the story, and holds only in the heads of those who perceive it. Nobody
 * sees it, nobody knows it without being told, and it never stands in for what is true, so it is private, is no
 * property and replaces nothing.
 */
public data class Fact(
    val id: FactId,
    /** The claim, or a property's value ("seventeen", "a girl", "the café on Linden Row"). */
    val text: String,
    val about: Set<CharacterId> = emptySet(),
    val property: String? = null,
    val since: Moment = Moment.Start,
    val replaces: FactId? = null,
    val audience: Audience = Audience.Private,
    /** The lore cards it is about, besides any people: the mill that burned, the ring that changed hands. */
    val concerns: Set<LoreId> = emptySet(),
    val untrue: Boolean = false,
) {
    init {
        require(text.isNotBlank()) { "A fact says something" }
        require(property == null || property.isNotBlank()) { "A property has a label" }
        require(property == null || about.isNotEmpty()) { "A property belongs to someone" }
        require(!untrue || (audience == Audience.Private && property == null && replaces == null)) {
            "A belief is private, no property, and replaces nothing"
        }
    }
}

/** Who can know a fact without being told. */
public enum class Audience {
    /** Everyone in the setting, whether or not they were there. */
    Public,

    /** Anyone who shares a scene with the people it is about, from when it holds: a new scar, a cut of hair. */
    Visible,

    /** Only those who perceived it or were told. */
    Private,
}

/** [who] came to know [fact] at [at], and how. */
public data class Perception(
    val id: PerceptionId,
    val fact: FactId,
    val who: CharacterId,
    val at: Moment,
    val how: How,
    val certainty: Certainty = Certainty.Sure,
)

public sealed interface How {
    /** They were there. */
    public data object Witnessed : How

    /** Someone told them; [by] is `null` when the story does not say who. */
    public data class Told(val by: CharacterId? = null) : How

    /** It was visible and they shared a scene with it. Worked out by the ledger, never written. */
    public data object Saw : How

    /** They knew it when the story began. */
    public data object FromTheStart : How
}

/** How sure the one who recorded a perception was. Unsure perceptions wait for the player to check. */
public enum class Certainty { Sure, Unsure }
