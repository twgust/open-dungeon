package dev.opendungeon.core.database

import androidx.room.DeleteColumn
import androidx.room.migration.AutoMigrationSpec

/**
 * Version 10: a turn can no longer be said to some alone, since who hears a line is now whoever is in the scene. The
 * unsent turn's listeners go; turns already said so keep how they were told, in each beat's telling.
 */
@DeleteColumn(tableName = "story", columnName = "unsent_to")
internal class WhisperMigration : AutoMigrationSpec
