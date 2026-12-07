package dev.opendungeon.domain.drafting.chronicle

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
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CondenseChronicleTest {

    private val id = StoryId("rabbit")
    private val pairs = (1..10).map { listOf(turn("t$it"), narration("n$it")) }
    private val told = pairs.map { pair ->
        val name = pair.first().id.value
        Passage(PassageId(name), listOf("Line $name."), pair.map(Beat::id), Passage.fingerprintOf(pair))
    }

    private fun stories(chronicle: List<Passage> = told) =
        InMemoryStories(Story(id, StorySetup(), pairs.flatten(), chronicle = Chronicle(chronicle)))

    private val ids = object : IdGenerator {
        private var next = 0

        override fun next(): String = "arc${++next}"
    }

    private fun condense(
        stories: InMemoryStories,
        chronicler: Chronicler = KeepChronicleTest.FakeChronicler(),
        models: ResolveSummaryModel =
            ResolveSummaryModel { flowOf(SummaryModel(aiModel("acme/cheap"), chosen = true)) },
    ) = DefaultCondenseChronicle(stories, models, chronicler, ids)

    private fun InMemoryStories.current(): List<Passage> = stored(id)!!.let { it.chronicle.current(it.beats) }

    @Test
    fun `it folds down to a few recent events under a few arcs`() = runTest {
        val stories = stories()

        assertEquals(Outcome.Success(Unit), condense(stories)(id))

        val current = stories.current()
        assertTrue(current.filterNot(Passage::arc).sumOf { it.lines.size } <= FoldRules.Condensing.eventsAbove)
        assertTrue(current.count(Passage::arc) <= FoldRules.Condensing.arcsAbove)
        assertEquals(
            listOf("Line t7.", "Line t8.", "Line t9.", "Line t10."),
            current.filterNot(Passage::arc).flatMap {
                it.lines
            },
        )
    }

    @Test
    fun `the player's own lines stay as they are`() = runTest {
        val stories = stories(
            told.mapIndexed { index, passage ->
                if (index ==
                    4
                ) {
                    passage.rewritten(listOf("Mine."))
                } else {
                    passage
                }
            },
        )

        condense(stories)(id)

        assertTrue(stories.current().any { it.kept && it.lines == listOf("Mine.") })
    }

    @Test
    fun `a short chronicle is left as it is`() = runTest {
        val stories = stories(told.take(3))

        assertEquals(Outcome.Success(Unit), condense(stories)(id))
        assertEquals(told.take(3), stories.current())
    }

    @Test
    fun `without a model it says so, and changes nothing`() = runTest {
        val stories = stories()

        val condensed = condense(stories, models = ResolveSummaryModel { flowOf(null) })(id)

        assertEquals(Outcome.Failure(ChronicleError.Drafting(DraftingError.NoModel)), condensed)
        assertEquals(told, stories.current())
    }

    @Test
    fun `a fold that fails stops it, keeping what was folded before`() = runTest {
        val stories = stories()
        var folds = 0
        val chronicler = object : Chronicler by KeepChronicleTest.FakeChronicler() {
            override suspend fun fold(
                story: StoryId,
                setup: StorySetup,
                earlier: List<String>,
                lines: List<String>,
                model: dev.opendungeon.core.model.AiModel,
            ): Outcome<String, DraftingError> =
                if (++folds == 1) Outcome.Success("Folded.") else Outcome.Failure(DraftingError.Unusable)
        }

        val condensed = condense(stories, chronicler)(id)

        assertEquals(Outcome.Failure(ChronicleError.Drafting(DraftingError.Unusable)), condensed)
        assertEquals(listOf("Folded."), stories.current().first().lines)
    }
}
