package dev.opendungeon.domain.drafting

import app.cash.turbine.test
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.testing.FETCHED_AT
import dev.opendungeon.domain.openrouter.testing.FakeModelCatalog
import dev.opendungeon.domain.openrouter.testing.FakeModelSetup
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ResolveStoryModelsTest {

    private val storyteller = aiModel("acme/storyteller")
    private val poet = aiModel("acme/poet")
    private val clerk = aiModel("acme/clerk")
    private val catalog = FakeModelCatalog(Catalog(listOf(storyteller, poet, clerk), FETCHED_AT))
    private val salt = Story(StoryId("salt"), StorySetup(), listOf(Beat(BeatId("b1"), Beat.Kind.Opening, "Rain.")))

    private fun models(setup: FakeModelSetup, stories: InMemoryStories = InMemoryStories(salt)) =
        DefaultResolveStoryModels(stories, setup, catalog)

    @Test
    fun `a story without a model of its own is written with the model for every story`() = runTest {
        val setup = FakeModelSetup(chosen = storyteller.id)
        models(setup).writer(salt.id).test {
            assertEquals(StoryModel(DraftingModel(storyteller, Tuning.Untouched), own = false), awaitItem())
        }
    }

    @Test
    fun `a story's own model writes it, as tuned, and taking it back returns to the model for every story`() = runTest {
        val stories = InMemoryStories(salt)
        val setup = FakeModelSetup(chosen = storyteller.id)
        setup.storeTuning(poet.id, Tuning(temperature = 1.2))

        models(setup, stories).writer(salt.id).test {
            assertEquals(false, awaitItem()?.own)
            stories.setModel(salt.id, poet.id)
            assertEquals(StoryModel(DraftingModel(poet, Tuning(temperature = 1.2)), own = true), awaitItem())
            stories.setModel(salt.id, null)
            assertEquals(StoryModel(DraftingModel(storyteller, Tuning.Untouched), own = false), awaitItem())
        }
    }

    @Test
    fun `a story's own model the catalog no longer offers gives way to the model for every story`() = runTest {
        val stories = InMemoryStories(salt.copy(model = ModelId("gone/model")))
        models(FakeModelSetup(chosen = storyteller.id), stories).writer(salt.id).test {
            assertEquals(storyteller, awaitItem()?.drafting?.model)
        }
    }

    @Test
    fun `with neither choice nothing writes`() = runTest {
        models(FakeModelSetup()).writer(salt.id).test { assertNull(awaitItem()) }
    }

    @Test
    fun `the writer reads, until a reader is chosen apart`() = runTest {
        val stories = InMemoryStories(salt.copy(model = poet.id))
        val setup = FakeModelSetup(chosen = storyteller.id)

        models(setup, stories).reader(salt.id).test {
            assertEquals(poet, awaitItem()?.model, "the story's own writer reads it")
            setup.chooseReader(clerk.id)
            assertEquals(clerk, awaitItem()?.model)
            setup.chooseReader(null)
            assertEquals(poet, awaitItem()?.model)
        }
    }

    @Test
    fun `a reader the catalog no longer offers gives way to the writer`() = runTest {
        val setup = FakeModelSetup(chosen = storyteller.id, reader = ModelId("gone/model"))
        models(setup).reader(salt.id).test { assertEquals(storyteller, awaitItem()?.model) }
    }
}
