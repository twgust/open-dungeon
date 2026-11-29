package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.tools.continuity.FakeStructuredGenerator
import dev.opendungeon.tools.continuity.SUBJECT
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertIs

class ModelPlayerTest {

    private val story = requireNotNull(StallScene.bundled("cell")).story()

    @Test
    fun `a player that types nothing is asked once more`() = runTest {
        val generator = FakeStructuredGenerator(
            Outcome.Success(PlayerTurn(StallScene.Mode.Say, "  ")),
            Outcome.Success(PlayerTurn(StallScene.Mode.Say, " Get back! ")),
        )

        val turn = ModelPlayer(generator).next(story, "stubborn", SUBJECT)

        assertEquals(PlayerTurn(StallScene.Mode.Say, "Get back!"), assertIs<Outcome.Success<PlayerTurn>>(turn).value)
        assertEquals(2, generator.requests.size)
        assertContains(generator.requests.last().messages.last().text, "That turn is empty.")
    }

    @Test
    fun `a player that types nothing twice fails`() = runTest {
        val blank = Outcome.Success(PlayerTurn(StallScene.Mode.Say, ""))
        val generator = FakeStructuredGenerator(blank, blank)

        val turn = ModelPlayer(generator).next(story, "stubborn", SUBJECT)

        assertIs<GenerationError.SchemaMismatch>(assertIs<Outcome.Failure<GenerationError>>(turn).error)
    }
}
