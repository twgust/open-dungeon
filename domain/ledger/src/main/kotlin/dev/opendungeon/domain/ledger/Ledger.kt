package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.CharacterId

/** A [Moment] placed in its story: its [order] (0 before the story, then one per beat) and its story time. */
public data class Point(val moment: Moment, val order: Int, val time: StoryTime?) : Comparable<Point> {
    override fun compareTo(other: Point): Int = order.compareTo(other.order)
}

/** A fact as the ledger holds it: placed in the story, with what replaced it and who wrote it. */
public data class Entry(
    val fact: Fact,
    val since: Point,
    /** The fact that stopped this one holding, if any, from [until]. */
    val replacedBy: FactId?,
    val until: Point?,
    val source: Source,
) {
    val id: FactId get() = fact.id

    /** Whether it holds at [at]. */
    public fun holdsAt(at: Point): Boolean = since <= at && (until == null || at < until)
}

/** How [who] came to know a fact. [source] is `null` for what the ledger works out itself, such as [How.Saw]. */
public data class Learned(
    val id: PerceptionId,
    val fact: FactId,
    val who: CharacterId,
    val at: Point,
    val how: How,
    val certainty: Certainty,
    val source: Source?,
)

/**
 * A fact as one person knows it. [learned] is `null` for public facts, which nobody had to learn. [endsForThem]
 * is when it stopped holding as far as they know: never, while they have not learned what replaced it.
 */
public data class Known(val entry: Entry, val learned: Learned?, val endsForThem: Point?)

/** A property that changed since [observer] last saw its owner, with the value they still hold, if any. */
public data class Change(val now: Entry, val theyKnow: Entry?)

/** Someone the story brought in at [at] whom the setup did not cast, as the reader named them. */
public data class Newcomer(val id: CharacterId, val name: String?, val role: String?, val at: Point, val source: Source)

/** Something that needs the player's eye. */
public sealed interface Check {
    /** The scraper was unsure whether [learned]'s person perceived [entry]. */
    public data class Unsure(val learned: Learned, val entry: Entry) : Check

    /** A correction or a change of the player's whose target is gone, usually because a beat was written again. */
    public data class Detached(val op: LedgerOp) : Check
}

/**
 * Everything true in one story, since when, and who knows it. Folded from the story's log by [LedgerFold]; it
 * never changes, so a new op means a new ledger.
 *
 * The protagonist ([you]) is present in every scene. Everyone else is present where a scene says so.
 */
