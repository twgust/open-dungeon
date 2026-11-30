package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId

/**
 * One entry in a story's ledger log. The log is append-only: the ledger is folded from it, and nothing that
 * reads a character ever writes a fact directly.
 *
 * The first four ops are things that happen in the story. The rest are corrections: they change the record of
 * what happened without happening in the story themselves, so they carry no moment of their own. A pin is one too:
 * it changes what someone keeps in mind, never what happened.
 */
public sealed interface LedgerOp {
    public val id: OpId
    public val source: Source

    /**
     * Who besides the protagonist was in the scene of [beat], and when it happened. One per beat read. [read]
     * names the words a scraper read, so a beat written again since is known to need reading again.
     */
    public data class Scene(
        override val id: OpId,
        override val source: Source,
        val beat: BeatId,
        val time: StoryTime?,
        val present: Set<CharacterId>,
        val read: String? = null,
    ) : LedgerOp

    public data class Establish(override val id: OpId, override val source: Source, val fact: Fact) : LedgerOp

    /**
     * Someone the setup did not cast comes into the story at [beat]: [person] is who later ops name them by. They
     * are among the story's people from then on, until the player writes their card, which keeps them for good.
     */
    public data class Meet(
        override val id: OpId,
        override val source: Source,
        val beat: BeatId,
        val person: CharacterId,
        val name: String?,
        val role: String?,
    ) : LedgerOp {
        init {
            require(!name.isNullOrBlank() || !role.isNullOrBlank()) { "Someone met has a name or a role" }
        }
    }

    public data class Perceive(override val id: OpId, override val source: Source, val perception: Perception) :
        LedgerOp

    /** The fact was always worded so: a property's [property] label and [text]. */
    public data class Amend(
        override val id: OpId,
        override val source: Source,
        val fact: FactId,
        val text: String,
        val property: String?,
    ) : LedgerOp

    /** The fact always held from [since]. */
    public data class Redate(override val id: OpId, override val source: Source, val fact: FactId, val since: Moment) :
        LedgerOp

    /** The fact was never so. Whatever it replaced holds again. */
    public data class Retract(override val id: OpId, override val source: Source, val fact: FactId) : LedgerOp

    /** That one perception never happened. A later, real telling still stands. */
    public data class Unperceive(override val id: OpId, override val source: Source, val perception: PerceptionId) :
        LedgerOp

    /** An unsure perception is sure. */
    public data class Confirm(override val id: OpId, override val source: Source, val perception: PerceptionId) :
        LedgerOp

    /**
     * The player has seen that [op] lost its place and lets it go: it stops waiting to be checked. The op itself
     * stays in the log and still does nothing, so a dismissal changes no part of the story.
     */
    public data class Dismiss(override val id: OpId, override val source: Source, val op: OpId) : LedgerOp

    /**
     * [who] has [fact] always in mind, or no longer when not [pinned]: it goes into everything they are given to
     * speak from, whatever else is left out for room. It changes nothing in the story; the latest pin of a fact
     * for someone wins.
     */
    public data class Pin(
        override val id: OpId,
        override val source: Source,
        val fact: FactId,
        val who: CharacterId,
        val pinned: Boolean,
    ) : LedgerOp

    /**
     * A correction, [op], is taken back as if it had never been written: a fact said never
     * to be so holds again, a perception said never to have happened is back. It is how a removal is undone without
     * ever taking an op out of the log, so every device that holds the log folds the same story from it.
     *
     * Only a correction can be withdrawn; one naming anything else, a withdrawal included, does nothing.
     */
    public data class Withdraw(override val id: OpId, override val source: Source, val op: OpId) : LedgerOp
}

/** Who wrote an op. For the same target, a later op from the player or the assistant wins. */
public sealed interface Source {
    /** Story creation: how things stood when the story began. */
    public data object Creation : Source

    /** The model that reads each beat after it is written. Its ops go when [beat] is written again. */
    public data class Scraper(val beat: BeatId) : Source

    public data object Player : Source

    public data object Assistant : Source
}

/** Whether [this] changes the record rather than adding to the story. */
public val LedgerOp.isCorrection: Boolean
    get() = when (this) {
        is LedgerOp.Scene, is LedgerOp.Establish, is LedgerOp.Perceive, is LedgerOp.Meet -> false
        is LedgerOp.Amend, is LedgerOp.Redate, is LedgerOp.Retract, is LedgerOp.Unperceive, is LedgerOp.Confirm,
        is LedgerOp.Dismiss, is LedgerOp.Withdraw, is LedgerOp.Pin,
        -> true
    }
