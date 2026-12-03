package dev.opendungeon.domain.story

/**
 * What a story is told from: the parts the player sets up before it begins, which every prompt that writes it reads.
 * A draft holds them while the player sets them up; a story keeps them once it begins.
 */
public interface StoryChoices {
    /** How the story is to be written, in the player's words; blank when they gave none. */
    public val instructions: String

    /** What is always true of the story, in the player's words; blank when they gave none. */
    public val essentials: String

    /** The player's character, addressed as "you"; `null` while there is none. */
    public val protagonist: Character?
    public val limits: ContentLimits

    /** The people in the story besides the player's character, in the order added. */
    public val castInStory: List<Character>

    /** The places, things, groups and lore the player keeps cards for, in the order added. */
    public val lore: List<LoreCard>
}
