package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId

/**
 * Folds a story's log into its [Ledger].
 *
 * Withdrawn corrections are left out first, as if never written. Things that happen (scenes, facts, perceptions)
 * are placed by the beats they name; a scraper's op whose beat
 * is gone is dropped, since that beat will be read again, while anyone else's becomes a [Check.Detached] rather
 * than vanish. Corrections then apply in log order, so the latest word on a target wins. Last, the ledger works
 * out who saw what was visible, from who shared a scene with whom.
 */
public object LedgerFold {

    /**
     * @param beats the story's beats, oldest first: they decide every point's order.
     * @param you the protagonist, present in every scene.
     */
    public fun fold(ops: List<LedgerOp>, beats: List<BeatId>, you: CharacterId): Ledger =
        Folding(withdrawn(ops), beats, you).ledger()

    /** The id of the perception the ledger derives when [who] sees visible [fact]; an Unperceive may name it. */
    public fun sawId(fact: FactId, who: CharacterId): PerceptionId = PerceptionId("saw:${fact.value}:${who.value}")

    /** [ops] without the withdrawals, and without the corrections they withdraw. */
    private fun withdrawn(ops: List<LedgerOp>): List<LedgerOp> {
        val withdrawals = ops.filterIsInstance<LedgerOp.Withdraw>()
        if (withdrawals.isEmpty()) return ops
        val corrections = ops.filter { it.isCorrection && it !is LedgerOp.Withdraw }.mapTo(HashSet(), LedgerOp::id)
        val gone = withdrawals.mapNotNullTo(HashSet()) { it.op.takeIf(corrections::contains) }
        return ops.filterNot { it is LedgerOp.Withdraw || it.id in gone }
    }
}

private class Folding(private val ops: List<LedgerOp>, beats: List<BeatId>, private val you: CharacterId) {

    private val orderOf: Map<BeatId, Int> = beats.withIndex().associate { (index, beat) -> beat to index + 1 }
    private val scenes: Map<BeatId, LedgerOp.Scene> = ops.filterIsInstance<LedgerOp.Scene>()
        .filter { it.beat in orderOf }
        .associateBy { it.beat }
    private val points: List<Point> = buildList {
        add(Point(Moment.Start, 0, null))
        beats.forEach { beat ->
            val time = scenes[beat]?.time ?: last().time
            add(Point(Moment.At(beat), size, time))
        }
    }
    private val presence: Map<Int, Set<CharacterId>> =
        scenes.values.associate { orderOf.getValue(it.beat) to it.present - you }

    private val detached = mutableListOf<LedgerOp>()
    private val facts = LinkedHashMap<FactId, Pair<Fact, Source>>()
    private val explicit = LinkedHashMap<PerceptionId, Pair<Perception, Source>>()
    private val unperceived = HashSet<PerceptionId>()
    private val confirmed = HashSet<PerceptionId>()
    private val met = LinkedHashMap<CharacterId, Newcomer>()
    private val pins = LinkedHashMap<Pair<FactId, CharacterId>, Boolean>()
    private val dismissed: Set<OpId> = ops.filterIsInstance<LedgerOp.Dismiss>().mapTo(HashSet(), LedgerOp.Dismiss::op)

    fun ledger(): Ledger {
        ops.forEach(::happen)
        ops.filter { it.isCorrection }.forEach(::correct)
        val entries = entries()
        val byId = entries.associateBy { it.id }
        val derived = derivedPerceptions(entries)
        val perceptions = explicitPerceptions(byId) + derived.filterNot { it.id in unperceived }
        val known = explicit.keys + derived.map { it.id }
        ops.filterIsInstance<LedgerOp.Unperceive>().filterNot { it.perception in known }.forEach(::detach)
        val checks = perceptions
            .filter { it.certainty == Certainty.Unsure && it.source is Source.Scraper }
            .mapNotNull { learned -> byId[learned.fact]?.let { Check.Unsure(learned, it) } } +
            detached.filterNot { it.id in dismissed }.map(Check::Detached)
        val newcomers = met.values.sortedBy { it.at }
        val pinned = pins.filter { (key, on) -> on && key.first in byId }.keys
            .groupBy({ it.second }, { it.first })
            .mapValues { (_, facts) -> facts.toSet() }
        return Ledger(you, points, entries, perceptions, presence, newcomers, checks, pinned)
    }

    private fun point(moment: Moment): Point? = when (moment) {
        Moment.Start -> points.first()
        is Moment.At -> orderOf[moment.beat]?.let(points::get)
    }

    /** The point of a moment already known to be in the story. */
    private fun placed(moment: Moment): Point = checkNotNull(point(moment)) { "$moment was checked on the way in" }

