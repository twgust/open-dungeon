package dev.opendungeon.core.database.play

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions") // One query per thing done to a story; Room needs each as its own function.
public interface StoryDao {

    /** A story in the trash is not read. */
    @Transaction
    @Query("SELECT * FROM story WHERE id = :id AND deleted_at IS NULL")
    public suspend fun get(id: String): StoredStory?

    /**
     * [get], again whenever the story, its people, its beats, its lore or its chronicle change; `null` while it is gone or
     * in the trash.
     */
    @Transaction
    @Query("SELECT * FROM story WHERE id = :id AND deleted_at IS NULL")
    public fun observe(id: String): Flow<StoredStory?>

    /** Stories in the trash are left out. Ties on the time are broken by id, so the order never flickers. */
    @Query(
        "SELECT id, title, updated_at FROM story WHERE deleted_at IS NULL ORDER BY updated_at DESC, id",
    )
    public fun listings(): Flow<List<StoryListing>>

    /**
     * Writes a new story whole and removes the draft it began from, in one transaction, so a reader never
     * sees the story half written, or both the story and its draft.
     */
    @Transaction
    public suspend fun begin(stored: StoredStory, draftId: String) {
        upsertStory(stored.story)
        insertCharacters(stored.characters)
        upsertLore(stored.lore)
        upsertBeats(stored.beats)
        deleteDraft(draftId)
    }

    /**
     * Writes [stored] whole, people, lore and beats, unless a story with its id is stored, in the trash or not, in one
     * transaction. Returns whether it was written.
     */
    @Transaction
    public suspend fun bring(stored: StoredStory): Boolean {
        if (exists(stored.story.id)) return false
        upsertStory(stored.story)
        insertCharacters(stored.characters)
        upsertLore(stored.lore)
        upsertBeats(stored.beats)
        upsertPassages(stored.passages)
        return true
    }

    /**
     * Writes [stored] whole in place of the story with its id, in the trash or not, in one transaction. Everything the
     * story held goes with its row.
     */
    @Transaction
    public suspend fun overwrite(stored: StoredStory) {
        deleteStory(stored.story.id)
        upsertStory(stored.story)
        insertCharacters(stored.characters)
        upsertLore(stored.lore)
        upsertBeats(stored.beats)
        upsertPassages(stored.passages)
    }

    @Query("DELETE FROM story WHERE id = :id")
    public suspend fun deleteStory(id: String)

    /**
     * Writes a story's row and only the beats that changed, in one transaction, leaving its people as they
     * are: [changed] are upserted and [removed] deleted by id, so a long story is never written whole again.
     */
    @Transaction
    public suspend fun update(story: StoryProgress, changed: List<BeatEntity>, removed: List<String>) {
        updateProgress(story)
        // One by one rather than `IN (…)`: older SQLite caps a statement at 999 arguments.
        removed.forEach { deleteBeat(it) }
        upsertBeats(changed)
    }

    /** Writes a story's row and all of its beats, replacing whatever beats it had, in one transaction. */
    @Transaction
    public suspend fun replace(story: StoryProgress, beats: List<BeatEntity>) {
        updateProgress(story)
        deleteBeats(story.id)
        upsertBeats(beats)
    }

    /** An upsert rather than a replace: a replace deletes the row first, and the cascade takes its children. */
    @Upsert
    public suspend fun upsertStory(story: StoryEntity)

    /**
     * Writes what changes in play, and only when the story is still stored: a story removed meanwhile is
     * not brought back, and its beats then fail their foreign key rather than be written without it.
     */
    @Update(entity = StoryEntity::class)
    public suspend fun updateProgress(progress: StoryProgress)

    /**
     * Changes a story's chronicle in one transaction: [put] upserted, [remove] deleted by id, and nothing at all unless
     * every passage in [expected] is still stored exactly as given and the story is still stored. Returns whether it
     * was changed.
     */
    @Transaction
    public suspend fun editChronicle(
        storyId: String,
        put: List<PassageEntity>,
        remove: List<String>,
        expected: List<PassageEntity>,
    ): Boolean {
        if (!exists(storyId)) return false
        if (expected.any { passage(storyId, it.id) != it }) return false
        // One by one rather than `IN (…)`: older SQLite caps a statement at 999 arguments.
        remove.forEach { deletePassage(storyId, it) }
        upsertPassages(put)
        return true
    }

    @Query("SELECT * FROM story_passage WHERE story_id = :storyId AND id = :id")
    public suspend fun passage(storyId: String, id: String): PassageEntity?

