package dev.opendungeon.domain.ledger.testing

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Ledger logs in a map, kept the way the app database keeps them: in the order written, and what a scraper
 * read of a beat goes with that beat. [fail] makes that many of the next writes fail with [StorageError.Full].
 */
public class InMemoryLedgers(initial: Map<StoryId, List<LedgerOp>> = emptyMap()) : LedgerRepository {

    private val logs = MutableStateFlow(initial)

    public var fail: Int = 0

    /** Every write, in order, as "append salt: 3", "reread salt b2: 4" or "forget salt: b2". */
    public val writes: MutableList<String> = mutableListOf()

    /** [story]'s log as stored. */
    public fun stored(story: StoryId): List<LedgerOp> = logs.value[story].orEmpty()

    override fun log(story: StoryId): Flow<List<LedgerOp>> = logs.map { it[story].orEmpty() }.distinctUntilChanged()

    override suspend fun append(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> =
        write(story, "append ${story.value}: ${ops.size}") { it + ops }

    override suspend fun reread(story: StoryId, beat: BeatId, ops: List<LedgerOp>): Outcome<Unit, StorageError> =
        write(story, "reread ${story.value} ${beat.value}: ${ops.size}") { log ->
            log.filterNot { it.readFrom(setOf(beat)) } + ops
        }

    override suspend fun replace(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> =
        write(story, "replace ${story.value}: ${ops.size}") { ops }

    override suspend fun forget(story: StoryId, beats: Set<BeatId>): Outcome<Unit, StorageError> =
        write(story, "forget ${story.value}: ${beats.map { it.value }.sorted().joinToString()}") { log ->
            log.filterNot { it.readFrom(beats) }
        }

    private fun write(
        story: StoryId,
        what: String,
        change: (List<LedgerOp>) -> List<LedgerOp>,
    ): Outcome<Unit, StorageError> {
        if (fail > 0) {
            fail--
            return Outcome.Failure(StorageError.Full)
        }
        writes += what
        logs.value += story to change(logs.value[story].orEmpty())
        return Outcome.Success(Unit)
    }

    private fun LedgerOp.readFrom(beats: Set<BeatId>): Boolean = (source as? Source.Scraper)?.beat in beats
}