    /** A scraper's op from a beat that is gone is dropped; anyone else's is kept for the player to see. */
    private fun misplaced(op: LedgerOp) {
        if (op.source !is Source.Scraper) detached += op
    }

    private fun happen(op: LedgerOp) {
        when (op) {
            is LedgerOp.Scene -> if (op.beat !in orderOf) misplaced(op)
            is LedgerOp.Establish -> when {
                point(op.fact.since) == null -> misplaced(op)
                else -> facts[op.fact.id] = op.fact to op.source
            }
            is LedgerOp.Perceive -> when {
                point(op.perception.at) == null -> misplaced(op)
                else -> explicit[op.perception.id] = op.perception to op.source
            }
            is LedgerOp.Meet -> when (val at = point(Moment.At(op.beat))) {
                null -> misplaced(op)
                // Met once, at the earliest beat that brings them in, however the reads were ordered.
                else -> met.merge(op.person, Newcomer(op.person, op.name, op.role, at, op.source)) { old, new ->
                    if (new.at < old.at) new else old
                }
            }
            else -> Unit
        }
    }

    private fun correct(op: LedgerOp) {
        when (op) {
            is LedgerOp.Amend -> amend(op)
            is LedgerOp.Redate -> {
                val (fact, source) = facts[op.fact] ?: return detach(op)
                if (point(op.since) == null) return detach(op)
                facts[op.fact] = fact.copy(since = op.since) to source
            }
            is LedgerOp.Retract -> if (facts.remove(op.fact) == null) detach(op)
            is LedgerOp.Unperceive -> unperceived += op.perception
            is LedgerOp.Confirm -> if (op.perception in explicit) confirmed += op.perception else detach(op)
            // A pin of a fact that is gone pins nothing, and asks nothing of the player: the story is as it was.
            is LedgerOp.Pin -> pins[op.fact to op.who] = op.pinned
            // A dismissal is read up front, and one naming an op that never lost its place does nothing.
            // Withdrawals were folded away before anything else was read.
            is LedgerOp.Scene, is LedgerOp.Establish, is LedgerOp.Perceive, is LedgerOp.Meet, is LedgerOp.Dismiss,
            is LedgerOp.Withdraw,
            -> Unit
        }
    }

    private fun amend(op: LedgerOp.Amend) {
        val (fact, source) = facts[op.fact] ?: return detach(op)
        val label = op.property?.takeIf(String::isNotBlank)
        if (op.text.isBlank() || (label != null && fact.about.isEmpty())) return detach(op)
        facts[op.fact] = fact.copy(text = op.text, property = label) to source
    }

    private fun detach(op: LedgerOp) {
        detached += op
    }

    /** Each fact placed, with the earliest later fact that replaced it. A retracted fact replaces nothing. */
    private fun entries(): List<Entry> {
        val placed = facts.mapValues { (_, value) -> placed(value.first.since) }
        val successor = HashMap<FactId, FactId>()
        facts.values.map { it.first }
            .sortedBy { placed.getValue(it.id) }
            .forEach { fact ->
                val replaced = fact.replaces?.takeIf { it in facts } ?: return@forEach
                successor.putIfAbsent(replaced, fact.id)
            }
        return facts.values.map { (fact, source) ->
            val next = successor[fact.id]
            Entry(fact, placed.getValue(fact.id), next, next?.let(placed::get), source)
        }
    }

    private fun explicitPerceptions(byId: Map<FactId, Entry>): List<Learned> =
        explicit.values.mapNotNull { (perception, source) ->
            if (perception.id in unperceived || perception.fact !in byId) return@mapNotNull null
            val certainty = if (perception.id in confirmed) Certainty.Sure else perception.certainty
            Learned(
                id = perception.id,
                fact = perception.fact,
                who = perception.who,
                at = placed(perception.at),
                how = perception.how,
                certainty = certainty,
                source = source,
            )
        }

    /**
     * Who saw each visible fact: its owners from the moment it holds, everyone else at the first scene they
     * share with an owner while it holds.
     */
    private fun derivedPerceptions(entries: List<Entry>): List<Learned> = entries
        .filter { it.fact.audience == Audience.Visible }
        .flatMap { entry ->
            val seen = LinkedHashMap<CharacterId, Point>()
            entry.fact.about.forEach { seen[it] = entry.since }
            points.filter(entry::holdsAt).forEach { at ->
                val here = presence[at.order].orEmpty() + you
                if (entry.fact.about.any { it in here }) here.forEach { seen.putIfAbsent(it, at) }
            }
            seen.map { (who, at) ->
                Learned(LedgerFold.sawId(entry.id, who), entry.id, who, at, How.Saw, Certainty.Sure, source = null)
            }
        }
}
