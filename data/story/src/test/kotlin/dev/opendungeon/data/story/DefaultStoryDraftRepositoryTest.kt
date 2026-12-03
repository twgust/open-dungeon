package dev.opendungeon.data.story

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.database.OpenDungeonDatabase
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@RunWith(RobolectricTestRunner::class)
class DefaultStoryDraftRepositoryTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        OpenDungeonDatabase::class.java,
    ).allowMainThreadQueries().build()

    private val repository = DefaultStoryDraftRepository(database.storyDraftDao())

    @After
    fun close() = database.close()

    @Test
    fun `a full draft reads back exactly as written`() = runTest {
        repository.save(fullDraft)

        assertEquals(fullDraft, repository.openDraft().value())
    }

    @Test
    fun `saving again replaces the cast and lore rather than adding to them`() = runTest {
        repository.save(fullDraft)
        val trimmed = fullDraft.copy(cast = fullDraft.cast.take(1), lore = fullDraft.lore.drop(1), essentials = "")

        repository.save(trimmed)

        assertEquals(trimmed, repository.openDraft().value())
    }

    @Test
    fun `a new draft replaces the open one`() = runTest {
        repository.save(fullDraft)
        val next = StoryDraft(id = DraftId("draft-2"))

        repository.save(next)

        assertEquals(next, repository.openDraft().value())
        assertNull(repository.draft(fullDraft.id).value())
    }

    @Test
    fun `discarding removes the draft and everything in it`() = runTest {
        repository.save(fullDraft)

        repository.discard(fullDraft.id)

        assertNull(repository.openDraft().value())
        assertEquals(0, database.query("SELECT * FROM draft_character", null).use { it.count })
        assertEquals(0, database.query("SELECT * FROM draft_lore", null).use { it.count })
    }

    @Test
    fun `a draft reads back by its id`() = runTest {
        repository.save(fullDraft)

        assertEquals(fullDraft, repository.draft(fullDraft.id).value())
        assertNull(repository.draft(DraftId("elsewhere")).value())
    }

    @Test
    fun `a write the database refuses is a storage failure, and the stored draft is untouched`() = runTest {
        repository.save(fullDraft)
        val card = fullDraft.lore.first()
        // Two cards with one id break the primary key, so SQLite fails the transaction part-way, after the people.
        val broken = fullDraft.copy(essentials = "Never stored.", cast = emptyList(), lore = listOf(card, card))

        val result = repository.save(broken)

        assertIs<StorageError.Failed>(assertIs<Outcome.Failure<StorageError>>(result).error)
        assertEquals(fullDraft, repository.openDraft().value(), "the transaction rolled back whole")
    }

    private companion object {
        val fullDraft = StoryDraft(
            id = DraftId("draft-1"),
            instructions = "Write it hushed and cruel.",
            instructionsPreset = PresetId("own-1"),
            authorsNote = "Short sentences.",
            authorsNotePreset = null,
            essentials = "Gothic salt-punk: a heist in a drowned cathedral city.\n" +
                "Steal the saint's bones back before the tide.",
            protagonist = Character(
                id = CharacterId("me"),
                role = "a reliquary thief",
                name = "Ilse",
                personality = listOf("patient", "wry"),
                secret = Secret.Known("She sold her brother's name."),
            ),
            limits = ContentLimits(ContentLimits.Desire.AllTheWay, ContentLimits.Violence.Shown, "no harm to animals"),
            cast = listOf(
                Character(
                    id = CharacterId("c1"),
                    name = "Maren Kask",
                    wants = "Her mother's bones back.",
                    properties = listOf(Property("Species", "selkie"), Property("Age", "older than the city")),
                    habits = listOf(Habit("counts the coins twice", "when she is lying")),
                    features = listOf(Feature("webbed fingers", pinned = true)),
                    secret = Secret.Sealed("She is the one who sold them."),
                    triggers = "Maren,selkie",
                ),
                Character(
                    id = CharacterId("c2"),
                    name = "Father Oszkar",
                    voice = Voice(style = "booming", examples = listOf("Kneel, or swim."), tics = listOf("child")),
                ),
            ),
            lore = listOf(
                LoreCard(LoreId("nave"), LoreKind.Place, "The flooded nave", "Water to the knee, candles still lit."),
                LoreCard(
                    LoreId("tide"),
                    LoreKind.Lore,
                    "The tide",
                    "It comes in at the third bell.",
                    triggers = "tide,bell",
                ),
            ),
        )
    }

    private fun <T> Outcome<T, StorageError>.value(): T = assertIs<Outcome.Success<T>>(this).value
}
