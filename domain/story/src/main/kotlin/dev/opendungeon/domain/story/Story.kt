package dev.opendungeon.domain.story

import dev.opendungeon.core.model.ModelId
import java.math.BigDecimal

/**
 * A story being played: what the player chose for it, the beats so far, and what the player is writing
 * and has not used yet. Persisted after every change, so play survives the app being killed.
 */
public data class Story(
    val id: StoryId,
    val setup: StorySetup,
    /** Oldest first. A story always has at least one beat: it begins with its opening. */
    val beats: List<Beat>,
    /** The player's direction for the next beat a model writes. Cleared once it is written: the beat keeps it. */
    val guide: String? = null,
    val unsent: Unsent = Unsent(),
    /**
     * What the story is called, as the player or the drafting model named it; `null` until it is named.
     * Set apart from play: saving the story never writes it, see [StoryRepository].
     */
    val title: String? = null,
    /** How the player wants its beats written, for every beat until they change it. */
    val style: StoryStyle = StoryStyle(),
    /**
     * The model this story is written with, when the player chose one for it; `null` writes it with the model
     * chosen for every story. Set apart from play like the title, see [StoryRepository].
     */
    val model: ModelId? = null,
    /**
     * What writing beats in play has cost so far, in USD, as OpenRouter charged it. Beats taken back or written
     * again still count: the money was spent. Writes OpenRouter put no price on add nothing.
     */
    val spent: BigDecimal = BigDecimal.ZERO,
    /**
     * The beat after which the player last revised the story's instructions, plot essentials or limits; `null` while they
     * never did, or that beat is gone. Beats up to it were written under the setup as it was then.
     */
    val revisedAfter: BeatId? = null,
    /**
     * What has happened so far, a line per event, as read from the beats in the background and as the player
     * corrected it. Set apart from play like the title: saving the story never writes it, see [StoryRepository].
     */
    val chronicle: Chronicle = Chronicle(),
) {
    init {
        require(beats.isNotEmpty()) { "A story begins with its opening, so it always has a beat" }
        require(spent.signum() >= 0) { "Nothing is earned by writing" }
    }

    /**
     * This story with its AI instructions, plot essentials and limits as [revision] has them, marked as revised after
     * its last beat; unchanged when the revision changes nothing.
     */
    public fun revised(revision: SetupRevision): Story {
        val after = setup.copy(
            instructions = StorySetup.instructions(revision.instructions),
            essentials = StorySetup.essentials(revision.essentials),
            limits = revision.limits.copy(note = revision.limits.note?.trim()?.takeIf(String::isNotEmpty)),
        )
        return if (after == setup) this else copy(setup = after, revisedAfter = beats.last().id)
    }

    /** This story having spent [cost] more, when OpenRouter said what it cost. */
    public fun spending(cost: BigDecimal?): Story = if (cost == null) this else copy(spent = spent + cost)

    public companion object {
        /** Longest beat, typed or written: a long scene with room to spare, not a chapter. */
        public const val MAX_BEAT_LENGTH: Int = 8_000

        /** Longest turn the player can send. */
        public const val MAX_TURN_LENGTH: Int = 4_000

        /** Longest direction, or reason for a retry: pointers, not a script. */
        public const val MAX_NOTE_LENGTH: Int = 1_000

        /** Longest title: one line in the library, with room for a long name. */
        public const val MAX_TITLE_LENGTH: Int = 60
    }
}

/**
 * What the player can revise once a story is under way, as they typed it. Its people and lore are changed on their
 * cards instead, and its author's note with its style.
 */
public data class SetupRevision(val instructions: String, val essentials: String, val limits: ContentLimits) {
    public companion object {
        /** [setup]'s revisable parts as they stand, to revise from. */
        public fun of(setup: StorySetup): SetupRevision =
            SetupRevision(setup.instructions, setup.essentials, setup.limits)
    }
}

/**
 * What a story is told from, as the player set it up: the AI instructions the narrator follows, the plot essentials
 * every beat is given, the limits, and the cards for its people and lore. The instructions, essentials and limits can
 * be revised since; the cards are edited in place.
 */
