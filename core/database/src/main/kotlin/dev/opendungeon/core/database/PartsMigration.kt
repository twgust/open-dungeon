package dev.opendungeon.core.database

import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import dev.opendungeon.core.model.LegacySetup
import kotlinx.serialization.json.Json

/**
 * Version 11: a story is set up from four parts, AI instructions, an author's note, plot essentials and cards,
 * instead of the creation wizard's choices. Each story and draft gets its old choices as its plot essentials, in
 * [LegacySetup]'s words, and no instructions, so it reads on as it was written. A draft keeps only the people that were
 * in its story, and its old opening goes: the story is written from its parts once it begins. The old columns are
 * dropped in version 12, by [WizardMigration].
 */
internal class PartsMigration : AutoMigrationSpec {
    override fun onPostMigrate(connection: SQLiteConnection) {
        fill(connection, "story")
        fill(connection, "story_draft")
        connection.execSQL("DELETE FROM draft_character WHERE slot = 'cast' AND in_story = 0")
    }

    private fun fill(connection: SQLiteConnection, table: String) {
        val essentials = mutableListOf<Pair<String, String>>()
        connection.prepare(
            "SELECT id, genres, twist_text, tone_text, setting_text, premise_text FROM $table",
        ).use { row ->
            while (row.step()) {
                val text = LegacySetup.essentials(
                    genres = genres(row.getText(1)),
                    twist = row.textOrNull(2),
                    tone = row.textOrNull(3),
                    setting = row.textOrNull(4),
                    premise = row.textOrNull(5),
                )
                essentials += row.getText(0) to text
            }
        }
        connection.prepare("UPDATE $table SET essentials = ? WHERE id = ?").use { update ->
            essentials.forEach { (id, text) ->
                update.bindText(1, text)
                update.bindText(2, id)
                update.step()
                update.reset()
            }
        }
    }

    private fun androidx.sqlite.SQLiteStatement.textOrNull(column: Int): String? =
        if (isNull(column)) null else getText(column)

    /** The genres column's words: a JSON list of phrases, each with its text. */
    private fun genres(json: String): List<String> = runCatching {
        Json.parseToJsonElement(json).let { it as kotlinx.serialization.json.JsonArray }.mapNotNull { phrase ->
            (phrase as? kotlinx.serialization.json.JsonObject)?.get("text")?.let {
                (it as? kotlinx.serialization.json.JsonPrimitive)?.content
            }
        }
    }.getOrDefault(emptyList())
}
