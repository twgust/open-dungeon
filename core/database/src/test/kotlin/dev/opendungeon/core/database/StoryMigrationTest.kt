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

    @Test
    fun `the wizard's choices become each story's and draft's plot essentials, and only people in the story stay`() {
        helper.createDatabase(NAME, 10).use { db ->
            db.execSQL(
                "INSERT INTO story (id, genres, tone_text, tone_own, setting_text, setting_own, premise_text, " +
                    "premise_own, limit_desire, limit_violence, unsent_turn, author_note, updated_at) VALUES ('s', " +
                    "'[{\"text\":\"gothic\",\"own\":false}]', 'in a hush', 0, 'a salt town', 1, " +
                    "'You owe the wardens.', 1, 'close', 'felt', '', 'Keep it short.', 7)",
            )
            db.execSQL(
                "INSERT INTO story_draft (id, step, genres, limit_desire, limit_violence, opening) " +
                    "VALUES ('d', 'cast', '[]', 'close', 'felt', 'Rain falls.')",
            )
            db.execSQL(
                "INSERT INTO draft_character (id, draft_id, slot, position, in_story, name, personality, " +
                    "secret_kind) VALUES ('kept', 'd', 'cast', 0, 1, 'Maren', '[]', 'none'), " +
                    "('passed', 'd', 'cast', 1, 0, 'Ilse', '[]', 'none'), " +
                    "('you', 'd', 'protagonist', 0, 1, 'Pip', '[]', 'none')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 11, true).close()
        helper.runMigrationsAndValidate(NAME, 12, true).use { db ->
            db.query("SELECT instructions, essentials, author_note FROM story").use { rows ->
                rows.moveToFirst()
                assertEquals("", rows.getString(0), "a story begun before instructions reads on as it was written")
                assertEquals(
                    "Genre: gothic\nTone: in a hush\nSetting: a salt town\n\nYou owe the wardens.",
                    rows.getString(1),
                )
                assertEquals("Keep it short.", rows.getString(2))
            }
            db.query("SELECT instructions, author_note, essentials FROM story_draft").use { rows ->
                rows.moveToFirst()
                assertEquals(listOf("", "", ""), listOf(rows.getString(0), rows.getString(1), rows.getString(2)))
            }
            db.query("SELECT id FROM draft_character ORDER BY id").use { rows ->
                val ids = buildList { while (rows.moveToNext()) add(rows.getString(0)) }
                assertEquals(listOf("kept", "you"), ids)
            }
        }
    }

    @Test
    fun `instructions the app wrote become the narrator's, the player's stay, and the reader's model goes`() {
        val (appWrote, becomes) = BaselineInstructions.REPLACED.first()
        helper.createDatabase(NAME, 12).use { db ->
            db.execSQL(
                "INSERT INTO story (id, instructions, limit_desire, limit_violence, unsent_turn, style_length, " +
                    "style_dialogue, style_pace, updated_at) VALUES ('app', ?, 'close', 'felt', '', 'long', 'rich', " +
                    "'slow', 7), ('own', 'Write like Le Guin.', 'close', 'felt', '', NULL, NULL, NULL, 7)",
                arrayOf(appWrote),
            )
            db.execSQL("INSERT INTO chosen_model (slot, model_id) VALUES (0, 'acme/writer'), (1, 'acme/reader')")
        }

        helper.runMigrationsAndValidate(NAME, 13, true).use { db ->
            db.query("SELECT id, instructions, style_length, style_context FROM story ORDER BY id").use { rows ->
                rows.moveToFirst()
                assertEquals(listOf("app", becomes, "long"), (0..2).map(rows::getString))
                assertTrue(rows.isNull(3), "an earlier story is sent the default context")
                rows.moveToNext()
                assertEquals("Write like Le Guin.", rows.getString(1))
            }
            db.query("SELECT model_id FROM chosen_model").use { rows ->
                val kept = buildList { while (rows.moveToNext()) add(rows.getString(0)) }
                assertEquals(listOf("acme/writer"), kept)
            }
        }
    }

    @Test
    fun `every story arrives with an empty chronicle, its beats kept`() {
        helper.createDatabase(NAME, 14).use { db ->
            db.execSQL(
                "INSERT INTO story (id, instructions, essentials, limit_desire, limit_violence, unsent_turn, " +
                    "updated_at) VALUES ('s', '', '', 'close', 'felt', '', 7)",
            )
            db.execSQL(
                "INSERT INTO story_beat (id, story_id, position, kind, text) VALUES ('b', 's', 0, 'opening', 'Rain.')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 15, true).use { db ->
            db.query("SELECT COUNT(*) FROM story_passage").use { rows ->
                rows.moveToFirst()
                assertEquals(0, rows.getInt(0))
            }
            db.query("SELECT text FROM story_beat").use { rows ->
                rows.moveToFirst()
                assertEquals("Rain.", rows.getString(0))
            }
        }
    }

    @Test
    fun `every earlier beat arrives written without a direction, its text kept`() {
        helper.createDatabase(NAME, 15).use { db ->
            db.execSQL(
                "INSERT INTO story (id, instructions, essentials, limit_desire, limit_violence, unsent_turn, " +
                    "updated_at) VALUES ('s', '', '', 'close', 'felt', '', 7)",
            )
            db.execSQL(
                "INSERT INTO story_beat (id, story_id, position, kind, text) VALUES ('b', 's', 0, 'opening', 'Rain.')",
            )
        }

        helper.runMigrationsAndValidate(NAME, 16, true).use { db ->
            db.query("SELECT text, guide FROM story_beat").use { rows ->
                rows.moveToFirst()
                assertEquals("Rain.", rows.getString(0))
                assertTrue(rows.isNull(1))
            }
        }
    }

    private companion object {
        const val NAME = "story-migration-test.db"
    }
}