public data class StorySetup(
    /** How the story is to be written, in the player's words: sent with every beat, ahead of everything else. */
    override val instructions: String = "",
    /** What is always true of the story, in the player's words: its world, its premise, what matters throughout. */
    override val essentials: String = "",
    override val protagonist: Character? = null,
    override val limits: ContentLimits = ContentLimits(),
    val cast: List<Character> = emptyList(),
    /** The places, things, groups and lore the player keeps cards for, in the order added. */
    override val lore: List<LoreCard> = emptyList(),
) : StoryChoices {
    init {
        require(instructions == instructions(instructions)) { "Instructions are kept trimmed and within length" }
        require(essentials == essentials(essentials)) { "Essentials are kept trimmed and within length" }
    }

    override val castInStory: List<Character> get() = cast

    /** Everyone in the story: the protagonist first, then the cast. */
    val people: List<Character> get() = listOfNotNull(protagonist) + cast

    /** [card] in place of the person with its id, whole. Nothing changes when there is no such person. */
    public fun withCard(card: Character): StorySetup {
        fun Character.updated() = if (id == card.id) card else this
        return copy(protagonist = protagonist?.updated(), cast = cast.map { it.updated() })
    }

    /** [card] in place of the card with its id, or added after the others when there is none. */
    public fun withLore(card: LoreCard): StorySetup = copy(lore = lore.withCard(card))

    /** Without the card [id]; unchanged when there is none. */
    public fun withoutLore(id: LoreId): StorySetup = copy(lore = lore.filterNot { it.id == id })

    public companion object {
        /** Longest AI instructions: the narrator's whole system prompt, with room to add to the app's. */
        public const val MAX_INSTRUCTIONS_LENGTH: Int = 12_000

        /** Longest plot essentials: what is always true, read with every beat; cards hold the rest. */
        public const val MAX_ESSENTIALS_LENGTH: Int = 4_000

        /** [text] as instructions keep it: trimmed and cut to length. */
        public fun instructions(text: String): String = text.trim().take(MAX_INSTRUCTIONS_LENGTH).trimEnd()

        /** [text] as essentials keep it: trimmed and cut to length. */
        public fun essentials(text: String): String = text.trim().take(MAX_ESSENTIALS_LENGTH).trimEnd()
    }
}

/** [card] in place of the card with its id, or added after the others when there is none. */
internal fun List<LoreCard>.withCard(card: LoreCard): List<LoreCard> =
    if (any { it.id == card.id }) map { if (it.id == card.id) card else it } else this + card

/**
 * One passage of the story, set apart from the next on the page. [mode] says how a turn is meant; other beats keep
 * [TurnMode.Do].
 */
