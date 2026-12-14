package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.drafting.author.WriteAuthored
import dev.opendungeon.domain.drafting.ensemble.DefaultWriteMove
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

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

    /** Writes every authored beat as one line naming what it was asked, and keeps the asks. */
    private class RecordingAuthor : WriteAuthored {
        val asked = mutableListOf<Pair<Int, BeatAsk>>()

        override fun invoke(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> {
            asked += upTo to ask
            return flow { emit(WritingProgress.Written("authored ${upTo + 1}")) }
        }

        override fun request(story: Story, upTo: Int, ask: BeatAsk, model: DraftingModel): List<ChatMessage> =
            listOf(ChatMessage.System("read"), ChatMessage.User("the story so far"))

        val prepared = mutableListOf<Story>()

        override suspend fun prepare(story: Story, model: DraftingModel) {
            prepared += story
        }
    }

    private val author = RecordingAuthor()

    private fun writer(vararg events: TextEvent) = ScriptedTextGenerator(events.toList()).let { generator ->
        generator to DefaultWriteBeat(generator, context, DefaultWriteMove(generator), author)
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
    fun `the request goes to the chosen model, as assembled, with the player's tuning as it is`() = runTest {
        val (generator, write) = writer(done)
        val budgeted = thinker.copy(tuning = thinker.tuning.copy(reasoning = Reasoning.Budget(500)))
        val capped = drafter.copy(tuning = drafter.tuning.copy(maxTokens = 90))

        for (model in listOf(drafter, thinker, budgeted, capped)) {
            write(story.copy(style = StoryStyle(StoryStyle.Length.Short)), BeatAsk.Next(), model).toList()
        }

        val first = generator.requests.first()
        assertEquals(drafter.model, first.model)
        assertEquals(listOf(ChatMessage.User("beat 4")), first.messages)
        assertEquals("story-3", first.sessionId)
        assertEquals(
            listOf(drafter.tuning, thinker.tuning, budgeted.tuning, capped.tuning),
            generator.requests.map { it.tuning },
        )
    }

    @Test
    fun `a beat that runs past its length ends at its best break within it, and the request is cancelled`() = runTest {
        val paragraph = List(25) { "word" }.joinToString(" ") + "."
        var cancelled = true
        val generator = object : TextGenerator {
            override fun stream(request: TextRequest): Flow<TextEvent> = flow {
                emit(TextEvent.Delta("$paragraph\n\n$paragraph"))
                emit(TextEvent.Delta(" And then it goes on and on."))
                cancelled = false
                emit(done)
            }
        }
        val short = story.copy(style = StoryStyle(StoryStyle.Length.Short))

        val written = DefaultWriteBeat(
            generator,
            context,
            DefaultWriteMove(generator),
            author,
        )(short, BeatAsk.Next(), drafter).toList()

        assertEquals(WritingProgress.Written("$paragraph\n\n$paragraph"), written.last())
        assertTrue(cancelled, "Nothing is read past the end")
    }

    @Test
    fun `a beat the player's own cap cuts off ends on its last whole sentence`() = runTest {
        val (_, write) = writer(
            TextEvent.Delta("The door opens. Maren steps in and"),
            TextEvent.Completed(usage = null, cutOff = true),
        )

        assertEquals(WritingProgress.Written("The door opens."), write(story, BeatAsk.Next(), drafter).toList().last())
    }

    private val thinker
        get() = drafter.copy(
            model = drafter.model.copy(
                reasoning = ReasoningSupport(
                    mandatory = true,
                    enabledByDefault = false,
                    supportedEfforts = emptyList(),
                    defaultEffort = null,
                    supportsBudget = true,
                ),
            ),
        )

    @Test
    fun `the story's context is sent, or what the model holds beside its answer when that is less`() = runTest {
        val (_, write) = writer(done)
        val small = drafter.copy(model = drafter.model.copy(contextLength = 4_096))
        val unknown = drafter.copy(model = drafter.model.copy(contextLength = null))

        write(story, BeatAsk.Next(), drafter).toList()
        write(story, BeatAsk.Next(), small).toList()
        write(story, BeatAsk.Next(), unknown).toList()

        assertEquals(listOf(8_000, 4_096 - 114, 8_000), context.asked.map { it.third })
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

    @Test
    fun `a story told by its author has its beats written by the author, not the narrator`() = runTest {
        val (generator, write) = writer(TextEvent.Delta("unused"), done)
        val authored = story.copy(style = StoryStyle(staging = Staging.Authored))

        val written = write(authored, BeatAsk.Next(), drafter).toList()
        val again = write(authored, BeatAsk.Again(), drafter).toList()

        assertEquals(listOf(WritingProgress.Written("authored 4")), written)
        assertEquals(listOf(WritingProgress.Written("authored 3")), again)
        assertEquals(listOf(3, 2), author.asked.map { it.first })
        assertTrue(generator.requests.isEmpty(), "The narrator is never asked")
    }

    @Test
    fun `only a story told by its author has anything prepared ahead of the turn`() = runTest {
        val (_, write) = writer(done)
        val authored = story.copy(style = StoryStyle(staging = Staging.Authored))

        write.prepare(story, drafter)
        write.prepare(authored, drafter)

        assertEquals(listOf(authored), author.prepared)
    }

    @Test
    fun `what an authored beat is said to be sent is what its reader reads`() {
        val (_, write) = writer(done)
        val authored = story.copy(style = StoryStyle(staging = Staging.Authored))

        val sent = write.context(authored, BeatAsk.Next(), drafter)

        assertEquals("read", sent.instructions)
        assertEquals("the story so far", sent.text)
    }
}
