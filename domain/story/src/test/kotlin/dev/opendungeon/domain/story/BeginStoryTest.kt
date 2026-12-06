package dev.opendungeon.domain.story

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Instant

class BeginStoryTest {

    private class RecordingStories(var fails: Boolean = false) : StoryRepository {
        val begun = mutableListOf<Pair<Story, DraftId>>()

        override suspend fun story(id: StoryId): Outcome<Story?, StorageError> = Outcome.Success(null)

        override val stories: Flow<List<StorySummary>> = flowOf(emptyList())

        override suspend fun begin(story: Story, from: DraftId): Outcome<Unit, StorageError> {
            if (fails) return Outcome.Failure(StorageError.Full)
            begun += story to from
            return Outcome.Success(Unit)
        }

        override suspend fun save(story: Story): Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override suspend fun bring(story: Story, playedAt: Instant): Outcome<Boolean, StorageError> =
            Outcome.Success(false)

        override suspend fun overwrite(story: Story, playedAt: Instant): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override fun observe(id: StoryId): Flow<Story?> = flowOf(null)

        override suspend fun updateCard(story: StoryId, card: Character): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override suspend fun addPerson(story: StoryId, card: Character): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override suspend fun putLore(story: StoryId, card: LoreCard, before: LoreId?): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override suspend fun rename(id: StoryId, title: String): Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override suspend fun setModel(id: StoryId, model: ModelId?): Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override suspend fun editChronicle(
            story: StoryId,
            put: List<Passage>,
            remove: List<PassageId>,
            expected: List<Passage>,
        ): Outcome<Boolean, StorageError> = Outcome.Success(false)

        override suspend fun nameIfUntitled(id: StoryId, title: String): Outcome<Unit, StorageError> =
            Outcome.Success(Unit)

        override suspend fun trash(id: StoryId): Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override suspend fun restore(id: StoryId): Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override suspend fun emptyTrash(): Outcome<Unit, StorageError> = Outcome.Success(Unit)
    }

    private class CountingIds : IdGenerator {
        private var next = 0

        override fun next(): String = "id-${++next}"
    }

    private val maren = Character(CharacterId("m"), name = "Maren Kask")
    private val ilse = Character(CharacterId("i"), name = "Ilse Brandt")

    private val draft = StoryDraft(
        id = DraftId("d"),
        instructions = "Write in a hush.",
        authorsNote = "Gothic.",
        essentials = "You owe the salt.",
        protagonist = ilse,
        cast = listOf(maren),
        lore = listOf(LoreCard(LoreId("l"), LoreKind.Place, "The salt town")),
    )

    @Test
    fun `a story begins from the draft's parts with its opening as the first beat`() = runTest {
        val stories = RecordingStories()

        val begun = DefaultBeginStory(stories, CountingIds())(draft, "  Rain falls.\n")

        val (story, from) = stories.begun.single()
        assertEquals(Outcome.Success(story.id), begun)
        assertEquals(DraftId("d"), from)
        assertEquals(listOf(Beat(BeatId("id-2"), Beat.Kind.Opening, "Rain falls.")), story.beats)
        assertEquals(
            StorySetup("Write in a hush.", "You owe the salt.", ilse, cast = listOf(maren), lore = draft.lore),
            story.setup,
        )
        assertEquals(StoryStyle(note = "Gothic."), story.style, "the author's note is the story's standing note")
        assertEquals(Unsent(), story.unsent)
    }

    @Test
    fun `a story that cannot be stored did not begin`() = runTest {
        val stories = RecordingStories(fails = true)

        assertEquals(Outcome.Failure(StorageError.Full), DefaultBeginStory(stories, CountingIds())(draft, "Rain."))
        assertTrue(stories.begun.isEmpty())
    }

    @Test
    fun `a blank opening cannot begin a story`() = runTest {
        assertFailsWith<IllegalArgumentException> { DefaultBeginStory(RecordingStories(), CountingIds())(draft, "   ") }
    }

    @Test
    fun `a story always has a beat`() {
        assertFailsWith<IllegalArgumentException> { Story(StoryId("s"), StorySetup(), emptyList()) }
    }
}
