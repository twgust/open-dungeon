package dev.opendungeon.data.story

import dev.opendungeon.core.database.orWhenUnreadable
import dev.opendungeon.core.database.play.BeatEntity
import dev.opendungeon.core.database.play.PassageEdit
import dev.opendungeon.core.database.play.PassageEntity
import dev.opendungeon.core.database.play.StoryDao
import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.map
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.opendungeon.domain.story.StorySummary
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * Keeps stories in the app database.
 *
 * A save writes only the beats that changed since this repository last wrote or read the story, so typing
 * into a long story never rewrites it whole. What was written is remembered per story; when it is not
 * known, after a failure or in a new process, the beats are written whole once.
 */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
@Suppress("TooManyFunctions") // The verbs of StoryRepository, each one query or transaction.
public class DefaultStoryRepository(private val dao: StoryDao, private val clock: Clock) : StoryRepository {

    private val lock = Mutex()

    /** The beats as stored, by story, as far as this repository knows. Guarded by [lock]. */
    private val written = HashMap<StoryId, List<BeatEntity>>()

    override val stories: Flow<List<StorySummary>> = dao.listings()
        .map { rows -> rows.map { it.toSummary() } }
        .orWhenUnreadable(emptyList())
        .distinctUntilChanged()

    override fun observe(id: StoryId): Flow<Story?> = dao.observe(id.value)
        .map { it?.toDomain() }
        .orWhenUnreadable(null)
        .distinctUntilChanged()

    override suspend fun story(id: StoryId): Outcome<Story?, StorageError> = lock.withLock {
        roomStorage {
            val stored = dao.get(id.value)
            stored?.toDomain()?.also { written[id] = it.beatEntities() }
        }
    }

    override suspend fun begin(story: Story, from: DraftId): Outcome<Unit, StorageError> = lock.withLock {
        val stored = story.toStored(updatedAt = now())
        roomStorage { dao.begin(stored, draftId = from.value) }
            .also { if (it is Outcome.Success) written[story.id] = stored.beats }
    }

    override suspend fun bring(story: Story, playedAt: Instant): Outcome<Boolean, StorageError> = lock.withLock {
        val stored = story.toStored(updatedAt = playedAt.toEpochMilliseconds())
        roomStorage { dao.bring(stored) }.also {
            if (it is Outcome.Success &&
                it.value
            ) {
                written[story.id] = stored.beats
            }
        }
    }

    override suspend fun overwrite(story: Story, playedAt: Instant): Outcome<Unit, StorageError> = lock.withLock {
        val stored = story.toStored(updatedAt = playedAt.toEpochMilliseconds())
        roomStorage { dao.overwrite(stored) }.also { if (it is Outcome.Success) written[story.id] = stored.beats }
    }

    override suspend fun save(story: Story): Outcome<Unit, StorageError> = lock.withLock {
        val row = story.toProgress(updatedAt = now())
        val beats = story.beatEntities()
        val before = written.remove(story.id)
        val saved = roomStorage {
            if (before == null) {
                dao.replace(row, beats)
            } else {
                val ids = beats.mapTo(HashSet(), BeatEntity::id)
                dao.update(
                    story = row,
                    changed = beats - before.toSet(),
                    removed = before.map(BeatEntity::id).filterNot(ids::contains),
                )
            }
        }
        // Remembered only once stored: after a failure, the next save writes every beat.
        if (saved is Outcome.Success) written[story.id] = beats
        saved
    }

    override suspend fun updateCard(story: StoryId, card: Character): Outcome<Unit, StorageError> =
        roomStorage { dao.editCharacter(story.value, card.id.value) { it.withCard(card) } }.map {}

    override suspend fun addPerson(story: StoryId, card: Character): Outcome<Unit, StorageError> = roomStorage {
        dao.addCharacter(story.value, StorySlot.CAST, card.id.value) { position ->
            card.newcomerEntity(story, position)
        }
    }.map {}

    override suspend fun putLore(story: StoryId, card: LoreCard, before: LoreId?): Outcome<Unit, StorageError> =
        roomStorage {
            dao.putLore(story.value, card.id.value, before?.value) { position -> card.toEntity(story, position) }
        }

    override suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError> =
        roomStorage { dao.removeLore(story.value, lore.value) }

    override suspend fun rename(id: StoryId, title: String): Outcome<Unit, StorageError> =
        roomStorage { dao.rename(id.value, title) }

    override suspend fun nameIfUntitled(id: StoryId, title: String): Outcome<Unit, StorageError> =
        roomStorage { dao.nameIfUntitled(id.value, title) }

    override suspend fun editChronicle(
        story: StoryId,
        put: List<Passage>,
        remove: List<PassageId>,
        expected: List<Passage>,
    ): Outcome<Boolean, StorageError> = roomStorage {
        // Decided by the chronicle's own rules, on the passages as stored when it is written.
        dao.editChronicle(story.value) { stored ->
            Chronicle(stored.mapNotNull(PassageEntity::toPassage)).edited(put, remove, expected)?.let {
                PassageEdit(put = put.map { it.toEntity(story) }, remove = remove.map(PassageId::value))
            }
        }
    }

    override suspend fun setModel(id: StoryId, model: ModelId?): Outcome<Unit, StorageError> =
        roomStorage { dao.setModel(id.value, model?.value) }

    override suspend fun trash(id: StoryId): Outcome<Unit, StorageError> = lock.withLock {
        roomStorage { dao.trash(id.value, at = now()) }
    }

    override suspend fun restore(id: StoryId): Outcome<Unit, StorageError> = lock.withLock {
        roomStorage { dao.restore(id.value) }
    }

    override suspend fun emptyTrash(): Outcome<Unit, StorageError> = lock.withLock {
        // What this repository wrote of a removed story is forgotten: a story can only be read again by id.
        roomStorage { dao.emptyTrash() }.also { if (it is Outcome.Success) written.clear() }
    }

    private fun now(): Long = clock.now().toEpochMilliseconds()
}
