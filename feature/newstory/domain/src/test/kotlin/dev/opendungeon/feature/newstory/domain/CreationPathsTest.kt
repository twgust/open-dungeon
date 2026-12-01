package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Phrase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CreationPathsTest {

    @Test
    fun `a draft is offered back as far as it got`() = runTest {
        val begun = emptyDraft.copy(genres = listOf(Phrase.Offered("Noir"), Phrase.Own("Seaside")))
        val sketch = DefaultCreationPaths(InMemoryDraftRepository(begun)).draft()

        assertEquals(DraftSketch(listOf("Noir", "Seaside"), premise = null), sketch)
        assertNull(DefaultCreationPaths(InMemoryDraftRepository()).draft())
    }

    @Test
    fun `a draft that cannot be read counts as none`() = runTest {
        val drafts = InMemoryDraftRepository(emptyDraft).apply { failReads = 1 }

        assertNull(DefaultCreationPaths(drafts).draft())
    }

    @Test
    fun `starting anew lets the draft go`() = runTest {
        val drafts = InMemoryDraftRepository(emptyDraft)
        val paths = DefaultCreationPaths(drafts)

        assertEquals(Outcome.Success(Unit), paths.discardDraft())
        assertTrue(drafts.drafts.value.isEmpty())
        assertNull(paths.draft())
        assertEquals(Outcome.Success(Unit), paths.discardDraft(), "with none, there is nothing to let go")
    }

    @Test
    fun `a draft that cannot be read is not let go blindly`() = runTest {
        val drafts = InMemoryDraftRepository(emptyDraft).apply { failReads = 1 }

        assertEquals(Outcome.Failure(StorageError.Full), DefaultCreationPaths(drafts).discardDraft())
        assertEquals(1, drafts.drafts.value.size)
    }
}
