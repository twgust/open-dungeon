package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WriteBeatTest {

    /** Sends one line naming what it was asked, and keeps the asks. */
    private class RecordingContext : AssembleContext {
        val asked = mutableListOf<Triple<Int, BeatAsk, Int>>()

        override fun invoke(story: Story, upTo: Int, ask: BeatAsk, budget: Int): List<ChatMessage> {
            asked += Triple(upTo, ask, budget)
            return listOf(ChatMessage.User("beat ${upTo + 1}"))
        }
    }

    private val context = RecordingContext()

    private fun writer(vararg events: TextEvent) = ScriptedTextGenerator(events.toList()).let { generator ->
        generator to DefaultWriteBeat(generator, context)
    }

    private val done = TextEvent.Completed(usage = null, cutOff = false)

    private val story = Story(
        id = StoryId("story-3"),
        setup = StorySetup(),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "Rain falls on the salt flats."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "I lay my hand over hers."),
            Beat(BeatId("b3"), Beat.Kind.Narration, "Maren does not pull away."),
        ),
    )

    @Test
    fun `a beat streams as it is written and ends written, kept as written but trimmed`() = runTest {
        val (_, write) = writer(
            TextEvent.Delta("\n The key "),
            TextEvent.Reasoning("thinking"),
            TextEvent.Delta("is cold"),
            TextEvent.Delta("\n"),
            done,
        )

        assertEquals(
            listOf(
                WritingProgress.Writing("The key"),
                WritingProgress.Writing("The key is cold"),
                WritingProgress.Written("The key is cold"),
            ),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `a written beat carries what OpenRouter charged for it`() = runTest {
        val usage = Usage(promptTokens = 10, completionTokens = 5, cost = BigDecimal("0.0012"))
        val (_, write) = writer(TextEvent.Delta("Rain."), TextEvent.Completed(usage, cutOff = false))

        val written = write(story, BeatAsk.Next(), drafter).toList().last()
        assertEquals(WritingProgress.Written("Rain.", BigDecimal("0.0012")), written)
    }

    @Test
    fun `a model that writes nothing has written nothing usable`() = runTest {
        val (_, write) = writer(TextEvent.Delta("  \n"), done)

        assertEquals(
            listOf(WritingProgress.Failed(DraftingError.Unusable)),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `a failed request keeps its reason`() = runTest {
        val error = GenerationError.Access(DataError.Network)
        val (_, write) = writer(TextEvent.Delta("The key"), TextEvent.Failed(error))

        assertEquals(
            listOf(WritingProgress.Writing("The key"), WritingProgress.Failed(DraftingError.Generation(error))),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `the request goes to the chosen model, as assembled, asking no more than the story's length`() = runTest {
        val (generator, write) = writer(done)

        write(story, BeatAsk.Next(), drafter).toList()
        write(story.copy(style = StoryStyle(StoryStyle.Length.Long)), BeatAsk.Next(), drafter).toList()

        val (medium, long) = generator.requests
        assertEquals(drafter.model, medium.model)
        assertEquals(listOf(ChatMessage.User("beat 4")), medium.messages)
        assertEquals(drafter.tuning.copy(maxTokens = 150), medium.tuning)
        assertEquals(300, long.tuning.maxTokens)
        assertEquals("story-3", medium.sessionId)
    }

    @Test
    fun `the player's own lower cap holds`() = runTest {
        val (generator, write) = writer(done)

        write(story, BeatAsk.Next(), drafter.copy(tuning = drafter.tuning.copy(maxTokens = 90))).toList()

        assertEquals(90, generator.requests.single().tuning.maxTokens)
    }

    @Test
    fun `a model that may reason keeps the player's tuning, since reasoning shares the cap`() = runTest {
        val thinking = ReasoningSupport(
            mandatory = false,
            enabledByDefault = true,
            supportedEfforts = emptyList(),
            defaultEffort = null,
            supportsBudget = false,
        )
        val (generator, write) = writer(done)

        write(story, BeatAsk.Next(), drafter.copy(model = drafter.model.copy(reasoning = thinking))).toList()

        assertEquals(drafter.tuning, generator.requests.single().tuning)
    }

    @Test
    fun `the story's context is sent, or what the model holds beside its answer when that is less`() = runTest {
        val (_, write) = writer(done)
        val small = drafter.copy(model = drafter.model.copy(contextLength = 4_096))
        val unknown = drafter.copy(model = drafter.model.copy(contextLength = null))

        write(story, BeatAsk.Next(), drafter).toList()
        write(story, BeatAsk.Next(), small).toList()
        write(story, BeatAsk.Next(), unknown).toList()

        assertEquals(listOf(8_000, 4_096 - 150, 8_000), context.asked.map { it.third })
    }

    @Test
    fun `writing again is asked for the story before the beat it replaces, and only of a beat a model wrote`() =
        runTest {
            val (_, write) = writer(done)
            val again = BeatAsk.Again(reason = "Shorter")

            write(story, again, drafter).toList()

            assertEquals(Triple(2, again, StoryStyle.DEFAULT_CONTEXT), context.asked.single())
            val onTurn = story.copy(beats = story.beats.dropLast(1))
            assertFailsWith<IllegalArgumentException> { write(onTurn, BeatAsk.Again(), drafter).toList() }
        }

    @Test
    fun `what is sent can be read as the narrator reads it, with its tokens against its budget`() {
        val (_, write) = writer(done)

        assertEquals(
            SentContext(null, "beat 4", tokens = 2, budget = 8_000),
            write.context(story, BeatAsk.Next(), drafter),
        )
    }
}
