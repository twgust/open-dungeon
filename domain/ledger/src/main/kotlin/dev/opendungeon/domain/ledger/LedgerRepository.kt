package dev.opendungeon.domain.ledger

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow

/**
 * Where each story's ledger log lives. The log is append-only, with one exception: what the scraper read in a
 * beat goes when that beat is written again or taken back, since it described words that are gone.
 *
 * Storage failures come back as [StorageError]; nothing here throws them.
 */
public interface LedgerRepository {
    /** [story]'s log, oldest first, following every change. A log that cannot be read is followed as empty. */
    public fun log(story: StoryId): Flow<List<LedgerOp>>

    /** Adds [ops] at the end of [story]'s log, all or none. */
    public suspend fun append(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError>

    /** Puts [ops] in place of what the scraper read in [beat], in one go, so the ledger never shows both or neither. */
    public suspend fun reread(story: StoryId, beat: BeatId, ops: List<LedgerOp>): Outcome<Unit, StorageError>

    /** Puts [ops] in place of [story]'s whole log, in one go: for a story brought whole from elsewhere. */
    public suspend fun replace(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError>

    /** Drops what the scraper read in [beats]: they were taken back or are being written again. */
    public suspend fun forget(story: StoryId, beats: Set<BeatId>): Outcome<Unit, StorageError>
}
