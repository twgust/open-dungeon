package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class CaptureEventTest {

    private suspend fun capture(
        story: Story,
        chronicler: FakeChronicler = FakeChronicler(),
        models: ResolveSummaryModel = Summarizer,
    ): Pair<InMemoryStories, Outcome<Boolean, ChronicleError>> {
        val stories = InMemoryStories(story)
        return stories to DefaultCaptureEvent(stories, models, chronicler, CountingIds())(RABBIT)
    }

    @Test
    fun `what just happened is read, the open exchange with it, into one line asked for by the player`() = runTest {
        val chronicler = FakeChronicler(linesEach = 3)
        val (stories, captured) = capture(played, chronicler)

        assertEquals(Outcome.Success(true), captured)
        assertEquals(listOf("Read o t1 n1 t2 n2."), stories.lines())
        assertEquals(listOf(1), chronicler.mosts)
        assertEquals(listOf(true), chronicler.marks)
    }

    @Test
    fun `it reads on from the last line kept, after the lines before`() = runTest {
        val first = Passage(
            PassageId("first"),
            listOf("Gus opened the box."),
            played.beats.take(3).map { it.id },
            Passage.fingerprintOf(played.beats.take(3)),
        )
        val chronicler = FakeChronicler()
        val (stories, _) = capture(played.copy(chronicle = Chronicle(listOf(first))), chronicler)

        assertEquals(listOf(listOf("t2", "n2")), chronicler.parts)
        assertEquals(listOf(listOf("Gus opened the box.")), chronicler.earlier)
        assertEquals(listOf("Gus opened the box.", "Read t2 n2."), stories.lines())
    }

    @Test
    fun `it looks back a few exchanges at most`() = runTest {
        val beats = listOf(opening("o")) + (1..20).flatMap { listOf(turn("t$it"), narration("n$it")) }
        val chronicler = FakeChronicler()
        capture(story(*beats.toTypedArray()), chronicler)

        assertEquals("t15", chronicler.parts.single().first())
    }

    @Test
    fun `nothing new since the last line asks nothing`() = runTest {
        val all =
            Passage(PassageId("all"), listOf("All."), played.beats.map { it.id }, Passage.fingerprintOf(played.beats))
        val chronicler = FakeChronicler()
        val (_, captured) = capture(played.copy(chronicle = Chronicle(listOf(all))), chronicler)

        assertEquals(Outcome.Success(false), captured)
        assertEquals(emptyList(), chronicler.parts)
    }

    @Test
    fun `a moment that turned nothing leaves its beats for the next ask`() = runTest {
        val (stories, captured) = capture(played, FakeChronicler(answer = { emptyList() }))

        assertEquals(Outcome.Success(false), captured)
        assertEquals(emptyList(), stories.stored(RABBIT)!!.chronicle.passages)
    }

    @Test
    fun `without a model it says so`() = runTest {
        val (_, captured) = capture(played, models = ResolveSummaryModel { flowOf(null) })

        assertEquals(Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel)), captured)
    }
}
