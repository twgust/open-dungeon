package dev.opendungeon.tools.continuity.ledger

import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.TurnId
import kotlinx.serialization.Serializable

/**
 * The story's facts as a context engine keeps them: each one dated, with who knows it, and replaced rather
 * than deleted when the story moves on. Knowledge layers read it, and only it, so a ledger written by hand
 * ([OracleLedger]) and one a model scrapes turn by turn are shown to readers the same way.
 *
 * It holds the story as of one moment: nothing in it was established, told or replaced later than that.
 */
internal class Ledger(val entries: List<LedgerEntry>) {

    private val byId: Map<EntryId, LedgerEntry> = entries.associateBy { it.id }

    init {
        require(byId.size == entries.size) { "Each entry has its own id" }
        entries.forEach { entry ->
            entry.replacedBy?.let {
                require(it in byId) { "${entry.id} is replaced by $it, which is not in the ledger" }
            }
        }
    }

    fun entry(id: EntryId): LedgerEntry? = byId[id]

    /** Whether [who] knows [entry]. The protagonist knows everything, so is never asked about. */
    fun knows(who: CastId, entry: LedgerEntry): Boolean =
        entry.public || who in entry.knownBy || entry.toldTo.any { it.who == who }

    /**
     * When [entry] stopped holding, as far as [who] knows: the moment its successor began, if [who] knows
     * the successor; `null` while it holds for them. `null` [who] is the narrator, who knows every change.
     */
    fun endFor(who: CastId?, entry: LedgerEntry): Moment? {
        val successor = entry.replacedBy?.let(byId::getValue) ?: return null
        return successor.since.takeIf { who == null || knows(who, successor) }
    }

    /** The entries that hold now: none has replaced them. */
    val current: List<LedgerEntry> get() = entries.filter { it.replacedBy == null }

    companion object {
        val Empty: Ledger = Ledger(emptyList())
    }
}

@JvmInline
@Serializable
internal value class EntryId(val value: String) {
    override fun toString(): String = value
}

/** A point in the story: the turn, its place in story order, and how a reader is told when it was. */
@Serializable
internal data class Moment(val index: Int, val turn: TurnId, val label: String)

/**
 * One fact in a [Ledger].
 *
 * @property knownBy who besides the protagonist learned it at [since].
 * @property toldTo who learned it later, and when.
 * @property replacedBy the entry that replaced it, from whose start it no longer holds.
 */
@Serializable
internal data class LedgerEntry(
    val id: EntryId,
    val text: String,
    val since: Moment,
    val public: Boolean = false,
    val knownBy: Set<CastId> = emptySet(),
    val toldTo: List<LedgerTelling> = emptyList(),
    val replacedBy: EntryId? = null,
)

@Serializable
internal data class LedgerTelling(val who: CastId, val at: Moment)
