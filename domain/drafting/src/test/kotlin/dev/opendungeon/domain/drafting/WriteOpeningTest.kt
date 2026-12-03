package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.DataError
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WriteOpeningTest {

    private fun opening(vararg events: TextEvent) = ScriptedTextGenerator(events.toList()).let { generator ->
        generator to DefaultWriteOpening(generator, BundledNamingGuide())
    }

    private val done = TextEvent.Completed(usage = null, cutOff = false)

    private val castDraft = fullDraft.copy(
        cast = listOf(
            Character(
                id = CharacterId("maren"),
                role = "reliquary keeper",
                name = "Maren Kask",
                features = listOf(Feature("ink-stained fingers"), Feature("a coat two winters too thin")),
                wants = "To buy back the relic her brother sold",
                habits = listOf(Habit("counts the coins twice", "when she is lying")),
                voice = Voice(examples = listOf("Saints don't haggle. I do.")),
                secret = Secret.Sealed("She forged the relic herself"),
            ),
        ),
    )

    @Test
    fun `a fresh opening streams as it is written and ends written`() = runTest {
        val (_, write) = opening(
            TextEvent.Delta("\n Rain "),
            TextEvent.Reasoning("thinking"),
            TextEvent.Delta("falls."),
            TextEvent.Delta("\n"),
            done,
        )

        assertEquals(
            listOf(
                WritingProgress.Writing("Rain"),
                WritingProgress.Writing("Rain falls."),
                WritingProgress.Written("Rain falls."),
            ),
            write(castDraft, drafter).toList(),
        )
    }

    @Test
    fun `a model that writes nothing has written nothing usable`() = runTest {
        val (_, write) = opening(TextEvent.Delta("  \n"), done)

        assertEquals(listOf(WritingProgress.Failed(DraftingError.Unusable)), write(castDraft, drafter).toList())
    }

    @Test
    fun `a failed request keeps its reason`() = runTest {
        val error = GenerationError.Access(DataError.InsufficientCredits("broke"))
        val (_, write) = opening(TextEvent.Delta("Rain"), TextEvent.Failed(error))

        assertEquals(
            listOf(
                WritingProgress.Writing("Rain"),
                WritingProgress.Failed(DraftingError.Generation(error)),
            ),
            write(castDraft, drafter).toList(),
        )
    }

    @Test
    fun `the request goes to the chosen model, tuned, in the draft's session`() = runTest {
        val (generator, write) = opening(done)

        write(castDraft, drafter).toList()

        val request = generator.requests.single()
        assertEquals(drafter.model, request.model)
        assertEquals(drafter.tuning, request.tuning)
        assertEquals("draft-7", request.sessionId)
    }

    @Test
    fun `the opening reads every card whole, its secret too`() {
        val prompt = OpeningPrompt(BundledNamingGuide())
            .messages(castDraft)
            .transcript()

        assertTrue("forged" in prompt)
    }

    @Test
    fun `the prompt for a fresh opening`() {
        val prompt = OpeningPrompt(BundledNamingGuide())

        assertGolden("opening-fresh", prompt.messages(castDraft).transcript())
    }

    @Test
    fun `the prompt for a bare draft says only what was set up`() {
        val prompt = OpeningPrompt(BundledNamingGuide())

        assertGolden("opening-bare", prompt.messages(StoryDraft(DraftId("bare"))).transcript())
    }
}
