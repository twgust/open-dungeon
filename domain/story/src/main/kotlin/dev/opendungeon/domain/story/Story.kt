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
    /** The player's direction for the next beat a model writes. Used once, then cleared. */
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
     * The beat after which the player last revised the story's premise, tone, setting or limits; `null` while they
     * never did, or that beat is gone. Beats up to it were written under the setup as it was then.
     */
    val revisedAfter: BeatId? = null,
) {
    init {
        require(beats.isNotEmpty()) { "A story begins with its opening, so it always has a beat" }
        require(spent.signum() >= 0) { "Nothing is earned by writing" }
    }

    /**
     * This story with its premise, tone, setting and limits as [revision] has them, marked as revised after its last
     * beat; unchanged when the revision changes nothing. Blank words leave a choice out.
     */
    public fun revised(revision: SetupRevision): Story {
        val after = setup.copy(
            premise = revision.premise.asPhrase(setup.premise),
            tone = revision.tone.asPhrase(setup.tone),
            setting = revision.setting.asPhrase(setup.setting),
            limits = revision.limits.copy(note = revision.limits.note?.trim()?.takeIf(String::isNotEmpty)),
        )
        return if (after == setup) this else copy(setup = after, revisedAfter = beats.last().id)
    }

    /** These words as a phrase: [before] when they are its words, the player's own otherwise, none when blank. */
    private fun String.asPhrase(before: Phrase?): Phrase? {
        val words = trim().take(MAX_SETUP_LENGTH)
        return when {
            words.isEmpty() -> null
            words == before?.text -> before
            else -> Phrase.Own(words)
        }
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

        /** Longest premise, tone or setting as the player revises it: a paragraph, not a treatment. */
        public const val MAX_SETUP_LENGTH: Int = 1_000

        /** Longest title: one line in the library, with room for a long name. */
        public const val MAX_TITLE_LENGTH: Int = 60
    }
}

/**
 * The choices the player can revise once a story is under way, as they typed them: blank words leave a choice out.
 * Its people are changed on their cards instead.
 */
public data class SetupRevision(
    val premise: String,
    val tone: String,
    val setting: String,
    val limits: ContentLimits,
) {
    public companion object {
        /** [setup]'s revisable choices as they stand, to revise from. */
        public fun of(setup: StorySetup): SetupRevision = SetupRevision(
            premise = setup.premise?.text.orEmpty(),
            tone = setup.tone?.text.orEmpty(),
            setting = setup.setting?.text.orEmpty(),
            limits = setup.limits,
        )
    }
}

/**
 * What the player chose for a story when it began; its premise, tone, setting and limits can be revised since. Only
 * the people in the story are kept.
 */
public data class StorySetup(
    override val genres: List<Phrase> = emptyList(),
    override val twist: Phrase? = null,
    override val protagonist: Character? = null,
    override val tone: Phrase? = null,
    override val setting: Phrase? = null,
    override val limits: ContentLimits = ContentLimits(),
    override val premise: Phrase? = null,
    val cast: List<Character> = emptyList(),
    /** The places, things, groups and lore the player keeps cards for, in the order added. */
    val lore: List<LoreCard> = emptyList(),
) : StoryChoices {
    override val castInStory: List<Character> get() = cast

    /** Everyone in the story: the protagonist first, then the cast. */
    val people: List<Character> get() = listOfNotNull(protagonist) + cast

    /**
     * [card] in place of the person with its id. How they started, their properties and secret, is kept as it
     * was: once a story begins, the ledger owns it. Nothing changes when there is no such person.
     */
    public fun withCard(card: Character): StorySetup {
        fun Character.updated() = if (id == card.id) card.copy(properties = properties, secret = secret) else this
        return copy(protagonist = protagonist?.updated(), cast = cast.map { it.updated() })
    }

    /** [card] in place of the card with its id, or added after the others when there is none. */
    public fun withLore(card: LoreCard): StorySetup = copy(
        lore = if (lore.any { it.id == card.id }) lore.map { if (it.id == card.id) card else it } else lore + card,
    )

    /** Without the card [id]; unchanged when there is none. */
    public fun withoutLore(id: LoreId): StorySetup = copy(lore = lore.filterNot { it.id == id })

    public companion object {
        /** The choices [draft] holds, with the people left out of the story dropped. */
        public fun of(draft: StoryDraft): StorySetup = StorySetup(
            genres = draft.genres,
            twist = draft.twist,
            protagonist = draft.protagonist,
            tone = draft.tone,
            setting = draft.setting,
            limits = draft.limits,
            premise = draft.premise,
            cast = draft.castInStory,
        )
    }
}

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
     * Whom a said turn is said to alone, out of everyone's hearing but theirs; empty for a turn said aloud. It only
     * means anything while [mode] is [TurnMode.Say], and it goes back to aloud once the turn is sent.
     */
    val to: Set<CharacterId> = emptySet(),
) {
    /** The next turn as a beat: said to [to] alone when whispered, so only they and the player's character hear it. */
    public fun asBeat(id: BeatId): Beat {
        val text = turn.trim()
        val whispered = mode == TurnMode.Say && to.isNotEmpty()
        val tellings = if (whispered) listOf(Telling(listOf(Told(text, Hearers.Only(to))))) else emptyList()
        return Beat(id, Beat.Kind.Turn, text, mode, tellings = tellings)
    }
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
