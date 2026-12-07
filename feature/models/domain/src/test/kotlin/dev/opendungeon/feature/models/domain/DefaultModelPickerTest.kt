package dev.opendungeon.feature.models.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelPricing
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.testing.FETCHED_AT
import dev.opendungeon.domain.openrouter.testing.FakeModelCatalog
import dev.opendungeon.domain.openrouter.testing.FakeModelSetup
import dev.opendungeon.domain.openrouter.testing.FakeStorytellingModels
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultModelPickerTest {

    private val hermes = aiModel(
        "nous/hermes-4-405b",
        name = "Hermes 4 405B",
        parameters = listOf("temperature", "tools"),
        description = "Frontier reasoning, open weights",
    )
    private val gemma = aiModel(
        "google/gemma-3-27b-it:free",
        name = "Gemma 3 27B (free)",
        pricing = ModelPricing.Free,
        contextLength = 96_000,
        inputs = setOf("text", "image"),
    )
    private val gemini = aiModel(
        "google/gemini-3-pro",
        name = "Gemini 3 Pro",
        contextLength = 1_048_576,
        inputs = setOf("text", "image", "audio", "file"),
        parameters = listOf("tools"),
    )
    private val models = listOf(hermes, gemma, gemini)

    private class FixedClock(private val now: Instant) : Clock {
        override fun now(): Instant = now
    }

    private fun TestScope.picker(
        catalog: FakeModelCatalog = FakeModelCatalog(Catalog(models, FETCHED_AT)),
        setup: FakeModelSetup = FakeModelSetup(),
        now: Instant = FETCHED_AT + 1.hours,
        stories: InMemoryStories = InMemoryStories(salt),
        storytelling: FakeStorytellingModels = FakeStorytellingModels(),
    ) = DefaultModelPicker(backgroundScope, catalog, setup, stories, storytelling, FixedClock(now))

    private val salt = Story(StoryId("salt"), StorySetup(), listOf(Beat(BeatId("b1"), Beat.Kind.Opening, "Rain.")))

    private fun PickerState.ids() = models.map { it.id.value }

    @Test
    fun `a fresh catalog shows at once and is not fetched again`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT))
        val state = picker(catalog).state.value

        assertEquals(CatalogStatus.Ready, state.catalog)
        assertEquals(listOf(gemma, hermes, gemini), state.models)
        assertEquals(3, state.total)
        assertEquals(listOf("image", "audio", "file"), state.inputModalities)
        assertEquals(0, catalog.refreshes)
    }

    @Test
    fun `opens on the storytelling models, every model one toggle away`() = runTest(UnconfinedTestDispatcher()) {
        val storytelling = FakeStorytellingModels(pick = { setOf(gemini.id, gemma.id) })
        val picker = picker(storytelling = storytelling)

        assertFalse(picker.state.value.showsEveryModel)
        assertEquals(listOf(gemma, gemini), picker.state.value.models)
        assertEquals(2, picker.state.value.total)

        picker.toggleEveryModel()
        assertTrue(picker.state.value.showsEveryModel)
        assertEquals(listOf(gemma, hermes, gemini), picker.state.value.models)
        assertEquals(3, picker.state.value.total)

        picker.toggleEveryModel()
        assertEquals(listOf(gemma, gemini), picker.state.value.models)
    }

    @Test
    fun `the chosen model stays listed though it is no storyteller`() = runTest(UnconfinedTestDispatcher()) {
        val picker = picker(
            setup = FakeModelSetup(chosen = hermes.id),
            storytelling = FakeStorytellingModels(pick = { setOf(gemini.id) }),
        )

        assertEquals(listOf(hermes, gemini), picker.state.value.models)
        assertEquals(hermes.id, picker.state.value.chosen)
    }

    @Test
    fun `the list waits for the storytelling models, while every model is at hand`() =
        runTest(UnconfinedTestDispatcher()) {
            val storytelling = FakeStorytellingModels()
            val picked = CompletableDeferred<Set<ModelId>>().also(storytelling.held::addLast)
            val picker = picker(storytelling = storytelling)

            assertEquals(CatalogStatus.Loading, picker.state.value.catalog)
            picker.toggleEveryModel()
            assertEquals(CatalogStatus.Ready, picker.state.value.catalog)
            picker.toggleEveryModel()

            picked.complete(setOf(hermes.id))
            assertEquals(CatalogStatus.Ready, picker.state.value.catalog)
            assertEquals(listOf(hermes), picker.state.value.models)
        }

    @Test
    fun `cheapest output comes first, input price breaks ties, unknown prices go last`() =
        runTest(UnconfinedTestDispatcher()) {
            fun metered(input: String, output: String) =
                ModelPricing.Metered(input.toBigDecimal(), output.toBigDecimal())
            val router = aiModel("openrouter/auto", pricing = ModelPricing.Dynamic)
            val dear = aiModel("a/dear-output", pricing = metered("0.0000001", "0.00001"))
            val cheapOut = aiModel("a/cheap-output", pricing = metered("0.000005", "0.000001"))
            val cheapBoth = aiModel("a/cheap-both", pricing = metered("0.0000001", "0.000001"))
            val free = aiModel("a/free", pricing = ModelPricing.Free)
            val catalog = FakeModelCatalog(Catalog(listOf(router, dear, cheapOut, cheapBoth, free), FETCHED_AT))

            assertEquals(
                listOf(free, cheapBoth, cheapOut, dear, router),
                picker(catalog).state.value.models,
            )
        }

    @Test
    fun `a catalog older than a day is fetched again on opening`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT))

        picker(catalog, now = FETCHED_AT + 25.hours)

        assertEquals(1, catalog.refreshes)
    }

    @Test
    fun `without a catalog it loads, and a failure shows in place of the list`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog()
        val answer = catalog.hold()
        val picker = picker(catalog)
        assertEquals(CatalogStatus.Loading, picker.state.value.catalog)
        assertTrue(picker.state.value.isRefreshing)

        answer.complete(Outcome.Failure(DataError.Network))

        assertEquals(CatalogStatus.Missing(DataError.Network), picker.state.value.catalog)
        assertFalse(picker.state.value.isRefreshing)
        catalog.refreshResult = Outcome.Success(models)
        picker.refresh()
        assertEquals(CatalogStatus.Ready, picker.state.value.catalog)
    }

    @Test
    fun `a failed refresh over a catalog keeps it and says so`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT)).apply {
            refreshResult = Outcome.Failure(DataError.RateLimited("Slow down"))
        }
        val picker = picker(catalog)

        picker.events.test {
            picker.refresh()

            assertEquals(PickerEvent.Failed(DataError.RateLimited("Slow down")), awaitItem())
        }
        assertEquals(3, picker.state.value.models.size)
    }

    @Test
    fun `a refresh while one runs is ignored`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT))
        val answer = catalog.hold()
        val picker = picker(catalog)

        picker.refresh()
        picker.refresh()
        answer.complete(Outcome.Success(models))

        assertEquals(1, catalog.refreshes)
    }

    @Test
    fun `search matches every word in name, id or description, ignoring case`() = runTest(UnconfinedTestDispatcher()) {
        val picker = picker()

        picker.search("GOOGLE  free")
        assertEquals(listOf(gemma.id.value), picker.state.value.ids())
        picker.search("open weights")
        assertEquals(listOf(hermes.id.value), picker.state.value.ids())
        picker.search("nothing like this")
        assertEquals(emptyList(), picker.state.value.ids())
        assertEquals(3, picker.state.value.total)
    }

    @Test
    fun `filters narrow the list and toggle back`() = runTest(UnconfinedTestDispatcher()) {
        val picker = picker()

        picker.toggleFreeOnly()
        assertEquals(listOf(gemma.id.value), picker.state.value.ids())
        picker.toggleFreeOnly()

        picker.toggleTools()
        assertEquals(listOf(hermes.id.value, gemini.id.value), picker.state.value.ids())
        picker.toggleTools()

        picker.toggleInput("image")
        assertEquals(listOf(gemma.id.value, gemini.id.value), picker.state.value.ids())
        picker.toggleInput("audio")
        assertEquals(listOf(gemini.id.value), picker.state.value.ids(), "every picked input must be read")
        picker.toggleInput("image")
        picker.toggleInput("audio")

        picker.toggleContext(32_000)
        picker.toggleContext(128_000)
        assertEquals(listOf(hermes.id.value, gemini.id.value), picker.state.value.ids())
        picker.toggleContext(128_000)
        assertEquals(3, picker.state.value.models.size)
    }

    @Test
    fun `a sort shows at once, is ranked by OpenRouter once, and lists models it left out last`() =
        runTest(UnconfinedTestDispatcher()) {
            val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT))
            val ranking = CompletableDeferred<Outcome<List<ModelId>, DataError>>().also(catalog.heldRankings::addLast)
            val picker = picker(catalog)

            picker.sortBy(ModelSort.TopWeekly)
            assertEquals(ModelSort.TopWeekly, picker.state.value.sort)
            assertTrue(picker.state.value.isSorting)
            assertEquals(listOf(gemma, hermes, gemini), picker.state.value.models, "the old order until ranked")

            ranking.complete(Outcome.Success(listOf(gemini.id, hermes.id)))
            assertFalse(picker.state.value.isSorting)
            assertEquals(listOf(gemini, hermes, gemma), picker.state.value.models)

            picker.sortBy(null)
            picker.sortBy(ModelSort.TopWeekly)
            assertEquals(listOf(ModelSort.TopWeekly), catalog.rankedSorts)
            assertEquals(listOf(gemini, hermes, gemma), picker.state.value.models)
        }

    @Test
    fun `a sort OpenRouter could not rank goes back to the last one that worked`() =
        runTest(UnconfinedTestDispatcher()) {
            val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT)).apply {
                rankingResult = { sort ->
                    if (sort ==
                        ModelSort.Newest
                    ) {
                        Outcome.Success(listOf(gemma.id))
                    } else {
                        Outcome.Failure(DataError.Network)
                    }
                }
            }
            val picker = picker(catalog)
            picker.sortBy(ModelSort.Newest)

            picker.events.test {
                picker.sortBy(ModelSort.Latency)

                assertEquals(PickerEvent.Failed(DataError.Network), awaitItem())
            }
            assertEquals(ModelSort.Newest, picker.state.value.sort)
            assertEquals(gemma, picker.state.value.models.first())
        }

    @Test
    fun `a new catalog drops the rankings and ranks the current sort again`() = runTest(UnconfinedTestDispatcher()) {
        val catalog = FakeModelCatalog(Catalog(models, FETCHED_AT)).apply {
            rankingResult = { Outcome.Success(listOf(gemma.id)) }
        }
        val picker = picker(catalog)
        picker.sortBy(ModelSort.Newest)

        catalog.fetchedAt = FETCHED_AT + 2.hours
        catalog.refreshResult = Outcome.Success(models)
        picker.refresh()

        assertEquals(listOf(ModelSort.Newest, ModelSort.Newest), catalog.rankedSorts)
    }

    @Test
    fun `a choice shows at once and is reported once stored`() = runTest(UnconfinedTestDispatcher()) {
        val setup = FakeModelSetup().apply { heldChoice = CompletableDeferred() }
        val picker = picker(setup = setup)

        picker.events.test {
            picker.choose(gemma.id)
            assertEquals(gemma.id, picker.state.value.chosen)

            setup.heldChoice?.complete(Unit)
            assertEquals(PickerEvent.Chosen(gemma.id, tunable = true), awaitItem())
        }
        assertEquals(gemma.id, picker.state.value.chosen)
    }

    @Test
    fun `a choice the device cannot store is taken back`() = runTest(UnconfinedTestDispatcher()) {
        val setup = FakeModelSetup(chosen = hermes.id).apply { failure = DataError.Storage(StorageError.Full) }
        val picker = picker(setup = setup)

        picker.events.test {
            picker.choose(gemma.id)

            assertEquals(PickerEvent.Failed(DataError.Storage(StorageError.Full)), awaitItem())
        }
        assertEquals(hermes.id, picker.state.value.chosen)
    }

    @Test
    fun `choosing for writing offers nothing to fall back on`() = runTest(UnconfinedTestDispatcher()) {
        val picker = picker(setup = FakeModelSetup(chosen = hermes.id))

        val state = picker.state.value
        assertEquals(ModelPurpose.Writing, state.purpose)
        assertEquals(hermes.id, state.chosen)
        assertEquals(null, state.fallback)
        picker.useFallback()
        assertEquals(hermes.id, picker.state.value.chosen, "writing has no fallback to go back to")
    }

    @Test
    fun `a story's own model is kept with the story, and falls back on the model for every story`() =
        runTest(UnconfinedTestDispatcher()) {
            val stories = InMemoryStories(salt)
            val picker = picker(setup = FakeModelSetup(chosen = hermes.id), stories = stories)
            picker.pickFor(ModelPurpose.Story(salt.id))

            assertEquals(Fallback.EveryStory("Hermes 4 405B"), picker.state.value.fallback)
            assertEquals(null, picker.state.value.chosen)
            picker.events.test {
                picker.choose(gemini.id)
                assertEquals(PickerEvent.Chosen(gemini.id, tunable = false), awaitItem())
            }
            assertEquals(gemini.id, stories.stored(salt.id)?.model)
            assertEquals(gemini.id, picker.state.value.chosen)

            picker.useFallback()
            assertEquals(null, stories.stored(salt.id)?.model)
            assertEquals(null, picker.state.value.chosen)
        }

    @Test
    fun `a story's model that cannot be stored is taken back`() = runTest(UnconfinedTestDispatcher()) {
        val stories = InMemoryStories(salt).apply { fail = 1 }
        val picker = picker(stories = stories)
        picker.pickFor(ModelPurpose.Story(salt.id))

        picker.events.test {
            picker.choose(gemini.id)
            assertEquals(PickerEvent.Failed(DataError.Storage(StorageError.Full)), awaitItem())
        }
        assertEquals(null, picker.state.value.chosen)
    }

    @Test
    fun `the summary model is kept apart from the writing one, and falls back on the story's own`() =
        runTest(UnconfinedTestDispatcher()) {
            val setup = FakeModelSetup(chosen = hermes.id)
            val picker = picker(setup = setup)
            picker.pickFor(ModelPurpose.Summary)

            assertEquals(Fallback.StoryModel, picker.state.value.fallback)
            assertEquals(null, picker.state.value.chosen)
            picker.events.test {
                picker.choose(gemma.id)
                assertEquals(PickerEvent.Chosen(gemma.id, tunable = false), awaitItem())
            }
            assertEquals(gemma.id, setup.summaryModel.first())
            assertEquals(hermes.id, setup.chosenModel.first())

            picker.useFallback()
            assertEquals(null, setup.summaryModel.first())
            assertEquals(null, picker.state.value.chosen)
        }
}