@Suppress("TooManyFunctions") // One query per question a screen or a prompt asks.
public class Ledger internal constructor(
    public val you: CharacterId,
    /** Every point of the story in order: [Moment.Start], then one per beat. Never empty. */
    public val points: List<Point>,
    entries: List<Entry>,
    perceptions: List<Learned>,
    private val presence: Map<Int, Set<CharacterId>>,
    /** Everyone the story brought in that the setup did not cast, in the order they came. */
    public val newcomers: List<Newcomer>,
    public val checks: List<Check>,
    /** What each person has pinned to keep always in mind, of the facts there are. */
    private val pins: Map<CharacterId, Set<FactId>> = emptyMap(),
) {
    private val byId: Map<FactId, Entry> = entries.associateBy { it.id }

    /** Earliest perception first, per fact and person. */
    private val learnedBy: Map<Pair<FactId, CharacterId>, List<Learned>> =
        perceptions.groupBy { it.fact to it.who }.mapValues { (_, list) -> list.sortedBy { it.at } }

    private val byFact: Map<FactId, List<Learned>> = perceptions.groupBy { it.fact }

    /** Every fact, oldest first, including those no longer true. */
    public val entries: List<Entry> = entries.sortedBy { it.since }

    /** The story's latest point: its last beat, or its start when it has none. */
    public val now: Point get() = points.last()

    public val start: Point get() = points.first()

    public fun entry(id: FactId): Entry? = byId[id]

    /** The point of [moment], or `null` when the story has no such beat. */
    public fun point(moment: Moment): Point? = points.firstOrNull { it.moment == moment }

    /** Who besides [you] was in the scene at [at]. */
    public fun present(at: Point): Set<CharacterId> = presence[at.order].orEmpty()

    /**
     * Whether the beat at [at] has been read into the ledger: a scene was recorded for it. What a beat not yet
     * read made true is not in the ledger, so a prompt that leans on the ledger tells such a beat word for word.
     */
    public fun wasRead(at: Point): Boolean = at.order in presence

    /** The properties of [who] that hold at [at], in the order they were first set. */
    public fun properties(who: CharacterId, at: Point = now): List<Entry> =
        entries.filter { it.fact.property != null && who in it.fact.about && it.holdsAt(at) }

    /** The facts [entry] replaced, newest first, ending with the first value it ever had. */
    public fun history(entry: FactId): List<Entry> =
        generateSequence(byId[entry]?.fact?.replaces?.let(byId::get)) { it.fact.replaces?.let(byId::get) }.toList()

    /**
     * How [who] first came to know [fact] by [at], or `null` when they had not. Unsure perceptions count only
     * when [includeUnsure].
     */
    public fun learned(who: CharacterId, fact: FactId, at: Point = now, includeUnsure: Boolean = false): Learned? =
        learnedBy[fact to who]?.firstOrNull { it.at <= at && (includeUnsure || it.certainty == Certainty.Sure) }

    /** Whether [who] knows [fact] at [at]: it is public, or they learned it. */
    public fun knows(who: CharacterId, fact: FactId, at: Point = now, includeUnsure: Boolean = false): Boolean {
        val entry = byId[fact] ?: return false
        if (entry.since > at) return false
        return entry.fact.audience == Audience.Public || learned(who, fact, at, includeUnsure) != null
    }

    /** When [entry] stopped holding as far as [who] knows at [at], or `null` while it holds for them. */
    public fun endFor(who: CharacterId, entry: Entry, at: Point = now): Point? {
        val successor = entry.replacedBy?.let(byId::get) ?: return null
        return successor.since.takeIf { knows(who, successor.id, at) }
    }

    /** Everything [who] knows at [at], unsure perceptions included and marked, oldest first. */
    public fun knowledgeOf(who: CharacterId, at: Point = now): List<Known> = entries.mapNotNull { entry ->
        if (entry.since > at) return@mapNotNull null
        val learned = learned(who, entry.id, at, includeUnsure = true)
        when {
            learned != null -> Known(entry, learned, endFor(who, entry, at))
            entry.fact.audience == Audience.Public -> Known(entry, null, endFor(who, entry, at))
            else -> null
        }
    }

    /** What has happened by [at] that [who] knows nothing of, not even unsurely. A belief never happened. */
    public fun unknownTo(who: CharacterId, at: Point = now): List<Entry> =
        entries.filter { !it.fact.untrue && it.since <= at && !knows(who, it.id, at, includeUnsure = true) }

    /** The facts [who] keeps always in mind, whether or not they know them at a given point. */
    public fun pinned(who: CharacterId): Set<FactId> = pins[who].orEmpty()

    /** Everyone who knows [fact], each by their first perception, sure ones first. */
    public fun knowers(fact: FactId): List<Learned> = byFact[fact].orEmpty()
        .groupBy { it.who }
        .map { (_, list) -> list.minWith(compareBy<Learned> { it.certainty }.thenBy { it.at }) }
        .sortedWith(compareBy<Learned> { it.at }.thenBy { it.who.value })

    /** Every perception of [fact], earliest first, as the fact sheet lists them. */
    public fun perceptions(fact: FactId): List<Learned> = byFact[fact].orEmpty().sortedBy { it.at }

    /** The last point before [before] at which [observer] and [subject] shared a scene, if they ever did. */
    public fun lastTogether(observer: CharacterId, subject: CharacterId, before: Point = now): Point? =
        points.lastOrNull { it < before && together(it, observer, subject) }

    /**
     * The properties of [subject] at [at] that changed since [observer] last shared a scene with them, and that
     * [observer] had not learned before [at]: what would surprise them now. Worked out from presence alone.
     */
    public fun changedSince(observer: CharacterId, subject: CharacterId, at: Point = now): List<Change> {
        if (observer == subject) return emptyList()
        val before = points.getOrNull(at.order - 1) ?: return emptyList()
        val last = lastTogether(observer, subject, at)
        return properties(subject, at)
            .filter { entry -> (last == null || entry.since > last) && !knows(observer, entry.id, before) }
            .map { entry -> Change(entry, history(entry.id).firstOrNull { knows(observer, it.id, before) }) }
    }

    private fun together(at: Point, a: CharacterId, b: CharacterId): Boolean {
        val here = present(at) + you
        return a in here && b in here
    }
}
