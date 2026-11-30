package dev.opendungeon.domain.drafting

import app.cash.turbine.test
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelPricing
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.testing.FETCHED_AT
import dev.opendungeon.domain.openrouter.testing.FakeModelCatalog
import dev.opendungeon.domain.openrouter.testing.FakeModelSetup
import dev.opendungeon.domain.openrouter.testing.aiModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ResolveFillModelsTest {

    private val schema = listOf("temperature", "structured_outputs")

    private val storyteller = aiModel("acme/storyteller", parameters = schema)
    private val reader = aiModel("acme/reader", parameters = schema)
    private val quick = aiModel("acme/quick", parameters = schema)
    private val brisk = aiModel("acme/brisk", parameters = schema)
    private val nimble = aiModel("acme/nimble", parameters = schema)
    private val spare = aiModel("acme/spare", parameters = schema)

    private val noSchema = aiModel("acme/no-schema")
    private val free = aiModel("acme/free", parameters = schema, pricing = ModelPricing.Free)
    private val dear = aiModel(
        "acme/dear",
        parameters = schema,
        pricing = ModelPricing.Metered("0.000001".toBigDecimal(), "0.00002".toBigDecimal()),
    )
    private val thinker = aiModel(
        "acme/thinker",
        parameters = schema,
        reasoning = ReasoningSupport(
            mandatory = true,
            enabledByDefault = true,
            supportedEfforts = emptyList(),
            defaultEffort = null,
            supportsBudget = false,
        ),
    )
    private val moderated = aiModel("acme/moderated", parameters = schema).copy(isModerated = true)

    private val everyModel =
        listOf(storyteller, reader, quick, brisk, nimble, spare, noSchema, free, dear, thinker, moderated)

    private fun catalog(ranked: List<String>) = FakeModelCatalog(Catalog(everyModel, FETCHED_AT)).apply {
        rankingResult = { sort ->
            if (sort == ModelSort.TopWeekly) {
                Outcome.Success(ranked.map { id -> everyModel.single { it.id.value == id }.id })
            } else {
                Outcome.Success(emptyList())
            }
        }
    }

    private fun resolve(setup: FakeModelSetup, catalog: FakeModelCatalog) =
        DefaultResolveFillModels(DefaultResolveDraftingModel(setup, catalog), setup, catalog)

    @Test
    fun `the drafting model goes first, then the reader, then a few popular models that suit a quick ask`() = runTest {
        val setup = FakeModelSetup(chosen = storyteller.id, reader = reader.id)
        setup.storeTuning(storyteller.id, Tuning(temperature = 1.1))
        setup.storeTuning(brisk.id, Tuning(topP = 0.9))
        val ranked = listOf(
            "acme/no-schema",
            "acme/storyteller",
            "acme/free",
            "acme/quick",
            "acme/dear",
            "acme/thinker",
            "acme/moderated",
            "acme/reader",
            "acme/brisk",
            "acme/nimble",
            "acme/spare",
        )

        val catalog = catalog(ranked)
        val ranking = CompletableDeferred<Outcome<List<ModelId>, DataError>>().also(catalog.heldRankings::addLast)

        resolve(setup, catalog)().test {
            assertEquals(
                listOf(DraftingModel(storyteller, Tuning(temperature = 1.1)), DraftingModel(reader, Tuning.Untouched)),
                awaitItem(),
                "the player's own models take turns before the ranking is read",
            )
            ranking.complete(catalog.rankingResult(ModelSort.TopWeekly))
            assertEquals(
                listOf(
                    DraftingModel(storyteller, Tuning(temperature = 1.1)),
                    DraftingModel(reader, Tuning.Untouched),
                    DraftingModel(quick, Tuning.Untouched),
                    DraftingModel(brisk, Tuning(topP = 0.9)),
                    DraftingModel(nimble, Tuning.Untouched),
                ),
                awaitItem(),
            )
        }
    }

    @Test
    fun `no model takes a turn before the player chooses one`() = runTest {
        val setup = FakeModelSetup(reader = reader.id)

        resolve(setup, catalog(listOf("acme/quick")))().test {
            assertEquals(emptyList(), awaitItem())
            setup.choose(storyteller.id)
            assertEquals(listOf(storyteller, reader, quick), awaitItem().map(DraftingModel::model))
        }
    }

    @Test
    fun `without the ranking, the player's own models take the turns`() = runTest {
        val setup = FakeModelSetup(chosen = storyteller.id)
        val catalog = catalog(emptyList()).apply {
            rankingResult = { Outcome.Failure(DataError.Network) }
        }

        resolve(setup, catalog)().test {
            assertEquals(listOf(DraftingModel(storyteller, Tuning.Untouched)), awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun `a new tuning reaches its turn at once`() = runTest {
        val setup = FakeModelSetup(chosen = storyteller.id)
        val catalog = catalog(listOf("acme/quick"))
        val ranking = CompletableDeferred<Outcome<List<ModelId>, DataError>>().also(catalog.heldRankings::addLast)

        resolve(setup, catalog)().test {
            assertEquals(listOf(storyteller), awaitItem().map(DraftingModel::model))
            ranking.complete(catalog.rankingResult(ModelSort.TopWeekly))
            assertEquals(DraftingModel(quick, Tuning.Untouched), awaitItem().last())
            setup.storeTuning(quick.id, Tuning(temperature = 1.3))
            assertEquals(DraftingModel(quick, Tuning(temperature = 1.3)), awaitItem().last())
        }
    }
}
