package dev.opendungeon.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import dev.opendungeon.core.database.model.CatalogDao
import dev.opendungeon.core.database.model.CatalogFetchEntity
import dev.opendungeon.core.database.model.CatalogModelEntity
import dev.opendungeon.core.database.model.CatalogRankEntity
import dev.opendungeon.core.database.model.ChosenModelEntity
import dev.opendungeon.core.database.model.ModelTuningEntity
import dev.opendungeon.core.database.model.RankingDao
import dev.opendungeon.core.database.model.SetupDao
import dev.opendungeon.core.database.play.BeatEntity
import dev.opendungeon.core.database.play.PassageEntity
import dev.opendungeon.core.database.play.StoryCharacterEntity
import dev.opendungeon.core.database.play.StoryDao
import dev.opendungeon.core.database.play.StoryEntity
import dev.opendungeon.core.database.play.StoryLoreEntity
import dev.opendungeon.core.database.preset.PresetDao
import dev.opendungeon.core.database.preset.PresetEntity
import dev.opendungeon.core.database.story.DraftCharacterEntity
import dev.opendungeon.core.database.story.DraftLoreEntity
import dev.opendungeon.core.database.story.StoryDraftDao
import dev.opendungeon.core.database.story.StoryDraftEntity
import dev.opendungeon.core.database.sync.SyncMarkDao
import dev.opendungeon.core.database.sync.SyncMarkEntity

/**
 * The app's one on-device database. Tables mirror storage needs, not domain types: the data modules
 * map between the two, so the domain can change shape without a migration and vice versa.
 *
 * Schemas are exported to `core/database/schemas` and checked in, so every version bump has a
 * reviewable diff and a migration to test against.
 */
@Database(
    entities = [
        StoryDraftEntity::class,
        DraftCharacterEntity::class,
        CatalogModelEntity::class,
        CatalogFetchEntity::class,
        CatalogRankEntity::class,
        ChosenModelEntity::class,
        ModelTuningEntity::class,
        StoryEntity::class,
        StoryCharacterEntity::class,
        StoryLoreEntity::class,
        BeatEntity::class,
        SyncMarkEntity::class,
        DraftLoreEntity::class,
        PresetEntity::class,
        PassageEntity::class,
    ],
    version = 16,
    exportSchema = true,
    autoMigrations = [
        // 2 adds the model catalog, the chosen model and tunings: new tables only.
        AutoMigration(from = 1, to = 2),
        // 3 replaces the auditioned takes with one opening: see [OpeningMigration].
        AutoMigration(from = 2, to = 3, spec = OpeningMigration::class),
        // 4 adds begun stories, their people and their beats: new tables only.
        AutoMigration(from = 3, to = 4),
        // 5 adds story titles: one nullable column, so every story arrives untitled.
        AutoMigration(from = 4, to = 5),
        // 6 adds the trash: one nullable column, so no story arrives deleted.
        AutoMigration(from = 5, to = 6),
        // 7 adds each card's properties, voice, habits and looks in one nullable column, and the ledger log as a
        // new table: rows from before it read their old columns, and stories begun before it start with an empty log.
        AutoMigration(from = 6, to = 7),
        // 8 adds how each turn and the unsent turn are meant, the versions of a beat written again, and each story's
        // style and author's note: nullable columns, so every earlier turn reads as done, every earlier beat as
        // written once, and every earlier story as written in the default style with no note. It also adds each
        // story's lore cards as a new table, what writing cost, and where the setup was last revised, and the marks of
        // what was last in step with the cloud as a new table, so nothing has synced yet.
        AutoMigration(from = 7, to = 8),
        // 9 adds how each version of a beat was told, part by part, with who perceived each part: one nullable
        // column, so every earlier beat reads as told whole, perceived by everyone in its scene.
        AutoMigration(from = 8, to = 9),
        // 10 drops whom the unsent turn is said to alone: see [WhisperMigration].
        AutoMigration(from = 9, to = 10, spec = WhisperMigration::class),
        // 11 sets stories up from four parts: see [PartsMigration]. It adds the player's own presets and each
        // draft's lore cards as new tables.
        AutoMigration(from = 10, to = 11, spec = PartsMigration::class),
        // 12 drops the creation wizard's choices: see [WizardMigration].
        AutoMigration(from = 11, to = 12, spec = WizardMigration::class),
        // 13 drops the ledger, the reader's model, dialogue and pace, and adds each story's context and each lore card's
        // triggers: see [BaselineMigration].
        AutoMigration(from = 12, to = 13, spec = BaselineMigration::class),
        // 14 lets the cast tell a story: each beat's cue, each story's staging and the scene set for its next turn.
        AutoMigration(from = 13, to = 14),
        // 15 adds each story's chronicle as a new table, so every story arrives with none, read from its beats once
        // it is played again.
        AutoMigration(from = 14, to = 15),
        // 16 keeps the player's direction with the beat written under it: one nullable column, so every earlier beat
        // reads as written without one.
        AutoMigration(from = 15, to = 16),
    ],
)
@TypeConverters(StorageConverters::class)
public abstract class OpenDungeonDatabase : RoomDatabase() {
    public abstract fun storyDraftDao(): StoryDraftDao

    public abstract fun catalogDao(): CatalogDao

    public abstract fun rankingDao(): RankingDao

    public abstract fun setupDao(): SetupDao

    public abstract fun storyDao(): StoryDao

    public abstract fun syncMarkDao(): SyncMarkDao

    public abstract fun presetDao(): PresetDao

    public companion object {
        public const val FILE_NAME: String = "open-dungeon.db"
    }
}
