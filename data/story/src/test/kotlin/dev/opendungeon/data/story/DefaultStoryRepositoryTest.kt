package dev.opendungeon.data.story

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import dev.opendungeon.core.database.OpenDungeonDatabase
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.StorySummary
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Unsent
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
class DefaultStoryRepositoryTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        OpenDungeonDatabase::class.java,
    ).allowMainThreadQueries().build()

    private val clock = TickingClock()

    private val repository = DefaultStoryRepository(database.storyDao(), clock)

    @After
    fun close() = database.close()

    @Test
    fun `a begun story reads back exactly as written, and its draft is gone`() = runTest {
        val drafts = DefaultStoryDraftRepository(database.storyDraftDao())
        drafts.save(StoryDraft(id = DraftId("draft-1"), essentials = "Rain falls."))

        repository.begin(salt, from = DraftId("draft-1"))

        assertEquals(salt, repository.story(salt.id).value())
        assertNull(drafts.openDraft().value())
    }

    @Test
    fun `a story that was never stored is missing`() = runTest {
        assertNull(repository.story(StoryId("elsewhere")).value())
    }

    /** A version told part by part: who perceived each part, and whose words it is, are stored with it. */
    private val warm = Telling(
        listOf(
            Told("The key is", Hearers.You),
            Told(
                "warm.",
                Hearers.Only(setOf(CharacterId("ilse"), CharacterId("oren"))),
                Speaker.Person(CharacterId("ilse")),
            ),
            Told("\"Mine,\" says the bosun.", speaker = Speaker.Unnamed("the bosun"), opensParagraph = true),
        ),
    )

    @Test
    fun `saves keep beats, guide and what is unsent, in order`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val played = salt.copy(
            beats = salt.beats + Beat(BeatId("b4"), Beat.Kind.Turn, "Where is it?", TurnMode.Say) +
                Beat(BeatId("b5"), Beat.Kind.Narration, "The key is cold.", cost = BigDecimal("0.0021"))
                    .rewritten(warm.text, BigDecimal("0.000123456789"), telling = warm)
                    .showing(0),
            guide = "Maren lies.",
            spent = BigDecimal("0.004223456789"),
            style = StoryStyle(StoryStyle.Length.Long, "Keep it wet.", context = 4_000),
            unsent = Unsent(
                turn = "She is lying",
                mode = TurnMode.Think,
                composer = Composer.Edit(BeatId("b2"), "You take the key."),
            ),
        )

        repository.save(played)

        assertEquals(played, repository.story(salt.id).value())
    }

    @Test
    fun `a story its cast tells keeps its staging, each move's cue and guide, and the next turn's scene`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val ilse = CharacterId("ilse")
        val played = salt.copy(
            beats = salt.beats +
                Beat(BeatId("b4"), Beat.Kind.Turn, "I run.", cue = Cue(Actor.Player, Act.Do, setOf(ilse))) +
                Beat(
                    BeatId("b5"),
                    Beat.Kind.Narration,
                    "You trip.",
                    guide = "Make it hurt.",
                    cue = Cue(
                        Actor.Narrator,
                        Act.Outcome,
                        setOf(ilse),
                        listOf(Roll(Actor.Player, Roll.Result.Failure), Roll(null, Roll.Result.Interruption)),
                    ),
                ),
            style = StoryStyle(staging = Staging.Ensemble),
            unsent = Unsent(scene = emptySet()),
        )

        repository.save(played)

        assertEquals(played, repository.story(salt.id).value())
    }

    @Test
    fun `a story told by its author is stored told by its author`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val authored = salt.copy(style = StoryStyle(staging = Staging.Authored))

        repository.save(authored)

        assertEquals(authored, repository.story(salt.id).value())
    }

    @Test
    fun `a beat removed, rewritten or put back between saves is stored as it now stands`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val deleted = salt.copy(beats = salt.beats.filterNot { it.id == BeatId("b2") })
        repository.save(deleted)
        assertEquals(deleted, repository.story(salt.id).value())

        val rewritten = deleted.copy(beats = deleted.beats.dropLast(1) + deleted.beats.last().copy(text = "Again."))
        repository.save(rewritten)
        assertEquals(rewritten, repository.story(salt.id).value())

        repository.save(salt)
        assertEquals(salt, repository.story(salt.id).value())
    }

    @Test
    fun `a new repository, as after the app restarts, saves over what is stored`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val restarted = DefaultStoryRepository(database.storyDao(), clock)
        val shorter = salt.copy(beats = salt.beats.take(1), guide = "Keep it in the rain.")

        restarted.save(shorter)

        assertEquals(shorter, restarted.story(salt.id).value())
    }

    @Test
    fun `an open edit of a beat that is gone is dropped on reading`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        repository.save(salt.copy(unsent = Unsent(composer = Composer.Edit(BeatId("gone"), "text"))))

        assertEquals(Unsent(), repository.story(salt.id).value()?.unsent)
    }

    @Test
    fun `stories are listed the one played last first, and follow every save`() = runTest {
        assertEquals(emptyList(), repository.stories.first())
        repository.begin(salt, from = DraftId("none"))
        // The same people in another story, as when a story is begun twice from one cast.
        val other = salt.copy(id = StoryId("other"), beats = listOf(Beat(BeatId("o1"), Beat.Kind.Opening, "Snow.")))
        assertEquals(Outcome.Success(Unit), repository.begin(other, from = DraftId("none")))
        assertEquals(other, repository.story(other.id).value())
        assertEquals(listOf(other.id, salt.id), repository.stories.first().map(StorySummary::id))

        repository.save(salt.copy(unsent = Unsent(turn = "I wait.")))

        val listed = repository.stories.first()
        assertEquals(listOf(salt.id, other.id), listed.map(StorySummary::id))
        assertEquals(StorySummary(salt.id, null, clock.last), listed.first())
    }

    @Test
    fun `a title is kept apart from play, so saves never write it and naming never replaces it`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val playedAt = repository.stories.first().single().playedAt

        repository.nameIfUntitled(salt.id, "The Salt Key")
        repository.nameIfUntitled(salt.id, "Brine")
        assertEquals("The Salt Key", repository.story(salt.id).value()?.title)
        assertEquals(playedAt, repository.stories.first().single().playedAt, "naming is not playing")

        repository.rename(salt.id, "Brine")
        // A copy of the story from before it was named, as play holds it.
        repository.save(salt.copy(guide = "Maren lies."))

        val stored = repository.story(salt.id).value()
        assertEquals("Brine", stored?.title)
        assertEquals("Maren lies.", stored?.guide)
    }

    @Test
    fun `a revised setup is saved with play, and its mark is dropped once its beat is gone`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val revision = SetupRevision(
            instructions = "Tell it in a hush.",
            essentials = "The key was never Maren's.",
            limits = ContentLimits(ContentLimits.Desire.Unspoken, ContentLimits.Violence.Offstage, "no gore"),
        )
        val revised = salt.revised(revision)

        repository.save(revised)
        assertEquals(revised, repository.story(salt.id).value())

        val shorter = revised.copy(beats = revised.beats.dropLast(1))
        repository.save(shorter)
        assertNull(repository.story(salt.id).value()?.revisedAfter)
    }

    @Test
    fun `lore cards are written in place or after the others, kept apart from play, and taken off`() = runTest {
        val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Where the river bends")
        val key = LoreCard(LoreId("key"), LoreKind.Thing, "Maren's key")
        repository.begin(salt.copy(setup = salt.setup.copy(lore = listOf(mill))), from = DraftId("none"))

        repository.putLore(salt.id, key)
        repository.putLore(salt.id, mill.copy(name = "The Burned Mill", description = null))
        // A copy of the story from before the cards changed, as play holds it.
        repository.save(salt.copy(guide = "Maren lies."))
        assertEquals(
            listOf(mill.copy(name = "The Burned Mill", description = null), key),
            repository.story(salt.id).value()?.setup?.lore,
        )

        repository.removeLore(salt.id, mill.id)
        assertEquals(listOf(key), repository.story(salt.id).value()?.setup?.lore)
        assertIs<Outcome.Success<Unit>>(repository.putLore(StoryId("gone"), key), "a story gone writes nothing")
    }

    @Test
    fun `a lore card put back before another takes its old place, and before one not there goes last`() = runTest {
        val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill")
        val key = LoreCard(LoreId("key"), LoreKind.Thing, "Maren's key")
        val crow = LoreCard(LoreId("crow"), LoreKind.Group, "The Crow Court")
        repository.begin(salt.copy(setup = salt.setup.copy(lore = listOf(mill, key, crow))), from = DraftId("none"))

        repository.removeLore(salt.id, key.id)
        repository.putLore(salt.id, key, before = crow.id)
        assertEquals(listOf(mill, key, crow), repository.story(salt.id).value()?.setup?.lore)

        repository.removeLore(salt.id, mill.id)
        repository.putLore(salt.id, mill, before = LoreId("gone"))
        assertEquals(listOf(key, crow, mill), repository.story(salt.id).value()?.setup?.lore)

        repository.putLore(salt.id, crow.copy(name = "The Crows"), before = key.id)
        assertEquals(
            listOf(key, crow.copy(name = "The Crows"), mill),
            repository.story(salt.id).value()?.setup?.lore,
            "a card still there is written in its own place",
        )
    }

    @Test
    fun `a story's own model is kept apart from play, and taking it back writes it with the model for every story`() =
        runTest {
            repository.begin(salt, from = DraftId("none"))

            repository.setModel(salt.id, ModelId("acme/poet"))
            // A copy of the story from before its model was chosen, as play holds it.
            repository.save(salt.copy(guide = "Maren lies."))
            assertEquals(ModelId("acme/poet"), repository.story(salt.id).value()?.model)

            repository.setModel(salt.id, null)
            assertNull(repository.story(salt.id).value()?.model)
        }

    @Test
    fun `a chronicle is kept apart from play, read in the order of its beats, and changed only as expected`() =
        runTest {
            repository.begin(salt, from = DraftId("none"))
            val (first, second) = salt.beats
            val late = Passage(PassageId("late"), listOf("Then this."), listOf(second.id), "f2")
            val early = Passage(PassageId("early"), listOf("First this."), listOf(first.id), "f1")

            assertEquals(true, repository.editChronicle(salt.id, put = listOf(late, early)).value())
            // A copy of the story from before the chronicle was kept, as play holds it.
            repository.save(salt.copy(guide = "Maren lies."))
            assertEquals(Chronicle(listOf(early, late)), repository.story(salt.id).value()?.chronicle)

            val rewritten = early.rewritten(listOf("First, this."))
            assertEquals(
                false,
                repository.editChronicle(salt.id, remove = listOf(early.id), expected = listOf(rewritten)).value(),
            )
            assertEquals(
                true,
                repository.editChronicle(salt.id, put = listOf(rewritten), expected = listOf(early)).value(),
            )
            assertEquals(true, repository.editChronicle(salt.id, remove = listOf(late.id)).value())
            assertEquals(Chronicle(listOf(rewritten)), repository.story(salt.id).value()?.chronicle)
        }

    @Test
    fun `a chronicle edit decided on passages since changed never tells a beat twice`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val first = salt.beats.first()
        val stored = Passage(PassageId("stored"), listOf("It began."), listOf(first.id), "f")
        val stale = Passage(PassageId("stale"), listOf("It began, again."), listOf(first.id), "f")

        assertEquals(true, repository.editChronicle(salt.id, put = listOf(stored)).value())
        assertEquals(false, repository.editChronicle(salt.id, put = listOf(stale)).value())
        assertEquals(Chronicle(listOf(stored)), repository.story(salt.id).value()?.chronicle)
    }

    @Test
    fun `a story brought back keeps its chronicle`() = runTest {
        val told = salt.copy(
            chronicle = Chronicle(listOf(Passage(PassageId("p"), listOf("It began."), listOf(salt.beats[0].id), "f"))),
        )

        repository.bring(told, Instant.fromEpochMilliseconds(5))

        assertEquals(told.chronicle, repository.story(salt.id).value()?.chronicle)
    }

    @Test
    fun `a trashed story is hidden until restored, and comes back exactly as it was`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        repository.rename(salt.id, "The Salt Key")

        assertEquals(Outcome.Success(Unit), repository.trash(salt.id))
        assertNull(repository.story(salt.id).value())
        assertEquals(emptyList(), repository.stories.first())

        // A new repository, as after the app restarts inside the undo window.
        val restarted = DefaultStoryRepository(database.storyDao(), clock)
        assertEquals(Outcome.Success(Unit), restarted.restore(salt.id))
        assertEquals(salt.copy(title = "The Salt Key"), restarted.story(salt.id).value())
        assertEquals(listOf(salt.id), restarted.stories.first().map(StorySummary::id))
    }

    @Test
    fun `a story brought back from a backup is written whole as last played then, and never over one stored`() =
        runTest {
            val played = Instant.fromEpochMilliseconds(1_000_000)
            val lore = salt.copy(
                setup = salt.setup.copy(lore = listOf(LoreCard(LoreId("gull"), LoreKind.Thing, "The Gull"))),
                title = "The Salt Key",
            )

            assertEquals(Outcome.Success(true), repository.bring(lore, played))
            assertEquals(lore, repository.story(salt.id).value())
            assertEquals(played, repository.stories.first().single().playedAt)

            repository.trash(salt.id)
            assertEquals(Outcome.Success(false), repository.bring(lore.copy(guide = "other"), played))
            repository.restore(salt.id)
            assertEquals(lore, repository.story(salt.id).value(), "a story in the trash is not overwritten")
        }

    @Test
    fun `a story from the cloud is written whole over the one stored, even in the trash`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        repository.trash(salt.id)
        val played = Instant.fromEpochMilliseconds(2_000_000)
        val newer = salt.copy(
            setup = salt.setup.copy(lore = listOf(LoreCard(LoreId("gull"), LoreKind.Thing, "The Gull"))),
            beats = listOf(Beat(BeatId("n1"), Beat.Kind.Opening, "Fog.")),
            title = "The Fog",
        )

        assertEquals(Outcome.Success(Unit), repository.overwrite(newer, played))

        assertEquals(newer, repository.story(salt.id).value())
        assertEquals(played, repository.stories.first().single().playedAt)
    }

    @Test
    fun `emptying the trash removes trashed stories with their people and beats, and nothing else`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val kept = salt.copy(id = StoryId("kept"), beats = listOf(Beat(BeatId("k1"), Beat.Kind.Opening, "Snow.")))
        repository.begin(kept, from = DraftId("none"))
        repository.trash(salt.id)

        assertEquals(Outcome.Success(Unit), repository.emptyTrash())

        assertEquals(Outcome.Success(Unit), repository.restore(salt.id), "restoring what is gone changes nothing")
        assertNull(repository.story(salt.id).value())
        assertEquals(kept, repository.story(kept.id).value())
        assertIs<Outcome.Failure<StorageError>>(repository.save(salt), "a late save does not bring it back")
        for ((table, count) in listOf("story" to 1, "story_character" to 3, "story_beat" to 1)) {
            database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { rows ->
                rows.moveToFirst()
                assertEquals(count, rows.getInt(0), "$table holds only the kept story")
            }
        }
    }

    @Test
    fun `a write the database refuses is a storage failure, and the stored story is untouched`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val sql = database.openHelper.writableDatabase
        sql.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON story_beat BEGIN SELECT RAISE(ABORT, 'refused'); END")
        val longer = salt.copy(
            beats = salt.beats + Beat(BeatId("b4"), Beat.Kind.Turn, "Never stored."),
            guide = "Never stored.",
        )

        val result = repository.save(longer)

        assertIs<StorageError.Failed>(assertIs<Outcome.Failure<StorageError>>(result).error)
        assertEquals(salt, repository.story(salt.id).value(), "the transaction rolled back whole")
        sql.execSQL("DROP TRIGGER refuse")
        repository.save(longer)
        assertEquals(longer, repository.story(salt.id).value())
    }

    @Test
    fun `a story is followed through every change, and gone once trashed`() = runTest {
        repository.observe(salt.id).test {
            assertNull(awaitItem())
            repository.begin(salt, from = DraftId("none"))
            assertEquals(salt, awaitItem())
            val played = salt.copy(guide = "Maren lies.")
            repository.save(played)
            assertEquals(played, awaitItem())
            repository.trash(salt.id)
            assertNull(awaitItem())
        }
    }

    @Test
    fun `a card is written in place, whole`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        val ilse = checkNotNull(salt.setup.protagonist)
        val edited = ilse.copy(
            name = "Ilse Varga",
            properties = listOf(Property("Age", "ninety")),
            voice = ilse.voice.copy(neverSays = listOf("sorry")),
            secret = Secret.None,
            triggers = "Ilse,the thief",
        )

        assertEquals(Outcome.Success(Unit), repository.updateCard(salt.id, edited))

        val stored = repository.story(salt.id).value()?.setup
        assertEquals(edited, stored?.protagonist)
        assertEquals(salt.setup.cast, stored?.cast)
        assertEquals(
            Outcome.Success(Unit),
            repository.updateCard(salt.id, Character(CharacterId("nobody"))),
            "nobody to edit changes nothing",
        )
    }

    @Test
    fun `a person stored before cards held lists reads their old single lines`() = runTest {
        repository.begin(salt, from = DraftId("none"))
        database.openHelper.writableDatabase.execSQL(
            "UPDATE story_character SET card = NULL, age = '17', gender = 'girl', appearance = 'a red coat', " +
                "voice_line = 'Kneel.', habit = 'hums' WHERE id = 'c1'",
        )

        val maren = repository.story(salt.id).value()?.setup?.cast?.first()

        assertEquals(listOf(Property("Age", "17"), Property("Gender", "girl")), maren?.properties)
        assertEquals(listOf(Feature("a red coat")), maren?.features)
        assertEquals(listOf("Kneel."), maren?.voice?.examples)
        assertEquals(listOf(Habit("hums")), maren?.habits)
    }

    /** Each reading is a millisecond after the last, so the story saved last is never tied. */
    private class TickingClock : Clock {
        private var millis = 1_700_000_000_000L

        val last: Instant get() = Instant.fromEpochMilliseconds(millis)

        override fun now(): Instant = Instant.fromEpochMilliseconds(++millis)
    }

    private companion object {
        val salt = Story(
            id = StoryId("salt"),
            setup = StorySetup(
                instructions = "Write it hushed and cruel.",
                essentials = "Gothic salt-punk: a heist in a drowned cathedral city.\n" +
                    "Steal the saint's bones back before the tide.",
                protagonist = Character(
                    id = CharacterId("me"),
                    role = "a reliquary thief",
                    name = "Ilse",
                    properties = listOf(Property("Age", "thirty-one"), Property("Has", "a bent lockpick")),
                    personality = listOf("patient", "wry"),
                    voice = Voice(style = "low and dry", examples = listOf("Mind the water.", "Hush.")),
                    habits = listOf(Habit("taps the lockpick", "when she is lying")),
                    features = listOf(Feature("a salt-white streak of hair", pinned = true), Feature("wet sleeves")),
                    secret = Secret.Known("She sold her brother's name."),
                ),
                limits = ContentLimits(
                    ContentLimits.Desire.AllTheWay,
                    ContentLimits.Violence.Shown,
                    "no harm to animals",
                ),
                cast = listOf(
                    Character(
                        id = CharacterId("c1"),
                        name = "Maren Kask",
                        wants = "Her mother's bones back.",
                        secret = Secret.Sealed("She is the one who sold them."),
                    ),
                    Character(
                        id = CharacterId("c2"),
                        name = "Father Oszkar",
                        voice = Voice(examples = listOf("Kneel, or swim.")),
                    ),
                ),
            ),
            beats = listOf(
                Beat(BeatId("b1"), Beat.Kind.Opening, "I come in through the flooded nave."),
                Beat(BeatId("b2"), Beat.Kind.Turn, "I light a candle."),
                Beat(BeatId("b3"), Beat.Kind.Narration, "The water stills around your knees."),
            ),
        )
    }

    private fun <T> Outcome<T, StorageError>.value(): T = assertIs<Outcome.Success<T>>(this).value
}
