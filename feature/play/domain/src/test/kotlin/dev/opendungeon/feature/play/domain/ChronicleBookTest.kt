package dev.opendungeon.feature.play.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.chronicle.CaptureEvent
import dev.opendungeon.domain.drafting.chronicle.ChronicleError
import dev.opendungeon.domain.drafting.chronicle.CondenseChronicle
import dev.opendungeon.domain.drafting.chronicle.KeepChronicle
import dev.opendungeon.domain.drafting.chronicle.ResolveSummaryModel
import dev.opendungeon.domain.drafting.chronicle.ResummarizeChronicle
import dev.opendungeon.domain.drafting.chronicle.SummaryModel
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.AddToChronicle
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.RewritePassage
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChronicleBookTest {

    private val calls = mutableListOf<String>()
    private var condensed: CompletableDeferred<Outcome<Unit, ChronicleError>> =
        CompletableDeferred(Outcome.Success(Unit))

    private val keeper = KeepChronicle { story ->
        calls += "keep ${story.value}"
        awaitCancellation()
    }

    private fun book(
        scope: TestScope,
        keep: KeepChronicle = keeper,
        models: ResolveSummaryModel =
            ResolveSummaryModel { flowOf(SummaryModel(aiModel("test/cheap", name = "cheap"), chosen = true)) },
    ): ChronicleBook = DefaultChronicleBookFactory(
        keep,
        models,
        RewritePassage { story, passage, text ->
            calls += "rewrite ${story.value} ${passage.value} $text"
            Outcome.Success(Unit)
        },
        AddToChronicle { story, text ->
            calls += "add ${story.value} $text"
            Outcome.Failure(StorageError.Full)
        },
        CaptureEvent { story ->
            calls += "capture ${story.value}"
            Outcome.Success(true)
        },
        ResummarizeChronicle { story ->
            calls += "resummarize ${story.value}"
            Outcome.Success(Unit)
        },
        CondenseChronicle { story ->
            calls += "condense ${story.value}"
            condensed.await()
        },
    ).create(scope.backgroundScope)

    @Test
    fun `nothing is done before a story is open`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this)
        book.add("A line.")
        book.condense()

        assertEquals(emptyList(), calls)
    }

    @Test
    fun `opening keeps the story's chronicle once, and says which model keeps it`() =
        runTest(UnconfinedTestDispatcher()) {
            val book = book(this)
            book.open(salt.id)
            book.open(StoryId("other"))

            assertEquals(listOf("keep salt"), calls)
            assertEquals(SummaryLine("cheap", chosen = true), book.state.value.model)
        }

    @Test
    fun `capturing and summarizing again reach their use cases`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this)
        book.open(salt.id)
        book.capture()
        book.resummarize()

        assertEquals(listOf("keep salt", "capture salt", "resummarize salt"), calls)
        assertFalse(book.state.value.busy)
    }

    @Test
    fun `condensing is busy until it ends, and its failure is said`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this)
        book.open(salt.id)
        condensed = CompletableDeferred()
        book.failures.test {
            book.condense()
            assertTrue(book.state.value.busy)
            book.condense()
            book.capture()
            book.resummarize()

            condensed.complete(Outcome.Failure(ChronicleError.Drafting(DraftingError.Unusable)))

            assertEquals(PlayFailure.Drafting(DraftingError.Unusable), awaitItem())
            assertFalse(book.state.value.busy)
        }
        assertEquals(listOf("keep salt", "condense salt"), calls)
    }

    @Test
    fun `lines are rewritten and added at any time, a failure said`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this)
        book.open(salt.id)
        book.failures.test {
            book.rewrite(PassageId("p"), "Mine.")
            book.add("More.")

            assertEquals(PlayFailure.Storage(StorageError.Full), awaitItem())
        }
        assertEquals(listOf("keep salt", "rewrite salt p Mine.", "add salt More."), calls)
    }

    @Test
    fun `a keeper that throws is reported, and play goes on`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this, keep = KeepChronicle { error("A chronicle bug") })
        book.failures.test {
            book.open(salt.id)

            assertIs<IllegalStateException>(assertIs<PlayFailure.Unexpected>(awaitItem()).cause)
        }
        assertFalse(book.state.value.busy)
    }

    @Test
    fun `no model to keep the chronicle shows none`() = runTest(UnconfinedTestDispatcher()) {
        val book = book(this, models = ResolveSummaryModel { flowOf(null) })
        book.open(salt.id)

        assertEquals(null, book.state.value.model)
    }
}
