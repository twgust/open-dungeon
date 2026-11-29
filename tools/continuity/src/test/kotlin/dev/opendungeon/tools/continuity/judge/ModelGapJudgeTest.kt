package dev.opendungeon.tools.continuity.judge

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.tools.continuity.FakeStructuredGenerator
import dev.opendungeon.tools.continuity.JUDGE
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ModelGapJudgeTest {

    @Test
    fun `an invention the judge itself found support for is dropped, a real one and an admission are kept`() = runTest {
        val generator = FakeStructuredGenerator(
            Outcome.Success(
                GapPayload(
                    listOf(
                        GapClaim(
                            "You saw a green phial in Mara's hand",
                            GapKind.Invented,
                            "the phial",
                            "You tell him low and plain: the green phial, Mara's hand over the cup",
                        ),
                        GapClaim("Oren said the courier did it", GapKind.Invented, "Oren's words", "wait outside"),
                        GapClaim("No idea", GapKind.Unknown, "who did it", ""),
                    ),
                ),
            ),
        )

        val result = ModelGapJudge(generator).gaps("Kael", "What Kael was given.", "His line.", JUDGE)

        assertEquals(
            listOf("Oren said the courier did it", "No idea"),
            (result as GapResult.Judged).claims.map { it.quote },
        )
        val user = generator.requests.single().messages.filterIsInstance<ChatMessage.User>().single().text
        assertTrue("What Kael was given." in user && "His line." in user)
    }
}
