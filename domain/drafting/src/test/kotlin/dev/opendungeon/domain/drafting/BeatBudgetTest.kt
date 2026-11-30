package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.ReasoningEffort
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.story.StoryStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BeatBudgetTest {

    private fun support(mandatory: Boolean = false, byDefault: Boolean = false) = ReasoningSupport(
        mandatory = mandatory,
        enabledByDefault = byDefault,
        supportedEfforts = listOf(ReasoningEffort("high"), ReasoningEffort("low")),
        defaultEffort = ReasoningEffort("low"),
        supportsBudget = false,
    )

    private fun reasoner(support: ReasoningSupport, reasoning: Reasoning? = null) = drafter.copy(
        model = drafter.model.copy(reasoning = support),
        tuning = drafter.tuning.copy(reasoning = reasoning),
    )

    @Test
    fun `each length is a ceiling on what the player reads of a beat`() {
        assertEquals(
            listOf(100, 200, 300),
            StoryStyle.Length.entries.map { BeatBudget.of(it).tokens },
        )
        assertEquals(400, BeatBudget.of(StoryStyle.Length.Short).chars)
    }

    @Test
    fun `prompts ask for fewer words than the ceiling holds`() {
        assertEquals(
            listOf(52, 105, 157),
            StoryStyle.Length.entries.map { BeatBudget.of(it).words },
        )
    }

    @Test
    fun `what is left shrinks as the beat is written, and never below nothing`() {
        val short = BeatBudget.of(StoryStyle.Length.Short)

        assertEquals(100, short.tokensLeft(0))
        assertEquals(75, short.tokensLeft(100))
        assertEquals(0, short.tokensLeft(1_000))
    }

    @Test
    fun `narration takes a share of a beat someone answers, by how much people talk, and all of one nobody does`() {
        val medium = BeatBudget.of(StoryStyle.Length.Medium)

        assertEquals(
            listOf(120, 80, 50),
            StoryStyle.Dialogue.entries.map { medium.narrationTokens(it, answer = true) },
        )
        assertEquals(200, medium.narrationTokens(StoryStyle.Dialogue.Rich, answer = false))
    }

    @Test
    fun `a model that does not reason is capped at what is left, with room to finish a sentence`() {
        assertEquals(drafter.tuning.copy(maxTokens = 157), BeatBudget.ceiling(drafter, 100))
    }

    @Test
    fun `the player's own lower cap holds`() {
        val capped = drafter.copy(tuning = drafter.tuning.copy(maxTokens = 60))

        assertEquals(60, BeatBudget.ceiling(capped, 100).maxTokens)
    }

    @Test
    fun `a model that may reason keeps its tuning, whether by default, by choice or by necessity`() {
        listOf(
            reasoner(support(byDefault = true)),
            reasoner(support(), Reasoning.On(effort = null)),
            reasoner(support(), Reasoning.Budget(maxTokens = 2_000)),
            reasoner(support(mandatory = true), Reasoning.Off),
        ).forEach { model ->
            assertEquals(model.tuning, BeatBudget.ceiling(model, 100))
            assertFalse(BeatBudget.isBounded(model))
        }
    }

    @Test
    fun `a reasoning model the player turned off, or that is off by default, is capped`() {
        listOf(reasoner(support(byDefault = true), Reasoning.Off), reasoner(support())).forEach { model ->
            assertEquals(157, BeatBudget.ceiling(model, 100).maxTokens)
            assertTrue(BeatBudget.isBounded(model))
        }
    }

    @Test
    fun `text is cut back to its last whole sentence that fits`() {
        assertEquals("The rain falls. The lamp gutters.", Sentences.within("The rain falls. The lamp gutters. You", 35))
        assertEquals("The rain falls.", Sentences.within("The rain falls. The lamp gutters.", 20))
    }

    @Test
    fun `a cut never leaves someone's words open`() {
        val text = "\"Fine. Go away,\" she says. She leaves."

        assertEquals("\"Fine. Go away,\" she says.", Sentences.within(text, 30))
        assertEquals("“Fine. Go,” she says.", Sentences.within("“Fine. Go,” she says. She leaves.", 25))
    }

    @Test
    fun `a cut never leaves an action open, and an action's end is a sentence's end`() {
        val text = "*Helga sets down the cup. She stands.* \"No.\" *She leaves.*"

        assertEquals("*Helga sets down the cup. She stands.*", Sentences.within(text, 40))
        assertEquals("*Helga sets down the cup. She stands.* \"No.\"", Sentences.within(text, 50))
    }

    @Test
    fun `when not even the first sentence fits, the first is kept whole`() {
        assertEquals("The rain falls on the flats.", Sentences.within("The rain falls on the flats. It stops.", 10))
    }

    @Test
    fun `text with no whole sentence has nothing to cut back to`() {
        assertNull(Sentences.within("The rain falls on", 10))
    }
}
