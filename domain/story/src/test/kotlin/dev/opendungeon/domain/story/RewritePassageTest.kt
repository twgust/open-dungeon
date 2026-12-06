package dev.opendungeon.domain.story

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RewritePassageTest {

    private val opening = Beat(BeatId("o"), Beat.Kind.Opening, "A moving box twitches.")
    private val read = Passage(
        PassageId("p"),
        listOf("Skippa found a rabbit hybrid."),
        listOf(opening.id),
        Passage.fingerprintOf(listOf(opening)),
    )
    private val story = Story(StoryId("s"), StorySetup(), listOf(opening), chronicle = Chronicle(listOf(read)))

    private fun passageIn(stories: InMemoryStories): Passage = stories.stored(story.id)!!.chronicle.passages.single()

    @Test
    fun `a passage rewritten is the player's own, a line per line typed`() = runTest {
        val stories = InMemoryStories(story)

        DefaultRewritePassage(stories)(story.id, read.id, "Skippa found a rabbit hybrid in a box.\n\n Named Slippa. ")

        assertEquals(listOf("Skippa found a rabbit hybrid in a box.", "Named Slippa."), passageIn(stories).lines)
        assertTrue(passageIn(stories).kept)
    }

    @Test
    fun `cleared, it keeps no lines, and it is still the player's`() = runTest {
        val stories = InMemoryStories(story)

        DefaultRewritePassage(stories)(story.id, read.id, " \n ")

        assertEquals(read.copy(lines = emptyList(), kept = true), passageIn(stories))
    }

    @Test
    fun `the same words change nothing, and nor does a passage that is gone`() = runTest {
        val stories = InMemoryStories(story)
        val rewrite = DefaultRewritePassage(stories)

        rewrite(story.id, read.id, "Skippa found a rabbit hybrid.")
        rewrite(story.id, PassageId("gone"), "Something else.")

        assertEquals(read, passageIn(stories))
        assertTrue(stories.writes.isEmpty())
    }

    @Test
    fun `a failed write says so`() = runTest {
        val stories = InMemoryStories(story).apply { fail = 1 }

        assertEquals(Outcome.Failure(StorageError.Full), DefaultRewritePassage(stories)(story.id, read.id, "Other."))
    }
}
