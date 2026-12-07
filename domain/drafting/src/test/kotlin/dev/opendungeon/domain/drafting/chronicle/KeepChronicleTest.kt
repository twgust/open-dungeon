package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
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
import kotlinx.coroutines.flow.MutableStateFlow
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
        models: ResolveSummaryModel = Summarizer,
        block: suspend TestScope.(InMemoryStories, FakeChronicler) -> Unit,
    ) = runTest(UnconfinedTestDispatcher()) {
        val stories = InMemoryStories(story)
        val keeper = DefaultKeepChronicle(stories, models, chronicler, CountingIds())
        val job = launch { keeper(story.id) { working += it } }
        block(stories, chronicler)
        job.cancel()
    }

    private val working = mutableListOf<Boolean>()

    private fun InMemoryStories.lines(): List<String> =
        stored(ID)!!.let { it.chronicle.current(it.beats) }.flatMap(Passage::lines)

    private fun InMemoryStories.current(): List<Passage> = stored(ID)!!.let { it.chronicle.current(it.beats) }

    private suspend fun InMemoryStories.play(vararg beats: Beat) {
        save(stored(ID)!!.let { it.copy(beats = it.beats + beats) })
    }

    @Test
    fun `exchanges never read are read together, a line for up to three, and the latest left to settle`() =
        keep(played) { stories, chronicler ->
            assertEquals(listOf("Read o t1 n1."), stories.lines())
            assertEquals(listOf(1), chronicler.mosts)

            stories.play(turn("t3"))

            assertEquals(listOf("Read o t1 n1.", "Read t2 n2."), stories.lines())
            assertEquals(listOf(emptyList(), listOf("Read o t1 n1.")), chronicler.earlier)
        }

    @Test
    fun `a long stretch never read is read in parts, each adding a few lines`() {
        val beats = listOf(opening("o")) + (1..20).flatMap { listOf(turn("t$it"), narration("n$it")) } + turn("end")
        keep(story(*beats.toTypedArray()), FakeChronicler(linesEach = 9)) { stories, chronicler ->
            // Twenty-one exchanges: twelve at most a part, at most a line for every three.
            assertEquals(listOf(4, 3), chronicler.mosts)
            assertEquals(7, stories.lines().size)
            assertEquals(beats.dropLast(1).map(Beat::id), stories.current().flatMap(Passage::beats))
        }
    }

    @Test
    fun `a rewound exchange takes its lines with it, and what replaces it is read anew`() = keep(played) { stories, _ ->
        stories.save(stories.stored(ID)!!.copy(beats = played.beats.take(2) + narration("n1b", "It is empty.")))
        stories.play(turn("t3"))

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
            stories.save(stories.stored(ID)!!.copy(beats = reworded))

            assertEquals(listOf("Read o.", "You found Slippa."), stories.lines())
        }
    }

    @Test
    fun `a read that fails is not asked again until the story changes, and leaves the keeper idle`() =
        keep(played, FakeChronicler(failing = setOf("o"))) { stories, chronicler ->
            stories.save(stories.stored(ID)!!.copy(guide = "Faster."))
            assertEquals(1, chronicler.reads)
            assertEquals(emptyList(), stories.lines())
            assertEquals(false, working.last())

            chronicler.failing = emptySet()
            stories.play(turn("t3"))
            assertEquals(listOf("Read o t1 n1 t2 n2."), stories.lines())
        }

    @Test
    fun `it says it works while it reads, and stops saying so once nothing is left`() = keep(played) { _, _ ->
        assertEquals(listOf(true, false), working.distinctUntilChangedList())
    }

    @Test
    fun `nothing is read without a model, and choosing one starts it`() {
        val models = MutableStateFlow<SummaryModel?>(null)
        keep(played, models = ResolveSummaryModel { models }) { stories, chronicler ->
            assertEquals(0, chronicler.reads)
            assertEquals(listOf(false), working.distinctUntilChangedList())

            models.value = SummaryModel(aiModel("acme/cheap"), chosen = true)

            assertEquals(listOf("Read o t1 n1."), stories.lines())
            assertEquals(listOf("acme/cheap"), chronicler.models.map { it.id.value })
        }
    }

    @Test
    fun `past a dozen event lines the oldest fold into arcs, after the lines before them`() {
        val (beats, told) = toldStory(exchanges = 30)
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(told))) { stories, chronicler ->
            val current = stories.current()
            val arcs = current.filter(Passage::arc)
            assertEquals(4, arcs.size)
            assertEquals(listOf("Fold of 6."), arcs.first().lines)
            assertTrue(current.filterNot(Passage::arc).sumOf { it.lines.size } <= FoldRules.Keeping.eventsAbove)
            assertEquals(listOf(emptyList(), listOf("Fold of 6.")), chronicler.foldEarlier.take(2))
        }
    }

    @Test
    fun `once arcs pile up the oldest fold again, so the chronicle stays short however long the story`() {
        val (beats, told) = toldStory(exchanges = 90)
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(told))) { stories, _ ->
            val current = stories.current()
            assertTrue(current.count(Passage::arc) <= FoldRules.Keeping.arcsAbove, "${current.count(Passage::arc)}")
            assertTrue(current.any { it.lines == listOf("Fold of 3.") }, "arcs folded into one")
            assertTrue(current.sumOf { it.lines.size } <= 20, "${current.sumOf { it.lines.size }} lines")
        }
    }

    @Test
    fun `the player's own lines never fold, and fold only with those around them they never break`() {
        val (beats, told) = toldStory(exchanges = 20)
        val kept = told.mapIndexed { index, passage -> if (index == 3) passage.rewritten(listOf("Mine.")) else passage }
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(kept))) { stories, _ ->
            val current = stories.current()
            assertTrue(current.any { it.kept && it.lines == listOf("Mine.") })
            // The opening and the three after it are too few to fold, so the first arc starts after the player's line.
            assertEquals(listOf(false, false, false, false, true), current.take(5).map(Passage::kept))
            assertTrue(current[5].arc)
        }
    }

    @Test
    fun `a read decided on an older chronicle never tells a beat twice`() = runTest(UnconfinedTestDispatcher()) {
        val stories = InMemoryStories(played)
        val (t1, n1) = played.beats.subList(1, 3)
        val meanwhile = Passage(
            PassageId("meanwhile"),
            listOf("Meanwhile."),
            listOf(t1.id, n1.id),
            Passage.fingerprintOf(listOf(t1, n1)),
        )
        // While t1's exchange is being read, the chronicle gains lines for it: the read was decided without them.
        val chronicler = FakeChronicler(during = { part ->
            if (t1 in part && stories.stored(ID)!!.chronicle.passages.none { it.id == meanwhile.id }) {
                stories.editChronicle(ID, put = listOf(meanwhile))
            }
        })
        val job = launch { DefaultKeepChronicle(stories, Summarizer, chronicler, CountingIds())(ID) }

        val stored = stories.stored(ID)!!.chronicle.passages
        val told = stored.flatMap(Passage::beats).map { it.value }
        assertEquals(told.distinct(), told)
        assertEquals(setOf("o", "t1", "n1"), told.toSet())
        assertEquals(listOf("Read o.", "Meanwhile."), stories.lines())
        job.cancel()
    }

    @Test
    fun `passages already telling a beat twice are set right before anything folds`() {
        val (beats, told) = toldStory(exchanges = 30, linesEach = 2)
        val twice = told + told.map { it.copy(id = PassageId("${it.id.value}b")) }
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(twice))) { stories, _ ->
            val all = stories.stored(ID)!!.chronicle.passages.flatMap(Passage::beats)
            assertEquals(all.distinct(), all)
            assertTrue(stories.stored(ID)!!.chronicle.passages.any(Passage::arc), "folded")
        }
    }

    /** A story of [exchanges] after its opening, each told by a passage of [linesEach] lines; the opening is not. */
    private fun toldStory(exchanges: Int, linesEach: Int = 1): Pair<List<Beat>, List<Passage>> {
        val pairs = (1..exchanges).map { listOf(turn("t$it"), narration("n$it")) }
        val beats = listOf(opening("o")) + pairs.flatten() + turn("end")
        val told = pairs.map { pair ->
            val name = pair.first().id.value
            Passage(
                PassageId(name),
                List(linesEach) { "Line $name.$it" },
                pair.map(Beat::id),
                Passage.fingerprintOf(pair),
            )
        }
        return beats to told
    }

    private fun List<Boolean>.distinctUntilChangedList(): List<Boolean> =
        fold(emptyList()) { kept, next -> if (kept.lastOrNull() == next) kept else kept + next }

    private object Summarizer : ResolveSummaryModel {
        override fun invoke(story: StoryId) = flowOf(SummaryModel(aiModel("acme/storyteller"), chosen = false))
    }

    private class CountingIds : IdGenerator {
        private var next = 0

        override fun next(): String = "p${++next}"
    }

    /**
     * Reads each part as "Read <beat ids>.", as many lines as asked up to [linesEach], failing those that start at
     * [failing]; folds as "Fold of <lines>.".
     */
    class FakeChronicler(
        var failing: Set<String> = emptySet(),
        private val linesEach: Int = 1,
        private val during: suspend (part: List<Beat>) -> Unit = {},
    ) : Chronicler {
        val earlier = mutableListOf<List<String>>()
        val foldEarlier = mutableListOf<List<String>>()
        val mosts = mutableListOf<Int>()
        val models = mutableListOf<AiModel>()
        var reads = 0
        var folds = 0

        override suspend fun read(
            story: StoryId,
            setup: StorySetup,
            earlier: List<String>,
            part: List<Beat>,
            most: Int,
            model: AiModel,
        ): Outcome<List<String>, DraftingError> {
            reads++
            this.earlier += earlier
            mosts += most
            models += model
            during(part)
            if (part.first().id.value in failing) return Outcome.Failure(DraftingError.Unusable)
            val line = part.joinToString(" ", prefix = "Read ", postfix = ".") { it.id.value }
            return Outcome.Success(List(minOf(linesEach, most)) { if (it == 0) line else "$line ($it)" })
        }

        override suspend fun fold(
            story: StoryId,
            setup: StorySetup,
            earlier: List<String>,
            lines: List<String>,
            model: AiModel,
        ): Outcome<String, DraftingError> {
            folds++
            foldEarlier += earlier
            return Outcome.Success("Fold of ${lines.size}.")
        }
    }

    private companion object {
        val ID = StoryId("rabbit")

        fun story(vararg beats: Beat, chronicle: Chronicle = Chronicle()) =
            Story(ID, StorySetup(), beats.toList(), chronicle = chronicle)
    }
}
