package dev.opendungeon.feature.models.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.cover.CoverModels
import dev.opendungeon.domain.cover.ImageModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultCoverPickerTest {

    private val seedream = ImageModel(CoverModels.DEFAULT, "Seedream 4.5", listOf("3:4"))
    private val flux = ImageModel(ModelId("bfl/flux"), "Flux", listOf("2:3"))

    private class FakeModels(var offers: Outcome<List<ImageModel>, DataError>) : CoverModels {
        override val chosen = MutableStateFlow(CoverModels.DEFAULT)
        var keeps: Outcome<Unit, DataError> = Outcome.Success(Unit)

        override suspend fun choose(id: ModelId): Outcome<Unit, DataError> =
            keeps.also { if (it is Outcome.Success) chosen.value = id }

        override suspend fun offered(): Outcome<List<ImageModel>, DataError> = offers
    }

    @Test
    fun `the painters are listed with the one in use`() = runTest(UnconfinedTestDispatcher()) {
        val picker = DefaultCoverPicker(backgroundScope, FakeModels(Outcome.Success(listOf(seedream, flux))))

        assertEquals(
            CoverPickerState(models = listOf(seedream, flux), chosen = CoverModels.DEFAULT, loading = false),
            picker.state.value,
        )
    }

    @Test
    fun `a list that cannot be had says why, and is asked for again`() = runTest(UnconfinedTestDispatcher()) {
        val models = FakeModels(Outcome.Failure(DataError.Network))
        val picker = DefaultCoverPicker(backgroundScope, models)
        assertEquals(DataError.Network, picker.state.value.failed)

        models.offers = Outcome.Success(listOf(flux))
        picker.refresh()

        assertNull(picker.state.value.failed)
        assertEquals(listOf(flux), picker.state.value.models)
    }

    @Test
    fun `choosing keeps the painter, and one that cannot be kept is taken back`() =
        runTest(UnconfinedTestDispatcher()) {
            val models = FakeModels(Outcome.Success(listOf(seedream, flux)))
            val picker = DefaultCoverPicker(backgroundScope, models)

            picker.events.test {
                picker.choose(flux.id)
                assertEquals(CoverPickerEvent.Chosen(flux.id), awaitItem())
                assertEquals(flux.id, picker.state.value.chosen)

                models.keeps = Outcome.Failure(DataError.Network)
                picker.choose(seedream.id)
                assertEquals(CoverPickerEvent.Failed(DataError.Network), awaitItem())
                assertEquals(flux.id, picker.state.value.chosen)
            }
        }
}
