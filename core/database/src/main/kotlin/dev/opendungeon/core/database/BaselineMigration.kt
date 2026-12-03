package dev.opendungeon.core.database

import androidx.room.DeleteColumn
import androidx.room.DeleteTable
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Version 13: stories are written from what the player set up and their latest beats alone, assembled as AI Dungeon
 * assembles them. The ledger log goes, and so does the choice of a model apart to read beats into it, and a story's
 * dialogue and pace, which no prompt reads any more. Each story gains how much its narrator is sent, and each lore card
 * its triggers: nullable columns, so every earlier story is sent the default and its cards trigger by name.
 *
 * The AI instructions now are the narrator's whole system prompt, so instructions the app itself wrote become the
 * prompt the app writes now: see [BaselineInstructions]. Instructions the player wrote are theirs and stay as written.
 */
@DeleteTable.Entries(DeleteTable(tableName = "ledger_op"))
@DeleteColumn.Entries(
    DeleteColumn(tableName = "story", columnName = "style_dialogue"),
    DeleteColumn(tableName = "story", columnName = "style_pace"),
)
internal class BaselineMigration : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        connection.execSQL("DELETE FROM chosen_model WHERE slot = $READER_SLOT")
        BaselineInstructions.REPLACED.forEach { (before, after) ->
            replace(connection, "UPDATE story SET instructions = ? WHERE instructions = ?", before, after)
            replace(connection, "UPDATE story_draft SET instructions = ? WHERE instructions = ?", before, after)
            replace(connection, "UPDATE preset SET text = ? WHERE part = 'instructions' AND text = ?", before, after)
        }
    }

    private fun replace(connection: SQLiteConnection, sql: String, before: String, after: String) {
        connection.prepare(sql).use { update ->
            update.bindText(1, after)
            update.bindText(2, before)
            update.step()
        }
    }

    private companion object {
        /** The slot the reader's model was kept in, apart from the one every story is written with. */
        const val READER_SLOT = 1
    }
}
