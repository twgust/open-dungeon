package dev.opendungeon.core.database.story

import androidx.room.Embedded
import androidx.room.Relation

/** A draft row read together with its people and lore cards. */
public data class StoredDraft(
    @Embedded val draft: StoryDraftEntity,
    @Relation(parentColumn = "id", entityColumn = "draft_id")
    val characters: List<DraftCharacterEntity>,
    @Relation(parentColumn = "id", entityColumn = "draft_id")
    val lore: List<DraftLoreEntity>,
)
