package dev.opendungeon.data.story

import dev.opendungeon.core.database.orWhenUnreadable
import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.database.story.StoryDraftDao
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryDraftRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Keeps drafts in the app database. */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryDraftRepository(private val dao: StoryDraftDao) : StoryDraftRepository {

    override suspend fun openDraft(): Outcome<StoryDraft?, StorageError> = roomStorage { dao.first()?.toDomain() }

    override suspend fun draft(id: DraftId): Outcome<StoryDraft?, StorageError> = roomStorage {
        dao.get(id.value)?.toDomain()
    }

    override suspend fun save(draft: StoryDraft): Outcome<Unit, StorageError> = roomStorage {
        dao.replaceAll(draft.toStored())
    }

    override suspend fun discard(id: DraftId): Outcome<Unit, StorageError> = roomStorage { dao.delete(id.value) }
}
