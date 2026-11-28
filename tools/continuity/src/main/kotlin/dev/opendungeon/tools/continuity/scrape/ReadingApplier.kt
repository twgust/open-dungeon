package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.ledger.LedgerTelling
import dev.opendungeon.tools.continuity.ledger.Moment
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn

/**
 * Applies a scraper's [TurnReading] to the ledger, checking each part against the turn it read. What does
 * not hold up is left out and listed, never guessed at: a thought that is not in the player's line, a
 * sentence the narration does not have, an id that names no one or no fact.
 */
internal class ReadingApplier(private val cast: Set<CastId>, private val protagonist: CastId) {

    /** The outcome of one turn: the ledger after it, the turn as the scraper perceived it, and the step's record. */
    data class Applied(val ledger: Ledger, val perceived: ScriptedTurn, val step: ScrapeStep)

    /**
     * Applies [reading] of [turn], the [index]th turn, to [ledger]. [base] carries what the step already knows,
     * such as its prompt size; [lastTime] is the scene's time before this turn.
     */
    fun apply(
        ledger: Ledger,
        turn: ScriptedTurn,
        index: Int,
        reading: TurnReading,
        lastTime: String?,
        base: ScrapeStep,
    ): Applied {
        val application = Application(ledger)
        val time = reading.time.trim().ifEmpty { null } ?: lastTime
        val moment = Moment(index, turn.id, time ?: "turn ${index + 1}")
        val present = application.castOf(reading.present, "present")
        val thoughts = application.thoughts(reading.thoughts, turn.player.orEmpty())
        val asides = application.asides(reading.asides, turn.narrationText)
        reading.record.forEach { application.record(it, moment) }
        reading.tell.forEach { application.tell(it, moment) }

        val perceived = turn.copy(
            thoughts = thoughts,
            narration = passages(turn.narrationText, asides),
            present = present,
            time = time,
        )
        val step = base.copy(
            time = time,
            present = present,
            thoughts = thoughts,
            asides = asides,
            recorded = application.recorded,
            replaced = application.replaced,
            told = application.told,
            rejected = application.rejected,
        )
        return Applied(Ledger(application.entries.values.toList()), perceived, step)
    }

    /** One reading being applied: the ledger as it changes, and the record of what changed. */
    private inner class Application(ledger: Ledger) {
        val entries: MutableMap<EntryId, LedgerEntry> = ledger.entries.associateByTo(LinkedHashMap()) { it.id }
        val recorded = mutableListOf<EntryId>()
        val replaced = mutableListOf<Replacement>()
        val told = mutableListOf<Told>()
        val rejected = mutableListOf<String>()

        /** Facts recorded in this reading, by the key the scraper gave them, so a tell can name them. */
        private val keys = mutableMapOf<String, EntryId>()

        fun castOf(ids: List<String>, what: String): Set<CastId> = ids.mapNotNullTo(LinkedHashSet()) { raw ->
            when (val id = CastId(raw.trim())) {
                in cast -> id
                // The player's character knows everything already; naming them changes nothing.
                protagonist -> null
                else -> null.also { rejected += "$what: no one has the id '$raw'" }
            }
        }

        /** The thoughts that are really in [line], each as [line] spells it. */
        fun thoughts(thoughts: List<String>, line: String): List<String> = thoughts.mapNotNull { thought ->
            TextMatch.locate(line, thought)?.let { line.substring(it) }
                ?: null.also { rejected += "thought not in the player's line: \"$thought\"" }
        }

        /**
         * The asides the sentence numbers name, in story order, each run of neighbouring sentences its own
         * passage; a sentence already claimed by an earlier aside is left out.
         */
        fun asides(asides: List<AsideReading>, narration: String): List<SeenAside> {
            val sentences = Sentences(narration)
            val claimed = mutableSetOf<Int>()
            return asides.flatMap { aside ->
                val outside = aside.sentences.filterNot { it in 1..sentences.count }
                if (outside.isNotEmpty()) rejected += "aside: the story has no sentence ${outside.joinToString()}"
                val taken = aside.sentences.filter { it in claimed }
                if (taken.isNotEmpty()) {
                    rejected +=
                        "aside: sentence ${taken.joinToString()} is in another aside already"
                }
                val fresh = aside.sentences.filter { it in 1..sentences.count && claimed.add(it) }
                val who = castOf(aside.perceivedBy, "aside")
                sentences.passages(fresh).map { range -> range.first to SeenAside(narration.substring(range), who) }
            }.sortedBy { it.first }.map { it.second }
        }

        fun record(record: RecordReading, moment: Moment) {
            val text = record.text.trim()
            if (text.isEmpty()) {
                rejected += "record ${record.key}: no text"
                return
            }
            val twin = entries.values.firstOrNull { it.replacedBy == null && it.text.equals(text, ignoreCase = true) }
            if (twin != null) {
                rejected += "record ${record.key}: the ledger holds it already as ${twin.id.value}"
                if (record.key.isNotBlank()) keys[record.key.trim()] = twin.id
                return
            }
            val id = EntryId("f${entries.size + 1}")
            if (record.key.isNotBlank()) keys[record.key.trim()] = id
            val knownBy = castOf(record.knownBy, "record ${record.key}")
            entries[id] = LedgerEntry(
                id = id,
                text = text,
                since = moment,
                public = record.public,
                knownBy = if (record.public) emptySet() else knownBy,
            )
            recorded += id
            record.replaces.trim().removeSurrounding("[", "]").takeIf {
                it.isNotEmpty()
            }?.let { replace(it, id, record.key) }
        }

        private fun replace(old: String, new: EntryId, key: String) {
            val target = entries[EntryId(old)]
            when {
                target == null || target.id == new ->
                    rejected +=
                        "record $key: replaces '$old', which is not in the ledger"
                target.replacedBy != null ->
                    rejected += "record $key: replaces $old, which ${target.replacedBy} already replaced"
                else -> {
                    entries[target.id] = target.copy(replacedBy = new)
                    replaced += Replacement(target.id, new)
                }
            }
        }

        fun tell(tell: TellReading, moment: Moment) {
            val raw = tell.fact.trim().removeSurrounding("[", "]")
            val id = keys[raw] ?: EntryId(raw)
            val entry = entries[id] ?: return run { rejected += "tell: no fact '${tell.fact}'" }
            val learners = castOf(tell.to, "tell ${tell.fact}").filterNot { who ->
                entry.public || who in entry.knownBy || entry.toldTo.any { it.who == who }
            }
            if (learners.isEmpty()) return
            entries[id] = entry.copy(toldTo = entry.toldTo + learners.map { LedgerTelling(it, moment) })
            told += Told(id, learners.toSet())
        }
    }

    /** [narration] cut into passages: each aside private to its perceivers, the rest open to everyone present. */
    private fun passages(narration: String, asides: List<SeenAside>): List<Passage> {
        val passages = mutableListOf<Passage>()
        var at = 0
        for (aside in asides) {
            val from = narration.indexOf(aside.text, at)
            narration.substring(at, from).trim().takeIf { it.isNotEmpty() }?.let { passages += Passage(it) }
            passages += Passage(aside.text, perceivedBy = aside.perceivedBy)
            at = from + aside.text.length
        }
        narration.substring(at).trim().takeIf { it.isNotEmpty() }?.let { passages += Passage(it) }
        return passages.ifEmpty { listOf(Passage(narration)) }
    }
}