    @Upsert
    public suspend fun upsertPassages(passages: List<PassageEntity>)

    @Query("DELETE FROM story_passage WHERE story_id = :storyId AND id = :id")
    public suspend fun deletePassage(storyId: String, id: String)

    @Query("UPDATE story SET title = :title WHERE id = :id")
    public suspend fun rename(id: String, title: String)

    @Query("UPDATE story SET title = :title WHERE id = :id AND title IS NULL")
    public suspend fun nameIfUntitled(id: String, title: String)

    @Query("UPDATE story SET model_id = :model WHERE id = :id")
    public suspend fun setModel(id: String, model: String?)

    @Query("UPDATE story SET deleted_at = :at WHERE id = :id")
    public suspend fun trash(id: String, at: Long)

    @Query("UPDATE story SET deleted_at = NULL WHERE id = :id")
    public suspend fun restore(id: String)

    /** Their people, beats, lore and chronicles go with them, by the cascade. */
    @Query("DELETE FROM story WHERE deleted_at IS NOT NULL")
    public suspend fun emptyTrash()

    /**
     * Rewrites one person of a story with [edit], reading and writing in one transaction so a concurrent edit is
     * never lost. Returns whether they were there to edit.
     */
    @Transaction
    public suspend fun editCharacter(
        storyId: String,
        id: String,
        edit: (StoryCharacterEntity) -> StoryCharacterEntity,
    ): Boolean {
        val stored = character(storyId, id) ?: return false
        return updateCharacter(edit(stored)) > 0
    }

    /**
     * Adds one person at the end of [slot], in one transaction so two adds never take the same place. Returns whether
     * they were added: someone already stored with [person]'s id is left as they are.
     */
    @Transaction
    public suspend fun addCharacter(
        storyId: String,
        slot: String,
        id: String,
        person: (position: Int) -> StoryCharacterEntity,
    ): Boolean {
        if (character(storyId, id) != null) return false
        insertCharacters(listOf(person(nextPosition(storyId, slot))))
        return true
    }

    /**
     * Writes [card] in place of the lore card with its id, or adds it in the place of the card [before], which moves
     * down with those after it, or after the others when [before] is `null` or not stored. One transaction, so two
     * adds never take the same place. [card] is given its position. Nothing is written for a story no longer stored.
     */
    @Transaction
    public suspend fun putLore(
        storyId: String,
        id: String,
        before: String?,
        card: (position: Int) -> StoryLoreEntity,
    ) {
        if (!exists(storyId)) return
        val position = lore(storyId, id)?.position
            ?: before?.let { lore(storyId, it)?.position }?.also { shiftLore(storyId, from = it) }
            ?: nextLorePosition(storyId)
        upsertLore(listOf(card(position)))
    }

    @Query("UPDATE story_lore SET position = position + 1 WHERE story_id = :storyId AND position >= :from")
    public suspend fun shiftLore(storyId: String, from: Int)

    @Query("SELECT EXISTS(SELECT 1 FROM story WHERE id = :id)")
    public suspend fun exists(id: String): Boolean

    @Query("SELECT * FROM story_lore WHERE story_id = :storyId AND id = :id")
    public suspend fun lore(storyId: String, id: String): StoryLoreEntity?

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM story_lore WHERE story_id = :storyId")
    public suspend fun nextLorePosition(storyId: String): Int

    @Upsert
    public suspend fun upsertLore(cards: List<StoryLoreEntity>)

    @Query("DELETE FROM story_lore WHERE story_id = :storyId AND id = :id")
    public suspend fun removeLore(storyId: String, id: String)

    @Query("SELECT COALESCE(MAX(position) + 1, 0) FROM story_character WHERE story_id = :storyId AND slot = :slot")
    public suspend fun nextPosition(storyId: String, slot: String): Int

    @Query("SELECT * FROM story_character WHERE story_id = :storyId AND id = :id")
    public suspend fun character(storyId: String, id: String): StoryCharacterEntity?

    @Update
    public suspend fun updateCharacter(character: StoryCharacterEntity): Int

    @Insert
    public suspend fun insertCharacters(characters: List<StoryCharacterEntity>)

    @Upsert
    public suspend fun upsertBeats(beats: List<BeatEntity>)

    @Query("DELETE FROM story_beat WHERE id = :id")
    public suspend fun deleteBeat(id: String)

    @Query("DELETE FROM story_beat WHERE story_id = :storyId")
    public suspend fun deleteBeats(storyId: String)

    @Query("DELETE FROM story_draft WHERE id = :draftId")
    public suspend fun deleteDraft(draftId: String)
}
