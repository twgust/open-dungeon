package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StorySetup

/**
 * What a narrator is given to write the next beat: the setup, a short window of the latest beats word for word,
 * and what the story established before and during that window, each fact dated. Its size does not grow with the
 * story: the window and the memory each have a budget.
 */
public data class NarrationContext(
    /** The story's setup, with each person's properties as the ledger holds them at the window's end. */
    val setup: StorySetup,
    /** The latest beats, oldest first, told word for word. Never empty: the newest beat is always among them. */
    val recent: List<Beat>,
    /** Whether the story has beats before [recent]. */
    val earlierLeftOut: Boolean,
    /**
     * What the story established, oldest first: what holds now, and what held once and was replaced. Only what the
     * player's character knows: the narration is told to the player, and a secret in the prompt is one the prose
     * can give away.
     */
    val memory: List<Memory>,
    /** How many facts were left out of [memory] to keep it within its budget: those bearing least on the scene. */
    val memoryLeftOut: Int,
    /** When the story stands at the window's end, as the story put it; `null` while it has not said. */
    val now: StoryTime?,
)

/**
 * One fact the story established, as a narrator reads it. A fact with a [property] is the value of that property
 * of the people it is [about]: "a boy", labelled "Body", about Alex.
 */
public data class Memory(
    val text: String,
    val about: Set<CharacterId>,
    val property: String?,
    val since: When,
    /** When it stopped holding; `null` while it still holds. */
    val until: When?,
    /** Everyone in the setting knows it, whether or not they were there. */
    val public: Boolean,
    /** The lore cards it is about, besides any people. */
    val concerns: Set<LoreId> = emptySet(),
    /**
     * For a fact kept private, who besides the one it is recalled for knows it by now, empty when nobody does;
     * `null` for one anyone can know, by being told or by seeing it.
     */
    val alsoKnownBy: Set<CharacterId>? = null,
)

/** When a fact began or stopped holding. */
public sealed interface When {
    /** Before the first beat: how things stood when the story began. */
    public data object Start : When

    /** At a beat: [time] as the story put it, if it did, and [beatsAgo], 0 for the window's last beat. */
    public data class At(val time: StoryTime?, val beatsAgo: Int) : When
}
