package dev.opendungeon.feature.newstory.ui.choice

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.feature.newstory.domain.CreationPaths
import dev.opendungeon.feature.newstory.domain.DraftSketch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class NewStoryChoiceViewModelTest {

    private class FixedPaths(
        var draft: DraftSketch?,
        var discards: Outcome<Unit, StorageError> = Outcome.Success(Unit),
    ) : CreationPaths {
        override suspend fun draft(): DraftSketch? = draft

        override suspend fun discardDraft(): Outcome<Unit, StorageError> = discards.also {
            if (it is Outcome.Success) draft = null
        }
    }

    private val sketch = DraftSketch(listOf("Noir"), premise = "A drowned bell rings.")

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a draft left half made is offered back before the paths`() {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(sketch))
        assertEquals(ChoiceStage.Reading, viewModel.state.value.stage, "neither question shows before it is known")

        viewModel.onIntent(ChoiceIntent.Open)

        assertEquals(ChoiceStage.Resume(sketch), viewModel.state.value.stage)
    }

    @Test
    fun `with no draft, the paths show at once`() {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(draft = null))

        viewModel.onIntent(ChoiceIntent.Open)

        assertEquals(ChoiceStage.Paths, viewModel.state.value.stage)
    }

    @Test
    fun `resuming opens the draft where it was left`() = runTest {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(sketch))
        viewModel.onIntent(ChoiceIntent.Open)

        viewModel.effects.test {
            viewModel.onIntent(ChoiceIntent.ResumeDraft)
            assertEquals(ChoiceEffect.OpenCustom, awaitItem())
        }
    }

    @Test
    fun `starting anew lets the draft go and offers the paths`() {
        val paths = FixedPaths(sketch)
        val viewModel = NewStoryChoiceViewModel(paths)
        viewModel.onIntent(ChoiceIntent.Open)

        viewModel.onIntent(ChoiceIntent.StartNew)

        assertEquals(ChoiceStage.Paths, viewModel.state.value.stage)
        assertNull(paths.draft)
    }

    @Test
    fun `a draft that cannot be let go stays offered, saying so`() {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(sketch, discards = Outcome.Failure(StorageError.Full)))
        viewModel.onIntent(ChoiceIntent.Open)

        viewModel.onIntent(ChoiceIntent.StartNew)

        assertEquals(ChoiceStage.Resume(sketch, failed = true), viewModel.state.value.stage)
    }

    @Test
    fun `each choice becomes its navigation`() = runTest {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(draft = null))

        viewModel.effects.test {
            viewModel.onIntent(ChoiceIntent.Seeded)
            assertEquals(ChoiceEffect.OpenSeeded, awaitItem())
            viewModel.onIntent(ChoiceIntent.Custom)
            assertEquals(ChoiceEffect.OpenCustom, awaitItem())
            viewModel.onIntent(ChoiceIntent.Back)
            assertEquals(ChoiceEffect.Leave, awaitItem())
        }
    }
}
