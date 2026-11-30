package dev.opendungeon.domain.drafting

/**
 * Who opens a beat. Most beats are the people in the scene answering the player, with no narration around them; the
 * narrator steps in only when the player asks it to bring something to the scene, or when nobody is there to answer.
 *
 * A beat is told in three kinds of output: what people say, in quotes; what they do, between asterisks; and
 * narration, which brings in what nobody in the scene could say.
 */
public enum class BeatLead(
    /** Whether the narrator writes before anyone answers. */
    public val narrated: Boolean,
) {
    /** The people in the scene answer for themselves: their words and their actions, and nothing else. */
    People(narrated = false),

    /** The narrator brings in something new, such as an event, an arrival or a turn, and the people answer it. */
    SomethingHappens(narrated = true),

    /** The narrator describes the scene as it stands, and nothing new happens. */
    DescribeScene(narrated = true),

    /** The narrator lets time pass to the next moment worth playing, and sets it. */
    TimePasses(narrated = true),

    /**
     * The narrator tells what the people in the scene see of what the player's turn says they do, and what it does at
     * once, and the people answer it. Never the player's to choose: a beat the people answer takes it when the turn
     * is something done, which they perceive only as the narration tells it.
     */
    YourAct(narrated = true),

    /**
     * The narrator reads the player's direction for a beat the people answer: it brings in what the direction asks to
     * happen, or hands the moment straight to whoever answers when the direction is about what people say or do.
     * Never the player's to choose: a beat the people answer takes it when the player gave a direction.
     */
    AsDirected(narrated = true),
}
