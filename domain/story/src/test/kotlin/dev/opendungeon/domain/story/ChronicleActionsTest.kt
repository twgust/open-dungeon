package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Adding to a chronicle, and having it summarized again. */
class ChronicleActionsTest {

    private val opening = Beat(BeatId("o"), Beat.Kind.Opening, "A moving box twitches.")
    private val turn = Beat(BeatId("t"), Beat.Kind.Turn, "I open it")
    private val read =
        Passage(PassageId("p"), listOf("Gus found a box."), listOf(opening.id), Passage.fingerprintOf(listOf(opening)))
    private val own =
        Passage(PassageId("own"), listOf("Mine."), listOf(turn.id), Passage.fingerprintOf(listOf(turn)), kept = true)
    private val arc = read.copy(id = PassageId("arc"), arc = true)
    private val story = Story(StoryId("s"), StorySetup(), listOf(opening, turn), chronicle = Chronicle(listOf(read)))

    private val ids = object : IdGenerator {
        override fun next(): String = "new"
    }

    private fun InMemoryStories.current(): List<Passage> = stored(story.id)!!.let { it.chronicle.current(it.beats) }

    @Test
    fun `lines added join the newest passage, which is the player's from then on`() = runTest {
        val stories = InMemoryStories(story)

        assertEquals(
            Outcome.Success(Unit),
            DefaultAddToChronicle(stories, ids)(story.id, " Slippa ran.\n\nGus followed. "),
        )

        assertEquals(
            listOf(read.rewritten(listOf("Gus found a box.", "Slippa ran.", "Gus followed."))),
            stories.current(),
        )
    }

    @Test
    fun `a chronicle with nothing yet starts with the player's own lines on the latest beat`() = runTest {
        val stories = InMemoryStories(story.copy(chronicle = Chronicle()))

        DefaultAddToChronicle(stories, ids)(story.id, "Slippa ran.")

        val added = stories.current().single()
        assertEquals(listOf("Slippa ran."), added.lines)
        assertEquals(listOf(turn.id), added.beats)
        assertTrue(added.kept)
    }

    @Test
    fun `blank adds nothing`() = runTest {
        val stories = InMemoryStories(story)

        DefaultAddToChronicle(stories, ids)(story.id, " \n ")

        assertEquals(listOf(read), stories.current())
    }

    @Test
    fun `summarizing again takes out every line a model wrote, and keeps the player's`() = runTest {
        val stories = InMemoryStories(story.copy(chronicle = Chronicle(listOf(arc, own))))

        assertEquals(Outcome.Success(Unit), DefaultResummarizeChronicle(stories)(story.id))

        assertEquals(listOf(own), stories.stored(story.id)!!.chronicle.passages)
    }
}
