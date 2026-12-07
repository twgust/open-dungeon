package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResummarizeChronicleTest {

    private suspend fun resummarize(
        story: Story,
        chronicler: FakeChronicler = FakeChronicler(),
        models: ResolveSummaryModel = Summarizer,
    ): Pair<InMemoryStories, Outcome<Unit, ChronicleError>> {
        val stories = InMemoryStories(story)
        return stories to DefaultResummarizeChronicle(stories, models, chronicler, CountingIds())(RABBIT)
    }

    @Test
    fun `the settled story is read again in order, after the lines before, a line for up to three exchanges`() =
        runTest {
            val chronicler = FakeChronicler()
            val (stories, done) = resummarize(played.copy(beats = played.beats + turn("t3")), chronicler)

            assertEquals(Outcome.Success(Unit), done)
            assertEquals(listOf("Read o t1 n1 t2 n2."), stories.lines())
            assertEquals(listOf(1), chronicler.mosts)
            assertEquals(listOf(false), chronicler.marks)
        }

    @Test
    fun `a long story is read in parts, each adding a few lines`() = runTest {
        val beats = listOf(opening("o")) + (1..20).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        val chronicler = FakeChronicler(linesEach = 9)
        val (stories, _) = resummarize(story(*beats.toTypedArray()), chronicler)

        // Twenty-one exchanges: twelve at most a part, at most a line for every three.
        assertEquals(listOf(4, 3), chronicler.mosts)
        assertEquals(7, stories.lines().size)
        assertEquals(beats.dropLast(1).map(Beat::id), stories.current().flatMap(Passage::beats))
    }

    @Test
    fun `the model's lines are read anew, the player's own kept`() = runTest {
        val (beats, told) = toldStory(exchanges = 4)
        val kept = told.mapIndexed { index, passage -> if (index == 1) passage.rewritten(listOf("Mine.")) else passage }
        val (stories, _) = resummarize(story(*beats.toTypedArray(), chronicle = Chronicle(kept)))

        assertEquals(listOf("Read o t1 n1.", "Mine.", "Read t3 n3 t4 n4."), stories.lines())
    }

    @Test
    fun `past a dozen event lines the oldest fold into arcs, after the lines before them`() = runTest {
        val beats = listOf(opening("o")) + (1..60).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        val chronicler = FakeChronicler(linesEach = 9)
        val (stories, _) = resummarize(story(*beats.toTypedArray()), chronicler)

        val current = stories.current()
        assertTrue(current.filterNot(Passage::arc).sumOf { it.lines.size } <= FoldRules.Keeping.eventsAbove)
        assertTrue(current.any(Passage::arc))
        assertTrue(chronicler.foldEarlier.any { it.isNotEmpty() }, "a later fold sees the lines before it")
    }

    @Test
    fun `once arcs pile up the oldest fold again, so it stays short however long the story`() = runTest {
        val beats = listOf(opening("o")) + (1..300).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        val (stories, _) = resummarize(story(*beats.toTypedArray()), FakeChronicler(linesEach = 9))

        val current = stories.current()
        assertTrue(current.count(Passage::arc) <= FoldRules.Keeping.arcsAbove, "${current.count(Passage::arc)}")
        assertTrue(current.sumOf { it.lines.size } <= 20, "${current.sumOf { it.lines.size }} lines")
    }

    @Test
    fun `without a model it says so, and changes nothing`() = runTest {
        val (beats, told) = toldStory(exchanges = 2)
        val (stories, done) = resummarize(
            story(*beats.toTypedArray(), chronicle = Chronicle(told)),
            models = ResolveSummaryModel { flowOf(null) },
        )

        assertEquals(Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel)), done)
        assertEquals(told, stories.current())
    }

    @Test
    fun `a read that fails stops it, and says why`() = runTest {
        val (stories, done) = resummarize(
            played.copy(beats = played.beats + turn("t3")),
            FakeChronicler(failing = setOf("o")),
        )

        assertEquals(Outcome.Failure(ChronicleError.Drafting(DraftingError.Unusable)), done)
        assertEquals(emptyList(), stories.lines())
    }

    @Test
    fun `a part already told by a fresh passage is never told twice`() = runTest {
        val existing =
            Passage(
                PassageId("x"),
                listOf("Old."),
                listOf(played.beats[0].id),
                Passage.fingerprintOf(played.beats.take(1)),
            )
        val (stories, _) = resummarize(
            played.copy(beats = played.beats + turn("t3"), chronicle = Chronicle(listOf(existing))),
        )

        val told = stories.stored(RABBIT)!!.chronicle.passages.flatMap(Passage::beats)
        assertEquals(told.distinct(), told)
    }
}
