package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode

/**
 * Everything one person in a story can draw on when they speak: who they are, what they know and since when, and
 * what they saw and heard of the latest scenes they were in. Built in code from the ledger and from how each beat
 * was told, so what they say can only come from what they perceived. Nothing the player's character alone knows is
 * in it, nor anything anyone else knows that they were never told.
 */
public data class Perspective(
    /** Whom it is of. */
    val speaker: Speaker,
    /** Their own card as it stands, properties as the ledger holds them now; for someone unnamed, only their name. */
    val self: Character,
    /** Their secret, when they have one: theirs to keep, hint at, give away or act on. */
    val secret: Secret?,
    /** The world as everyone in it knows it: none of the premise, which is the player's story, not theirs. */
    val world: World,
    /** The others in the scene as they see them, the player's character first. */
    val around: List<Seen>,
    /** What they know beside what they saw lately, oldest first: dated, and replaced only when they know it was. */
    val knowledge: List<Memory>,
    /** How many facts they know were left out of [knowledge] for its budget: those bearing least on the scene. */
    val knowledgeLeftOut: Int,
    /** The places, things and lore they have come across: in what they perceived, or in what they know. */
    val lore: List<LoreCard>,
    /** The latest beats they perceived anything of, oldest first, each with only the parts they perceived. */
    val scenes: List<Scene>,
    /** Whether they perceived earlier beats than [scenes]. */
    val earlierLeftOut: Boolean,
    /** When the story stands now, as it put it; `null` while it has not said. */
    val now: StoryTime?,
    /** What to call each person whose part is among [scenes], by the name or role the story gives them. */
    val called: Map<CharacterId, String> = emptyMap(),
) {
    /** A secret, and whether the player's character knows it too. */
    public data class Secret(val text: String, val sharedWithYou: Boolean)

    /**
     * How the story is written and how far it may go, which every part of it follows: the player's AI instructions,
     * their author's note and the limits. The plot essentials are not among them: they are the narrator's, and may
     * hold what this person was never told.
     */
    public data class World(val instructions: String, val note: String?, val limits: ContentLimits)

    /**
     * Someone they can see: by name and role, how they look, and the properties of theirs they know, as they know
     * them. Nothing of what drives them or what they hide.
     */
    public data class Seen(val person: Character, val isYou: Boolean)

    /** What they perceived of one beat. */
    public data class Scene(val beat: BeatId, val kind: Beat.Kind, val mode: TurnMode, val parts: List<Told>) {
        init {
            require(parts.isNotEmpty()) { "A scene they perceived nothing of is not theirs" }
        }
    }
}
