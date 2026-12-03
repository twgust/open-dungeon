package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.StoryDraft
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CreationPathsTest {

    private val draft = StoryDraft(
        DraftId("d"),
        essentials = "A salt town on the border.\n\nYou owe the wardens.",
        protagonist = Character(CharacterId("you"), name = "Ilse"),
        cast = listOf(Character(CharacterId("m"), name = "Maren"), Character(CharacterId("n"), role = "a ferryman")),
    )

    @Test
    fun `a draft is recognised by the first line of its essentials and its people's names`() = runTest {
        val paths = DefaultCreationPaths(InMemoryDrafts(draft))

        assertEquals(DraftSketch("A salt town on the border.", listOf("Ilse", "Maren")), paths.draft())
    }

    @Test
    fun `no draft, or one that cannot be read, is none`() = runTest {
        assertNull(DefaultCreationPaths(InMemoryDrafts()).draft())
        val unreadable = InMemoryDrafts(draft).apply { reads.count = 1 }
        assertNull(DefaultCreationPaths(unreadable).draft())
    }

    @Test
    fun `letting a draft go discards it`() = runTest {
        val drafts = InMemoryDrafts(draft)
        val paths = DefaultCreationPaths(drafts)

        assertEquals(Outcome.Success(Unit), paths.discardDraft())
        assertEquals(emptyMap(), drafts.drafts.value)
        drafts.reads.count = 1
        assertEquals(Outcome.Failure(StorageError.Full), paths.discardDraft())
    }
}
