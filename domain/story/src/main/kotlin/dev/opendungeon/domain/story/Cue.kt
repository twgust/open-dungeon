package dev.opendungeon.domain.story

/**
 * What a beat of a story told by its cast is: whose move it is, what kind of move, who was in the scene to perceive it,
 * and, for an outcome, how each attempt it resolves went, as the dice decided.
 *
 * It belongs to the beat, not to one of its versions: written again or reworded by the player, it is still the same
 * person's move, perceived by the same people, with the same dice.
 */
public data class Cue(
    val by: Actor,
    val act: Act,
    /** The cast members in the scene when it happened. The player's character is always there and never listed. */
    val scene: Set<CharacterId>,
    /** How each attempt an outcome resolves went, in the order they were made; empty for any other move. */
    val rolls: List<Roll> = emptyList(),
) {
    init {
        require(act.allows(by)) { "$act is not a move for $by" }
        require(rolls.isEmpty() || act == Act.Outcome) { "Only an outcome rolls dice" }
        require(by !is Actor.Person || by.id in scene) { "Whoever moves is in the scene" }
    }

    /** Whether [person] perceived this beat: whoever moved, and everyone in the scene unless it was a thought. */
    public fun perceivedBy(person: CharacterId): Boolean = when (act) {
        Act.Think -> false
        else -> person in scene || by == Actor.Person(person)
    }
}

/** Whose move a beat is. */
public sealed interface Actor {
    /** The narrator, saying how the attempts went. */
    public data object Narrator : Actor

    /** The player, for their character. */
    public data object Player : Actor

    /** A cast member. */
    public data class Person(val id: CharacterId) : Actor
}

/** What kind of move a beat is. */
public enum class Act {
    /** One line said aloud. */
    Say,

    /** One attempt at something, which changes the scene. */
    Do,

    /** The player's character's thought, perceived by nobody else. */
    Think,

    /** The player's own words for the story. */
    Story,

    /** How the attempts before it went: the narrator's. */
    Outcome,
    ;

    /** Whether [actor] makes moves of this kind. */
    public fun allows(actor: Actor): Boolean = when (this) {
        Say, Do -> actor !is Actor.Narrator
        Think, Story -> actor is Actor.Player
        Outcome -> actor is Actor.Narrator
    }

    public companion object {
        /** The move a player's turn of [mode] is. */
        public fun of(mode: TurnMode): Act = when (mode) {
            TurnMode.Do -> Do
            TurnMode.Say -> Say
            TurnMode.Think -> Think
            TurnMode.Story -> Story
        }
    }
}

/** How one attempt went, as code rolled it: [by] tried, or nobody, for something breaking in from outside. */
public data class Roll(val by: Actor?, val result: Result) {
    init {
        require((by == null) == (result == Result.Interruption)) { "Only an interruption is nobody's attempt" }
        require(by !is Actor.Narrator) { "The narrator attempts nothing" }
    }

    public enum class Result {
        Success,

        /** It works, but not all the way, or at a cost. */
        Partial,
        Failure,

        /** Something from outside the scene breaks in. */
        Interruption,
    }
}

/** How a story's beats are written. */
public enum class Staging {
    /** One narrator writes each beat whole. */
    Narrator,

    /** The cast moves one short beat at a time, each person from what they perceived, and the narrator resolves. */
    Ensemble,

    /**
     * An author plans each beat before a narrator writes it: what happens is chosen among ideas grown from what the
     * story established, then told.
     */
    Authored,
}
