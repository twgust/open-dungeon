package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.openrouter.testing.aiModel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TuneStoryTest {

    private val drafter = FakeDrafter(model = null)
    private val kept = KeptTunings()
    private val tune = DefaultTuneStory(drafter, kept)

    private fun writing(tuning: Tuning) {
        drafter.model.value = StoryModel(DraftingModel(sampled, tuning), own = false)
    }

    @Test
    fun `a sampler is kept for the story's writer, rounded to what it takes`() = runTest {
        writing(Tuning(topP = 0.9))

        assertNull(tune(salt.id, Sampler.Temperature, 1.234))
        writing(Tuning(temperature = 1.23, topP = 0.9))
        assertNull(tune(salt.id, Sampler.TopK, 199.6))

        assertEquals(
            listOf(
                sampled.id to Tuning(temperature = 1.23, topP = 0.9),
                sampled.id to Tuning(temperature = 1.23, topP = 0.9, topK = 200),
            ),
            kept.kept,
        )
        assertEquals(listOf(salt.id, salt.id), drafter.following)
    }

    @Test
    fun `a sampler let go beside where it sits unset is unset again`() = runTest {
        writing(Tuning(temperature = 1.5, topK = 40))

        tune(salt.id, Sampler.Temperature, 1.02)
        tune(salt.id, Sampler.TopK, 0.0)

        assertEquals(listOf(Tuning(topK = 40), Tuning(temperature = 1.5)), kept.kept.map { it.second })
    }

    @Test
    fun `a sampler the writer does not take, or a value it already has, changes nothing`() = runTest {
        writing(Tuning(temperature = 0.8))

        tune(salt.id, Sampler.TopP, 0.5)
        tune(salt.id, Sampler.Temperature, 0.8)

        assertEquals(emptyList(), kept.kept)
    }

    @Test
    fun `values beyond a sampler's range are kept at its end`() = runTest {
        writing(Tuning.Untouched)

        tune(salt.id, Sampler.Temperature, 9.0)

        assertEquals(listOf(Tuning(temperature = 2.0)), kept.kept.map { it.second })
    }

    @Test
    fun `nothing is tuned while no model can write`() = runTest {
        assertNull(tune(salt.id, Sampler.Temperature, 0.4))
        assertEquals(emptyList(), kept.kept)
    }

    @Test
    fun `a tuning that cannot be kept says why`() = runTest {
        writing(Tuning.Untouched)
        kept.failure = DataError.Storage(StorageError.Full)

        assertEquals(PlayFailure.Storage(StorageError.Full), tune(salt.id, Sampler.Temperature, 0.4))
    }
}

/** A model that takes temperature and top-k, but not top-p. */
private val sampled = aiModel("acme/sampled", parameters = listOf("temperature", "top_k"))
