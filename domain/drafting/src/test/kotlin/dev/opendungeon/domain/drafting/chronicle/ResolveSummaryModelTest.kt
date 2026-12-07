package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.testing.FakeModelCatalog
import dev.opendungeon.domain.openrouter.testing.FakeModelSetup
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class ResolveSummaryModelTest {

    private val writer = aiModel("acme/storyteller")
    private val cheap = aiModel("acme/cheap")
    private val catalog = FakeModelCatalog(Catalog(listOf(writer, cheap), Instant.fromEpochSeconds(0)))
    private val story = StoryId("s")

    private val writers = object : ResolveStoryModels {
        override fun writer(story: StoryId): Flow<StoryModel?> =
            flowOf(StoryModel(DraftingModel(writer, Tuning.Untouched), own = false))
    }

    private fun resolve(summary: ModelId?) =
        DefaultResolveSummaryModel(writers, FakeModelSetup(summary = summary), catalog)(story)

    @Test
    fun `the model chosen for summaries keeps them`() = runTest {
        assertEquals(SummaryModel(cheap, chosen = true), resolve(cheap.id).first())
    }

    @Test
    fun `with none chosen, or one no longer offered, the story's own model keeps them`() = runTest {
        assertEquals(SummaryModel(writer, chosen = false), resolve(null).first())
        assertEquals(SummaryModel(writer, chosen = false), resolve(ModelId("gone/model")).first())
    }
}
