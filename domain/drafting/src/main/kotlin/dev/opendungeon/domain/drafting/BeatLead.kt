package dev.opendungeon.domain.drafting

/** What the player asks the next beat to do: carry on from the story, or something the narrator brings to it. */
public enum class BeatLead {
    /** The story carries on from where it stands: the next beat, and nothing asked of it beyond that. */
    People,

    /** The narrator brings in something new, such as an event, an arrival or a turn. */
    SomethingHappens,

    /** The narrator describes the scene as it stands, and nothing new happens. */
    DescribeScene,

    /** The narrator lets time pass to the next moment worth playing, and sets it. */
    TimePasses,
}
