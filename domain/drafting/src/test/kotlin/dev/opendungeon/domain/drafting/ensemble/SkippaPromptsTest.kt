package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.ScriptedTextGenerator
import dev.opendungeon.domain.drafting.drafter
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.BundledStorySeeds
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Staging
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The prompts of a turn of the bundled Skippa story, as sent, written out to read and checked for what they hold. */
class SkippaPromptsTest {

    private val seed = BundledStorySeeds().all.single().story
    private val skippa = seed.setup.cast.first { it.name == "Skippa" }
    private val biscuit = seed.setup.cast.first { it.name == "Biscuit" }
    private val her = Actor.Person(skippa.id)
    private val scene = setOf(skippa.id)

    private fun beat(
        id: String,
        text: String,
        cue: Cue,
        kind: Beat.Kind = Beat.Kind.Narration,
        mode: TurnMode = TurnMode.Do,
    ) = Beat(BeatId(id), kind, text, mode, cue = cue)

    /** Skippa has smelled something in a box, chewed at it, and Gus has just opened it mid-sentence. */
    private val story: Story = seed.copy(
        style = seed.style.copy(staging = Staging.Ensemble),
        beats = seed.beats + listOf(
            beat("s1", "\"MOM. Sister is in the box! My nose is never a liar!\"", Cue(her, Act.Say, scene)),
            beat(
                "s2",
                "Skippa grabs the nearest box with both paws and bites into its corner.",
                Cue(her, Act.Do, scene),
            ),
            beat(
                "s3",
                "Her teeth tear a flap of cardboard loose, but the hole is too small for even her nose, and she sits " +
                    "back with tape stuck to her lip.",
                Cue(Actor.Narrator, Act.Outcome, scene, listOf(Roll(her, Roll.Result.Partial))),
            ),
            beat("p1", "I kneel and peel the box open", Cue(Actor.Player, Act.Do, scene), Beat.Kind.Turn),
            beat("p2", "See, it's just- OH MY GOD", Cue(Actor.Player, Act.Say, scene), Beat.Kind.Turn, TurnMode.Say),
        ),
    )

    private val outcome = Cue(Actor.Narrator, Act.Outcome, scene, listOf(Roll(Actor.Player, Roll.Result.Success)))
    private val afterOutcome = story.copy(
        beats = story.beats + beat(
            "s4",
            "The flaps fall open. Inside, in a nest of chewed scarves, sits a pitch-black rabbit hybrid half " +
                "Skippa's size, staring up at you.",
            outcome,
        ),
    )

    private fun prompt(
        story: Story,
        cue: Cue,
        ask: BeatAsk = BeatAsk.Next(cue = cue),
        upTo: Int = story.beats.size,
    ): String {
        val request = DefaultWriteMove(ScriptedTextGenerator(emptyList()))
            .request(story, upTo, cue, ask, drafter)
        return request.messages.joinToString("\n\n---\n\n") { "[${it::class.simpleName}]\n${it.text}" }
    }

