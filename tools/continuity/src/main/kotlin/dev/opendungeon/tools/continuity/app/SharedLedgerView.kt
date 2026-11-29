package dev.opendungeon.tools.continuity.app

import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Point
import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.ledger.LedgerTelling
import dev.opendungeon.tools.continuity.ledger.Moment
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.domain.ledger.Ledger as SharedLedger
import dev.opendungeon.domain.ledger.Moment as SharedMoment

/**
 * The shared ledger as the harness's knowledge layers read it. Each fact keeps its id and words; who learned
 * it when it began are its first knowers and anyone later was told. Only sure perceptions count, as in play,
 * where an unsure one waits for the player to check it.
 */
internal object SharedLedgerView {

    fun of(script: StoryScript, shared: SharedLedger): Ledger {
        val you = shared.you
        val names = (listOf(script.scenario.protagonist) + script.scenario.cast).associate { it.id.value to it.name }
        val entries = shared.entries.map { entry ->
            val learned = shared.perceptions(entry.id)
                .filter { it.certainty == Certainty.Sure && it.who != you }
            val (first, later) = learned.partition { it.at <= entry.since }
            LedgerEntry(
                id = EntryId(entry.id.value),
                // A property is a bare value in the ledger; a reader needs to be told whose, and which.
                text = entry.fact.property?.let { label ->
                    val whose = entry.fact.about.joinToString(" and ") { names[it.value] ?: it.value }
                    "$whose, $label: ${entry.fact.text}"
                } ?: entry.fact.text,
                since = moment(script, entry.since),
                public = entry.fact.audience == Audience.Public,
                knownBy = first.mapTo(LinkedHashSet()) { CastId(it.who.value) },
                toldTo = later.distinctBy { it.who }.map { LedgerTelling(CastId(it.who.value), moment(script, it.at)) },
                replacedBy = entry.replacedBy?.let { EntryId(it.value) },
            )
        }
        return Ledger(entries)
    }

    /** Who besides the protagonist the ledger puts in the scene of the turn at [index]; nobody before the first. */
    fun presentAt(script: StoryScript, shared: SharedLedger, index: Int): Set<CastId> {
        val turn = script.scenario.turns.getOrNull(index) ?: return emptySet()
        val point = shared.point(SharedMoment.At(script.narrationOf(turn.id))) ?: return emptySet()
        return shared.present(point).mapTo(LinkedHashSet()) { CastId(it.value) }
    }

    /** A point as a harness moment: its turn, the turn's place, and the story's time for it. How it began is the first turn. */
    private fun moment(script: StoryScript, point: Point): Moment {
        val turns = script.scenario.turns
        val turn = (point.moment as? SharedMoment.At)?.let { script.turnOf(it.beat) } ?: turns.first().id
        val index = turns.indexOfFirst { it.id == turn }
        return Moment(index, turn, point.time?.label ?: turns[index].time ?: "turn ${index + 1}")
    }
}
