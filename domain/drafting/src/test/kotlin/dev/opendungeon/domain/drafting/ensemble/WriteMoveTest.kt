package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.core.model.Reasoning
import dev.opendungeon.core.model.ReasoningEffort
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ScriptedTextGenerator
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.drafting.drafter
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WriteMoveTest {

    private val done = TextEvent.Completed(usage = null, cutOff = false)
    private val both = setOf(skippa.id, biscuit.id)

    /** Biscuit was out when Skippa smelled the box; then came in. */
    private val story = ensembleStory(
        move(skippaMoves, Act.Say, "\"I smell sister in the box!\"", scene = setOf(skippa.id)),
        move(Actor.Player, Act.Do, "I open the box.", scene = both),
    )

    private fun request(cue: Cue, ask: BeatAsk = BeatAsk.Next(cue = cue), model: DraftingModel = drafter) =
        DefaultWriteMove(ScriptedTextGenerator(emptyList())).request(story, story.beats.size, cue, ask, model)

    @Test
    fun `a character is never sent what they were not there for, nor anyone's secret but their own`() {
        val biscuitSays = request(Cue(biscuitMoves, Act.Say, both)).messages.joinToString("\n") { it.text }
        assertFalse("sister in the box" in biscuitSays, biscuitSays)
        assertFalse("chewed the box" in biscuitSays)
        assertTrue("You open the box." in biscuitSays, biscuitSays)

        val skippaDoes = request(Cue(skippaMoves, Act.Do, both)).messages.joinToString("\n") { it.text }
        assertTrue("chewed the box" in skippaDoes)
        assertTrue("Skippa: \"I smell sister in the box!\"" in skippaDoes)
    }

    @Test
    fun `the narrator is told the dice and tells the player's moves to them`() {
        val cue = Cue(Actor.Narrator, Act.Outcome, both, listOf(Roll(Actor.Player, Roll.Result.Partial)))
        val text = request(cue).messages.joinToString("\n") { it.text }
        assertTrue("- You open the box. (it partly works" in text, text)
        assertFalse("chewed the box" in text)
    }

    @Test
    fun `moves are written without reasoning where it can be turned off, and capped then`() {
        val thinking = DraftingModel(
            aiModel(
                "acme/thinker",
                reasoning = ReasoningSupport(false, true, listOf(ReasoningEffort("high")), null, false),
            ),
            drafter.tuning,
        )
        val tuning = request(Cue(skippaMoves, Act.Say, both), model = thinking).tuning
        assertEquals(Reasoning.Off, tuning.reasoning)
        assertEquals(EnsembleRules.SAY_TOKENS, tuning.maxTokens)

        val mandatory = DraftingModel(
            aiModel(
                "acme/always",
                reasoning = ReasoningSupport(
                    true,
                    true,
                    listOf(ReasoningEffort("high"), ReasoningEffort("low")),
                    null,
                    false,
                ),
            ),
            drafter.tuning,
        )
        val lightest = request(Cue(skippaMoves, Act.Say, both), model = mandatory).tuning
        assertEquals(Reasoning.On(ReasoningEffort("low")), lightest.reasoning)
        assertEquals(null, lightest.maxTokens)
    }

    @Test
    fun `a line is kept as the words said, in one pair of quotes`() = runTest {
        val generator = ScriptedTextGenerator(listOf(TextEvent.Delta("Skippa says: “Open the sister.”"), done))
        val written = DefaultWriteMove(generator)(
            story,
            story.beats.size,
            Cue(skippaMoves, Act.Say, both),
            BeatAsk.Next(),
            drafter,
        ).toList().last()
        assertEquals(WritingProgress.Written("\"Open the sister.\""), written)
    }

    @Test
    fun `an action says nothing aloud, and never says again the line before it`() = runTest {
        val generator = ScriptedTextGenerator(
            listOf(TextEvent.Delta("“I smell sister in the box!” Skippa claws at the lid. “Out!”"), done),
        )
        val written = DefaultWriteMove(generator)(
            story,
            story.beats.size - 1,
            Cue(skippaMoves, Act.Do, setOf(skippa.id)),
            BeatAsk.Next(),
            drafter,
        ).toList().last()
        assertEquals(WritingProgress.Written("Skippa claws at the lid."), written)
    }

    @Test
    fun `a line that opens by saying the line before it again keeps only what is new`() = runTest {
        val generator = ScriptedTextGenerator(
            listOf(TextEvent.Delta("\"I smell sister in the box! Rusty, half swallowed.\""), done),
        )
        val written = DefaultWriteMove(generator)(
            story,
            story.beats.size - 1,
            Cue(skippaMoves, Act.Say, setOf(skippa.id)),
            BeatAsk.Next(),
            drafter,
        ).toList().last()
        assertEquals(WritingProgress.Written("\"Rusty, half swallowed.\""), written)
    }

    @Test
    fun `an outcome drops every sentence said aloud, a quote over several sentences included`() = runTest {
        val outcome = "The ears come up. \"No name,\" she says, small. \"Only box. Many sleeps.\" Then she is still."
        val generator = ScriptedTextGenerator(listOf(TextEvent.Delta(outcome), done))
        val written = DefaultWriteMove(generator)(
            story,
            story.beats.size,
            Cue(Actor.Narrator, Act.Outcome, both),
            BeatAsk.Next(),
            drafter,
        ).toList().last()
        assertEquals(WritingProgress.Written("The ears come up. Then she is still."), written)
    }
}
