package dev.opendungeon.core.database

import androidx.room.testing.MigrationTestHelper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class StoryMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), OpenDungeonDatabase::class.java)

    @Test
    fun `stories arrive empty, and drafts are kept as they were`() {
        helper.createDatabase(NAME, 3).use { db ->
            db.execSQL(
                "INSERT INTO story_draft (id, step, genres, limit_desire, limit_violence, opening) " +
                    "VALUES ('d', 'opening', '[]', 'close', 'felt', 'Rain falls.')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 4, true).use { db ->
            db.query("SELECT id, opening FROM story_draft").use { rows ->
                rows.moveToFirst()
                assertEquals("d" to "Rain falls.", rows.getString(0) to rows.getString(1))
            }
            for (table in listOf("story", "story_character", "story_beat")) {
                db.query("SELECT COUNT(*) FROM $table").use { rows ->
                    rows.moveToFirst()
                    assertEquals(0, rows.getInt(0), "$table starts empty")
                }
            }
        }
    }

    @Test
    fun `stories arrive untitled, with everything else kept`() {
        helper.createDatabase(NAME, 4).use { db ->
            db.execSQL(
                "INSERT INTO story (id, genres, limit_desire, limit_violence, unsent_turn, updated_at) " +
                    "VALUES ('s', '[]', 'close', 'felt', 'I wait.', 7)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 5, true).use { db ->
            db.query("SELECT id, title, unsent_turn, updated_at FROM story").use { rows ->
                rows.moveToFirst()
                assertEquals("s", rows.getString(0))
                assertTrue(rows.isNull(1))
                assertEquals("I wait." to 7L, rows.getString(2) to rows.getLong(3))
            }
        }
    }

    @Test
    fun `no story arrives in the trash`() {
        helper.createDatabase(NAME, 5).use { db ->
            db.execSQL(
                "INSERT INTO story (id, title, genres, limit_desire, limit_violence, unsent_turn, updated_at) " +
                    "VALUES ('s', 'The Salt Key', '[]', 'close', 'felt', '', 7)",
            )
        }

        helper.runMigrationsAndValidate(NAME, 6, true).use { db ->
            db.query("SELECT title, deleted_at FROM story").use { rows ->
                rows.moveToFirst()
                assertEquals("The Salt Key", rows.getString(0))
                assertTrue(rows.isNull(1))
            }
        }
    }

    @Test
    fun `people keep their old lines and gain no card, and every story starts with an empty ledger`() {
        helper.createDatabase(NAME, 6).use { db ->
            db.execSQL(
                "INSERT INTO story (id, genres, limit_desire, limit_violence, unsent_turn, updated_at) " +
                    "VALUES ('s', '[]', 'close', 'felt', '', 7)",
            )
            db.execSQL(
                "INSERT INTO story_character (id, story_id, slot, position, age, personality, secret_kind) " +
                    "VALUES ('c', 's', 'cast', 0, 'seventeen', '[]', 'none')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 7, true).use { db ->
            db.query("SELECT age, card FROM story_character").use { rows ->
                rows.moveToFirst()
                assertEquals("seventeen", rows.getString(0))
                assertTrue(rows.isNull(1))
            }
            db.query("SELECT COUNT(*) FROM ledger_op").use { rows ->
                rows.moveToFirst()
                assertEquals(0, rows.getInt(0))
            }
        }
    }

    @Test
    fun `earlier turns arrive as done, beats as written once, and stories with no style`() {
        helper.createDatabase(NAME, 7).use { db ->
            db.execSQL(
                "INSERT INTO story (id, genres, limit_desire, limit_violence, unsent_turn, updated_at) " +
                    "VALUES ('s', '[]', 'close', 'felt', 'I wait.', 7)",
            )
            db.execSQL(
                "INSERT INTO story_beat (id, story_id, position, kind, text) VALUES ('b', 's', 0, 'turn', 'I knock.')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 8, true).use { db ->
            db.query("SELECT unsent_turn, unsent_mode, style_length, author_note FROM story").use { rows ->
                rows.moveToFirst()
                assertEquals("I wait.", rows.getString(0))
                assertTrue(rows.isNull(1))
                assertTrue(rows.isNull(2))
                assertTrue(rows.isNull(3))
            }
            db.query("SELECT text, mode, takes FROM story_beat").use { rows ->
                rows.moveToFirst()
                assertEquals("I knock.", rows.getString(0))
                assertTrue(rows.isNull(1))
                assertTrue(rows.isNull(2))
            }
        }
    }

    private companion object {
        const val NAME = "story-migration-test.db"
    }
}