    @Test
    fun `a Skippa turn's prompts hold what each writer knows, and nothing more`() {
        val narrator = prompt(story, outcome)
        val says = prompt(afterOutcome, Cue(her, Act.Say, scene))
        val does = prompt(afterOutcome, Cue(her, Act.Do, scene))

        File(System.getProperty("java.io.tmpdir"), "skippa-prompts.md").writeText(
            listOf("Narrator outcome" to narrator, "Skippa says" to says, "Skippa does" to does)
                .joinToString("\n\n") { (title, text) -> "## $title\n\n```text\n$text\n```" },
        )

        assertTrue("- You kneel and peel the box open. (it works)" in narrator, narrator)
        assertTrue("You: \"See, it's just- OH MY GOD\"" in narrator)
        assertFalse("Biscuit" in narrator.substringAfter("Here now:").substringBefore("The story so far:"))
        assertFalse("dark comedy. Nobody here is safe" in narrator, "The narrator's AI instructions are not sent")

        assertTrue("[User]\nName: Skippa" in says, says)
        assertTrue("- Gus: Lean, average height" in says, says)
        assertFalse("Single. Just moved" in says, "Gus's private card lines are not Skippa's to know")
        assertFalse(biscuit.name!! + ":" in says.substringAfter("Here now:"), "Biscuit is not in the scene")
        assertTrue(says.trimEnd().endsWith("in double quotes, nothing else:"))
        assertTrue(does.trimEnd().endsWith("Only what Skippa does, nothing said aloud:"))

        val lineSystem = says.substringBefore("[User]")
        val actionSystem = does.substringBefore("[User]")
        assertTrue("You write what Skippa says aloud" in lineSystem, lineSystem)
        assertTrue("You write what Skippa does" in actionSystem, actionSystem)
        assertTrue("no words in quotes" in actionSystem, "An action is told it speaks not at all")
        assertTrue("no words in quotes" in narrator.substringBefore("[User]"), "So is the narrator")
        assertTrue("\nSpeech: " in says, "A line is written in the speaker's voice")
        assertFalse("\nSpeech: " in does, "An action is not shown how anyone talks")
        assertFalse("\nSpeech: " in narrator, "Nor is the narrator")
    }

    @Test
    fun `the player's guidance is the very last thing every writer of the turn reads`() {
        val guidance = "[OOC GUIDANCE: Skippa finds the rabbit adorable.]"
        val says = Cue(her, Act.Say, scene)
        val does = Cue(her, Act.Do, scene)

        for ((on, cue) in listOf(story to outcome, afterOutcome to says, afterOutcome to does)) {
            val sent = prompt(on, cue, BeatAsk.Next(guide = "Skippa finds the rabbit adorable.", cue = cue))
            assertTrue(sent.endsWith("\n\n$guidance"), sent)
            assertEquals(1, Regex("adorable").findAll(sent).count())
        }

        assertFalse("OOC GUIDANCE" in prompt(afterOutcome, says), "No guidance, no line for it")
    }

    @Test
    fun `a direction stays in the story of every later move, before the first move written under it`() {
        val guide = "Skippa finds the rabbit adorable."
        val guided = afterOutcome.copy(
            beats = afterOutcome.beats.dropLast(1) + afterOutcome.beats.last().copy(guide = guide) +
                beat("s5", "\"A bunny!\"", Cue(her, Act.Say, scene)).copy(guide = guide),
        )

        for (sent in listOf(prompt(guided, Cue(her, Act.Do, scene)), prompt(guided, outcome))) {
            assertTrue("OH MY GOD\"\n\n[OOC GUIDANCE: $guide]\n\nThe flaps fall open." in sent, sent)
            assertEquals(1, Regex("adorable").findAll(sent).count(), sent)
        }
    }

    @Test
    fun `writing a move again shows the version turned down, with the player's feedback on it, last`() {
        val says = Cue(her, Act.Say, scene)
        val line = "\"A monster! Mom, there is a monster in my box!\""
        val turnedDown = afterOutcome.copy(beats = afterOutcome.beats + beat("s5", line, says))
        val upTo = afterOutcome.beats.size

        val withFeedback = prompt(turnedDown, says, BeatAsk.Again(guide = "Skippa is wary.", reason = "Shorter."), upTo)
        val tail = "[OOC GUIDANCE:\n" +
            "The player turned down this version of the reply:\n$line\n" +
            "Their feedback on it: Shorter.\nSkippa is wary.]"
        assertTrue(withFeedback.endsWith("\n\n$tail"), withFeedback)
        assertEquals(1, Regex("A monster!").findAll(withFeedback).count(), "The line turned down is shown once, last")

        val fresh = prompt(turnedDown, says, BeatAsk.Again(), upTo)
        assertTrue(fresh.endsWith("$line\nWrite a different one.]"), fresh)
    }
}