public data class Beat(
    val id: BeatId,
    val kind: Kind,
    val text: String,
    val mode: TurnMode = TurnMode.Do,
    /**
     * Every version of a beat written more than once, in the order written, each once; [text] is the one in the
     * story. Empty for a beat written once, which is its own only version.
     */
    val takes: List<String> = emptyList(),
    /**
     * What writing every version of this beat cost, in USD, as OpenRouter charged it; `null` for a beat the player
     * wrote, or when OpenRouter never said.
     */
    val cost: BigDecimal? = null,
    /**
     * How its versions were told, part by part, for each version whatever wrote it recorded that for: who perceived
     * each part, and whose words it is. A version the player typed as plain text, or edited since, has none; see
     * [telling].
     */
    val tellings: List<Telling> = emptyList(),
    /** What the beat is in a story told by its cast: whose move, who perceived it; `null` for any other beat. */
    val cue: Cue? = null,
    /**
     * The player's direction this beat was written under, if any, never part of the story. It stays with the beat, so
     * every later request still sends it where the player gave it, as a note the player typed into the story would be.
     */
    val guide: String? = null,
) {
    init {
        require(takes.isEmpty() || (text in takes && takes.toSet().size == takes.size)) {
            "A beat shows one of its versions, and keeps each version once"
        }
        require(cost == null || cost.signum() >= 0) { "Nothing is earned by writing" }
        require(tellings.all { it.text in versionTexts }) { "A telling tells one of the beat's versions" }
        require(tellings.distinctBy(Telling::text).size == tellings.size) { "Each version is told once" }
    }

    /** Which version is shown, from 0, of [versions]. */
    val take: Int get() = takes.indexOf(text).coerceAtLeast(0)

    /**
     * How the version shown was told, when that was recorded and it still reads as told; `null` otherwise, and then
     * who perceived it is what its [kind] and [mode] say: a thought is the player's character's alone, anything else
     * was perceived by everyone in the scene.
     */
    val telling: Telling? get() = tellings.firstOrNull { it.text == text }

    private val versionTexts: List<String> get() = takes.ifEmpty { listOf(text) }

    /** How many versions there are to choose from: 1 for a beat written once. */
    val versions: Int get() = takes.size.coerceAtLeast(1)

    /**
     * This beat written again as [again], for [cost]: the new version is shown, every earlier one kept to go back to,
     * and what it cost added to what the others did.
     */
    public fun rewritten(again: String, cost: BigDecimal? = null, telling: Telling? = null): Beat {
        require(telling == null || telling.text == again) { "A telling tells the version it comes with" }
        val kept = takes.ifEmpty { listOf(text) }
        return copy(
            text = again,
            takes = if (again in kept) kept else kept + again,
            cost = if (cost == null) this.cost else (this.cost ?: BigDecimal.ZERO) + cost,
            tellings = tellings.filterNot { it.text == again } + listOfNotNull(telling),
        )
    }

    /**
     * This beat with the version shown worded as [edited], in its place among the others. Whatever was recorded of
     * how it was told goes with the old words: nobody knows any more who perceived the new ones.
     */
    public fun edited(edited: String): Beat {
        if (takes.isEmpty()) return copy(text = edited, tellings = tellings.filter { it.text == edited })
        val reworded = takes.mapIndexed { index, version -> if (index == take) edited else version }
        val versions = reworded.distinct()
        return copy(
            text = edited,
            takes = versions.takeIf { it.size > 1 }.orEmpty(),
            tellings = tellings.filter { it.text in versions },
        )
    }

    /** This beat showing version [take] instead; unchanged when there is no such version. */
    public fun showing(take: Int): Beat = takes.getOrNull(take)?.let { copy(text = it) } ?: this

    public enum class Kind {
        /** How the story begins, from story creation. */
        Opening,

        /** What the player wrote for their character to do or say. */
        Turn,

        /** What a model wrote, as it wrote it or as the player edited it since. */
        Narration,
    }
}

/** How the player means a turn: the same words are something done, said aloud, thought, or the story itself. */
public enum class TurnMode {
    /** What their character does: "I climb the wall." */
    Do,

    /** What their character says aloud, word for word. */
    Say,

    /** What goes through their character's mind. Nobody in the story hears it. */
    Think,

    /** The player writes the story on in their own prose, and the narrator carries on from it. */
    Story,
}

/**
 * What the player is writing on a story and has not used yet. Kept with the story, so leaving the
 * screen or the app dying loses none of it.
 */
public data class Unsent(
    /** The player's next turn, as typed. */
    val turn: String = "",
    /** How the next turn is meant. It stays as chosen from turn to turn, until the player picks another. */
    val mode: TurnMode = TurnMode.Do,
    /** The note or edit the player has open, if any. */
    val composer: Composer? = null,
    /**
     * Who of the cast the player put in the scene for the next turn told by the cast, when they changed it since the
     * last such turn; `null` carries the scene on as the story's beats left it.
     */
    val scene: Set<CharacterId>? = null,
) {
    /**
     * The next turn as a beat. Who perceives it follows from the scene it is played in: everyone there, or the
     * player's character alone for a thought.
     */
    public fun asBeat(id: BeatId): Beat = Beat(id, Beat.Kind.Turn, turn.trim(), mode)
}

/** A note or an edit the player has open under the story, with its text as typed so far. */
public sealed interface Composer {
    public val text: String

    /** A direction for the next beat. */
    public data class Guide(override val text: String) : Composer

    /** What was wrong with the last beat, for writing it again. */
    public data class Reason(override val text: String) : Composer

    /** [beat] being edited in place; [text] is its new text. */
    public data class Edit(val beat: BeatId, override val text: String) : Composer
}
