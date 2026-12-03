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

    private val sketch = DraftSketch("A drowned bell rings.", listOf("Maren"))

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a draft left half set up is offered back first`() {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(sketch))
        assertEquals(ChoiceStage.Reading, viewModel.state.value.stage, "nothing shows before it is known")

        viewModel.onIntent(ChoiceIntent.Open)

        assertEquals(ChoiceStage.Resume(sketch), viewModel.state.value.stage)
    }

    @Test
    fun `with no draft, setting up opens at once`() = runTest {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(draft = null))

        viewModel.effects.test {
            viewModel.onIntent(ChoiceIntent.Open)
            assertEquals(ChoiceEffect.OpenStart, awaitItem())
        }
    }

    @Test
    fun `resuming opens the draft where it was left`() = runTest {
        val viewModel = NewStoryChoiceViewModel(FixedPaths(sketch))
        viewModel.onIntent(ChoiceIntent.Open)

        viewModel.effects.test {
            viewModel.onIntent(ChoiceIntent.ResumeDraft)
            assertEquals(ChoiceEffect.OpenStart, awaitItem())
        }
    }

    @Test
    fun `starting anew lets the draft go, and stays when it cannot`() = runTest {
        val paths = FixedPaths(sketch, discards = Outcome.Failure(StorageError.Full))
        val viewModel = NewStoryChoiceViewModel(paths)
        viewModel.onIntent(ChoiceIntent.Open)

        viewModel.onIntent(ChoiceIntent.StartNew)
        assertEquals(ChoiceStage.Resume(sketch, failed = true), viewModel.state.value.stage)

        paths.discards = Outcome.Success(Unit)
        viewModel.effects.test {
            viewModel.onIntent(ChoiceIntent.StartNew)
            assertEquals(ChoiceEffect.OpenStart, awaitItem())
        }
    }
}
