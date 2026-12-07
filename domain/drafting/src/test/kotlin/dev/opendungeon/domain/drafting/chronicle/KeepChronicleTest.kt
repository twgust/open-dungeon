package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class KeepChronicleTest {

    private val id = StoryId("rabbit")

    private fun story(vararg beats: Beat, chronicle: Chronicle = Chronicle()) =
        Story(id, StorySetup(), beats.toList(), chronicle = chronicle)

    private val played = story(
        opening("o", "A moving box twitches."),
        turn("t1", "I open it"),
        narration("n1", "A rabbit hybrid shakes inside."),
        turn("t2", "I call her Slippa"),
        narration("n2", "She leans into your hand."),
    )

    /** Keeps [story]'s chronicle with [chronicler] while [block] runs, then stops. */
    private fun keep(
        story: Story,
        chronicler: FakeChronicler = FakeChronicler(),
        block: suspend TestScope.(InMemoryStories, FakeChronicler) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val stories = InMemoryStories(story)
        val keeper = DefaultKeepChronicle(stories, Writer, chronicler, CountingIds())
        val job = launch { keeper(story.id) }
        block(stories, chronicler)
        job.cancel()
    }

    private fun fingerprintOf(vararg beats: Beat) = Passage.fingerprintOf(beats.toList())

    private fun InMemoryStories.lines(): List<String> =
        stored(id)!!.let { it.chronicle.current(it.beats) }.flatMap(Passage::lines)

    @Test
    fun `each settled exchange is read in order, after the lines before it, and the latest is left to settle`() =
        keep(played) { stories, chronicler ->
            assertEquals(listOf("Read o.", "Read t1 n1."), stories.lines())
            assertEquals(listOf(emptyList(), listOf("Read o.")), chronicler.earlier)
        }

    @Test
    fun `a rewound exchange takes its lines with it, and what replaces it is read anew`() = keep(played) { stories, _ ->
        stories.save(stories.stored(id)!!.copy(beats = played.beats.take(2) + narration("n1b", "It is empty.")))
        stories.save(stories.stored(id)!!.let { it.copy(beats = it.beats + turn("t3")) })

        assertEquals(listOf("Read o.", "Read t1 n1b."), stories.lines())
    }

    @Test
    fun `a reworded beat is read again, but the player's own lines for it are kept`() {
        val own = Passage(
            PassageId("own"),
            listOf("You found Slippa."),
            listOf(played.beats[1].id, played.beats[2].id),
            Passage.fingerprintOf(played.beats.subList(1, 3)),
            kept = true,
        )
        keep(played.copy(chronicle = Chronicle(listOf(own)))) { stories, _ ->
            val reworded = played.beats.mapIndexed { index, beat -> if (index == 2) beat.edited("A cat.") else beat }
            stories.save(stories.stored(id)!!.copy(beats = reworded))

            assertEquals(listOf("Read o.", "You found Slippa."), stories.lines())
        }
    }

    @Test
    fun `a read that fails is not asked again until the story changes`() =
        keep(played, FakeChronicler(failing = setOf("o"))) { stories, chronicler ->
            stories.save(stories.stored(id)!!.copy(guide = "Faster."))
            assertEquals(1, chronicler.reads)
            assertEquals(emptyList(), stories.lines())

            chronicler.failing = emptySet()
            stories.save(stories.stored(id)!!.let { it.copy(beats = it.beats + turn("t3")) })
            assertEquals(listOf("Read o.", "Read t1 n1.", "Read t2 n2."), stories.lines())
        }

    @Test
    fun `once the lines grow long, the oldest fold into one arc, and the player's own never do`() {
        val beats = listOf(opening("o")) + (1..30).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        keep(story(*beats.toTypedArray()), FakeChronicler(linesEach = 2)) { stories, chronicler ->
            val current = stories.stored(id)!!.let { it.chronicle.current(it.beats) }
            val arcs = current.filter(Passage::arc)
            assertTrue(arcs.isNotEmpty(), "folded")
            assertTrue(current.filterNot(Passage::arc).sumOf { it.lines.size } <= DefaultKeepChronicle.FOLD_ABOVE)
            assertEquals(listOf("Fold of ${DefaultKeepChronicle.FOLD_LINES}."), arcs.first().lines)
            assertEquals(listOf("o", "t1"), arcs.first().beats.take(2).map { it.value })
            assertTrue(chronicler.folds > 0)
        }
    }

    @Test
    fun `a read decided on an older chronicle never tells a beat twice`() = runTest(UnconfinedTestDispatcher()) {
        val stories = InMemoryStories(played)
        val (t1, n1) = played.beats.subList(1, 3)
        val meanwhile =
            Passage(PassageId("meanwhile"), listOf("Meanwhile."), listOf(t1.id, n1.id), fingerprintOf(t1, n1))
        // While t1's exchange is being read, the chronicle gains lines for it: the read was decided without them.
        val chronicler = FakeChronicler(during = { exchange ->
            if (exchange.first() == t1) stories.editChronicle(id, put = listOf(meanwhile))
        })
        val job = launch { DefaultKeepChronicle(stories, Writer, chronicler, CountingIds())(id) }

        val stored = stories.stored(id)!!.chronicle.passages
        assertEquals(listOf("o", "t1", "n1"), stored.flatMap(Passage::beats).map { it.value })
        assertEquals(listOf("Read o.", "Meanwhile."), stories.lines())
        job.cancel()
    }

    @Test
    fun `passages already telling a beat twice are set right before anything folds`() {
        val beats = listOf(opening("o")) + (1..30).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        // Every exchange told twice over, as an older version could leave it.
        val twice = beats.dropLast(1).drop(1).chunked(2).flatMap { (turn, answer) ->
            listOf("a", "b").map { copy ->
                Passage(
                    PassageId("${turn.id.value}$copy"),
                    listOf("Line ${turn.id.value}$copy.", "More ${turn.id.value}$copy."),
                    listOf(turn.id, answer.id),
                    fingerprintOf(turn, answer),
                )
            }
        }
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(twice)), FakeChronicler(linesEach = 2)) { stories, _ ->
            val told = stories.stored(id)!!.chronicle.passages.flatMap(Passage::beats)
            assertEquals(told.distinct(), told)
            assertTrue(stories.stored(id)!!.chronicle.passages.any(Passage::arc), "folded")
        }
    }

    private object Writer : ResolveStoryModels {
        override fun writer(story: StoryId): Flow<StoryModel?> =
            flowOf(StoryModel(DraftingModel(aiModel("acme/storyteller"), Tuning(temperature = 1.2)), own = false))
    }

    private class CountingIds : IdGenerator {
        private var next = 0

        override fun next(): String = "p${++next}"
    }

    /** Reads each exchange as "Read <beat ids>.", [linesEach] times over, failing those that start at [failing]. */
    class FakeChronicler(
        var failing: Set<String> = emptySet(),
        private val linesEach: Int = 1,
        private val during: suspend (exchange: List<Beat>) -> Unit = {},
    ) : Chronicler {
        val earlier = mutableListOf<List<String>>()
        var reads = 0
        var folds = 0

        override suspend fun read(
            story: StoryId,
            setup: StorySetup,
            earlier: List<String>,
            exchange: List<Beat>,
            model: AiModel,
        ): Outcome<List<String>, DraftingError> {
            reads++
            this.earlier += earlier
            during(exchange)
            if (exchange.first().id.value in failing) return Outcome.Failure(DraftingError.Unusable)
            val line = exchange.joinToString(" ", prefix = "Read ", postfix = ".") { it.id.value }
            return Outcome.Success(List(linesEach) { if (it == 0) line else "$line ($it)" })
        }

        override suspend fun fold(
            story: StoryId,
            setup: StorySetup,
            lines: List<String>,
            model: AiModel,
        ): Outcome<String, DraftingError> {
            folds++
            return Outcome.Success("Fold of ${lines.size}.")
        }
    }
}
