package dev.opendungeon.data.ledger

import dev.opendungeon.core.database.ledger.LedgerDao
import dev.opendungeon.core.database.ledger.LedgerOpEntity
import dev.opendungeon.core.database.orWhenUnreadable
import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Keeps each story's ledger log in the app database, one row per op in the order written. An op that can no
 * longer be read is skipped, so one bad row never hides a whole story's ledger.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultLedgerRepository(private val dao: LedgerDao) : LedgerRepository {

    override fun log(story: StoryId): Flow<List<LedgerOp>> = dao.log(story.value)
        .map { rows -> rows.mapNotNull { LedgerOpJson.decode(it.id, it.body) } }
        .orWhenUnreadable(emptyList())
        .distinctUntilChanged()

    override suspend fun append(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> =
        roomStorage { dao.append(ops.map { it.toEntity(story) }) }

    override suspend fun reread(story: StoryId, beat: BeatId, ops: List<LedgerOp>): Outcome<Unit, StorageError> {
        require(ops.all { it.source == Source.Scraper(beat) }) { "A reread holds only what was read in $beat" }
        return roomStorage { dao.reread(story.value, beat.value, ops.map { it.toEntity(story) }) }
    }

    override suspend fun replace(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> =
        roomStorage { dao.replace(story.value, ops.map { it.toEntity(story) }) }

    override suspend fun forget(story: StoryId, beats: Set<BeatId>): Outcome<Unit, StorageError> =
        roomStorage { dao.forgetAll(story.value, beats.mapTo(HashSet()) { it.value }) }

    private fun LedgerOp.toEntity(story: StoryId) = LedgerOpEntity(
        id = id.value,
        storyId = story.value,
        scrapedFrom = (source as? Source.Scraper)?.beat?.value,
        body = LedgerOpJson.encode(this),
    )
}
