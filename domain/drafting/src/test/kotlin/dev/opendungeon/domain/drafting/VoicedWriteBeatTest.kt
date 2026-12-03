package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.context.DefaultAssembleNarration
import dev.opendungeon.domain.context.DefaultAssemblePerspective
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VoicedWriteBeatTest {

    /**
     * Answers the narrator from [narrator], one stretch per request in order, and each voice from [voices] by the name
     * it plays. Keeps every request.
     */
    private class Stage(
        narrator: List<List<TextEvent>>,
        private val voices: Map<String, List<TextEvent>>,
        /** Lines someone says in turn, one each time they are cued, before their [voices] line. */
        lines: Map<String, List<List<TextEvent>>> = emptyMap(),
    ) : TextGenerator {
        private val stretches = ArrayDeque(narrator)
        private val lines = lines.mapValues { ArrayDeque(it.value) }
        val narrated = mutableListOf<TextRequest>()
        val voiced = mutableMapOf<String, MutableList<TextRequest>>()

        override fun stream(request: TextRequest): Flow<TextEvent> {
            val system = request.messages.first().text
            val playing = PLAYS.find(system)?.groupValues?.get(1)
            if (playing == null) {
                narrated += request
                return checkNotNull(stretches.removeFirstOrNull()) { "The narrator was asked once too often" }.asFlow()
            }
            voiced.getOrPut(playing) { mutableListOf() } += request
            val line = lines[playing]?.removeFirstOrNull() ?: voices[playing]
            return checkNotNull(line) { "Nobody scripted $playing" }.asFlow()
        }

        private companion object {
            val PLAYS = Regex("""^You play (.+?) in an interactive story""")
        }
    }

    private fun said(vararg texts: String, cost: String? = null): List<TextEvent> =
        texts.map { TextEvent.Delta(it) } + TextEvent.Completed(cost?.let { Usage(1, 1, cost = BigDecimal(it)) }, false)

    private val you = Character(CharacterId("alex"), name = "Alex")
    private val helga = Character(
        CharacterId("helga"),
        role = "the neighbour",
        name = "Helga Berg",
        wants = "to know everything on Linden Row",
        voice = Voice(style = "clipped"),
        secret = Secret.Sealed("She reads the post before she delivers it"),
    )
    private val pip = Character(CharacterId("pip"), name = "Pip", secret = Secret.Sealed("Pip broke the fence"))
    private val id = StoryId("linden")

    private val story = Story(
        id = id,
        setup = StorySetup(
            essentials = "A slice of life on a quiet street.\n" +
                "Alex woke up a girl after stealing from a fortune-teller.",
            protagonist = you,
            cast = listOf(helga, pip),
        ),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "Sunday. Helga is watering her roses by the fence."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "I can't let her see the ring.", TurnMode.Think),
            Beat(BeatId("b3"), Beat.Kind.Narration, "You slip your hand into your pocket."),
            Beat(BeatId("b4"), Beat.Kind.Turn, "Morning, Helga!", TurnMode.Say),
        ),
    )

    private val ledgers = InMemoryLedgers(
        mapOf(
            id to listOf(
                LedgerOp.Scene(
                    OpId("s1"),
                    Source.Scraper(BeatId("b1")),
                    BeatId("b1"),
                    StoryTime("Sunday"),
                    setOf(helga.id),
                ),
                LedgerOp.Scene(
                    OpId("s3"),
                    Source.Scraper(BeatId("b3")),
                    BeatId("b3"),
                    StoryTime("Sunday"),
                    setOf(helga.id),
                ),
                LedgerOp.Establish(
                    OpId("ring"),
                    Source.Scraper(BeatId("b1")),
                    Fact(
                        FactId("ring"),
                        "Alex stole a ring from the fortune-teller",
                        setOf(you.id),
                        since = Moment.At(BeatId("b1")),
                    ),
                ),
                LedgerOp.Perceive(
                    OpId("ring-you"),
                    Source.Scraper(BeatId("b1")),
                    Perception(
                        PerceptionId("ring-you"),
                        FactId("ring"),
                        you.id,
                        Moment.At(BeatId("b1")),
                        How.Witnessed,
                    ),
                ),
            ),
        ),
    )

    private fun writer(stage: Stage, check: CheckLine = CheckLine.None) = DefaultWriteBeat(
        stage,
        DefaultAssembleNarration(ledgers),
        DefaultAssemblePerspective(ledgers),
        DefaultSpeakInCharacter(stage, check),
        DefaultChooseResponders(),
        BundledNamingGuide(),
        Voicing.EachPerson,
    )

    private suspend fun written(
        stage: Stage,
        story: Story = this.story,
        ask: BeatAsk = BeatAsk.Next(),
        check: CheckLine = CheckLine.None,
    ) = writer(stage, check)(story, ask, drafter).toList()

    /** Finds Helga claiming who broke the fence, which nothing she perceived told her; keeps what it read. */
    private class FenceCheck : CheckLine {
        val read = mutableListOf<Pair<Cue, String>>()

        override suspend fun invoke(cue: Cue, line: String, model: DraftingModel): LineCheck {
            read += cue to line
            return if ("Pip broke" in line) {
                LineCheck.Overreaches(listOf(Overreach("Pip broke your fence", "who broke the fence")))
            } else {
                LineCheck.Fine
            }
        }
    }

    private fun fenceStage(vararg lines: List<TextEvent>) = Stage(
        narrator = listOf(said("Helga squints at you. [[Helga]]"), said("")),
        voices = emptyMap(),
        lines = mapOf("Helga Berg" to lines.toList()),
    )

    private fun List<ChatMessage>.user(): String = filterIsInstance<ChatMessage.User>().first().text

    /** A beat the narrator opens, bringing something to the scene. */
    private val narrated = BeatAsk.Next(lead = BeatLead.SomethingHappens)

    @Test
    fun `when the player just goes on, the people answer for themselves and nobody narrates`() = runTest {
        val stage = Stage(
            narrator = emptyList(),
            voices = mapOf("Helga Berg" to said("*Helga straightens.* \"Morning.\"", cost = "0.002")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        val telling = Telling(listOf(Told("*Helga straightens.*\n\n\"Morning.\"", speaker = Speaker.Person(helga.id))))
        assertEquals(WritingProgress.Written(telling.text, BigDecimal("0.002"), telling), done)
        assertTrue(stage.narrated.isEmpty())
    }

    @Test
    fun `what the player does is told before anyone answers it, so the people see it`() = runTest {
        val running = story.copy(
            beats = story.beats.dropLast(1) + Beat(BeatId("b4"), Beat.Kind.Turn, "I run for the gate.", TurnMode.Do),
        )
        val stage = Stage(
            narrator = listOf(said("You bolt for the gate. [[Helga]]")),
            voices = mapOf("Helga Berg" to said("\"Oi! Come back!\"")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, running).last())

        assertTrue(BeatPrompt.YOUR_ACT in stage.narrated.single().messages.user())
        assertTrue("You bolt for the gate." in stage.voiced.getValue("Helga Berg").single().messages.user())
        assertEquals(listOf(null, Speaker.Person(helga.id)), done.telling?.parts?.map { it.speaker })
    }

    @Test
    fun `each action and each line said is a paragraph of its own`() = runTest {
        val stage = Stage(
            narrator = emptyList(),
            voices = mapOf(
                "Helga Berg" to said("*Helga sets down the can.* \"Morning.\" *She squints.* \"Well?\" \"Speak up.\""),
            ),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals(
            "*Helga sets down the can.*\n\n\"Morning.\"\n\n*She squints.*\n\n\"Well?\"\n\n\"Speak up.\"",
            done.text,
        )
    }

    @Test
    fun `the narrator opens the beat when asked, and stops where someone answers`() = runTest {
        val stage = Stage(
            narrator = listOf(
                said(
                    "Helga looks up from her roses. <you>The ring is heavy in your pocket.</you>\n\n[[Helga]] and more",
                ),
            ),
            voices = mapOf("Helga Berg" to said("\"Morning,\" she says. *She squints.*", cost = "0.002")),
        )

        val progress = written(stage, ask = narrated)
        val done = assertIs<WritingProgress.Written>(progress.last())

        val telling = Telling(
            listOf(
                Told("Helga looks up from her roses."),
                Told("The ring is heavy in your pocket.", Hearers.You),
                Told(
                    "\"Morning,\" she says.\n\n*She squints.*",
                    speaker = Speaker.Person(helga.id),
                    opensParagraph = true,
                ),
            ),
        )
        assertEquals(WritingProgress.Written(telling.text, BigDecimal("0.002"), telling), done)
        assertEquals(1, stage.narrated.size)
        assertFalse(
            progress.any {
                it is WritingProgress.Writing && ("<you>" in it.text || "[[" in it.text || "and more" in it.text)
            },
        )
    }

    @Test
    fun `a person speaks from only what they perceived, with their own secret and nobody else's`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga squints at you. [[Helga]]")),
            voices = mapOf("Helga Berg" to said("\"Hm,\" says Helga.")),
        )

        written(stage, ask = narrated)
        val prompt = stage.voiced.getValue("Helga Berg").single().messages.user()

        assertTrue("She reads the post before she delivers it" in prompt, "her secret is hers to use")
        assertTrue("[You say aloud] Morning, Helga!" in prompt)
        assertTrue("Helga squints at you." in prompt)
        listOf("stole a ring", "fortune-teller", "Pip broke the fence", "woke up a girl", "can't let her see").forEach {
            assertFalse(it in prompt, "Helga was never told: $it")
        }
    }

    @Test
    fun `a cue carries the name alone, so nothing the narrator knows rides along with it`() = runTest {
        val stage = Stage(
            narrator = listOf(said("You smile. [[Helga: you hide the stolen ring]]")),
            voices = mapOf("Helga Berg" to said("Helga waves.")),
        )

        written(stage, ask = narrated)

        stage.voiced.values.flatten().forEach { assertFalse("stolen" in it.messages.user()) }
    }

    @Test
    fun `the player's instructions are the narrator's whole system prompt`() {
        assertEquals("Answer in haiku.", BeatPrompt.narrator("Answer in haiku."))
        assertEquals(BuiltInPresets.DEFAULT_INSTRUCTIONS.text, BeatPrompt.narrator(""))
    }

    @Test
    fun `the narrator is told who is in the scene, and whom the turn names answers it`() = runTest {
        val stage = Stage(
            narrator = listOf(said("The street is quiet.")),
            voices = mapOf("Helga Berg" to said("\"Morning yourself.\"")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, ask = narrated).last())

        val prompt = stage.narrated.single().messages
        assertEquals(BuiltInPresets.DEFAULT_INSTRUCTIONS.text, prompt.first().text, "a story with no instructions")
        assertTrue("In the scene with you now: Helga Berg." in prompt.user())
        assertEquals(
            listOf(
                Told("The street is quiet."),
                Told("\"Morning yourself.\"", speaker = Speaker.Person(helga.id), opensParagraph = true),
            ),
            done.telling?.parts,
        )
    }

    @Test
    fun `someone the narration brings in answers, and joins the scene`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Pip vaults the hedge. [[Pip]]")),
            voices = mapOf("Pip" to said("\"Hiya!\" Pip says.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, ask = narrated).last())

        assertEquals(listOf(Speaker.Person(pip.id)), done.telling?.speakers)
        val prompt = stage.voiced.getValue("Pip").single().messages.user()
        assertTrue("Pip vaults the hedge." in prompt)
        assertFalse("Helga Berg" in stage.voiced.keys, "one answers, as the player wants it")
    }

    @Test
    fun `someone the story never met knows only what everyone does`() = runTest {
        val stage = Stage(
            narrator = listOf(said("The postman stops at the gate. <you>You hide the ring.</you> [[the postman]]")),
            voices = mapOf("the postman" to said("\"Letter for Berg.\"")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, ask = narrated).last())

        assertEquals(listOf(Speaker.Unnamed("the postman")), done.telling?.speakers)
        val postman = stage.voiced.getValue("the postman").single().messages.user()
        assertTrue("The postman stops at the gate." in postman)
        assertFalse("You hide the ring" in postman || "Pip broke the fence" in postman)
    }

    @Test
    fun `a cue for the player's character hands nobody their words`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga waits for an answer. [[Alex]] You say")),
            voices = mapOf("Helga Berg" to said("Helga taps her foot.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, ask = narrated).last())

        assertFalse("Alex" in stage.voiced.keys)
        assertFalse("You say" in done.text)
        assertTrue(done.text.startsWith("Helga waits for an answer."))
    }

    @Test
    fun `a narrator that starts writing someone's words is cut there, and they answer for themselves`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga looks up. \"Out,\" she says.")),
            voices = mapOf("Helga Berg" to said("\"Out,\" says Helga.")),
        )

        val progress = written(stage, ask = narrated)
        val done = assertIs<WritingProgress.Written>(progress.last())

        assertEquals("Helga looks up.\n\n\"Out,\" says Helga.", done.text)
        assertTrue(progress.none { "she says" in (it as? WritingProgress.Writing)?.text.orEmpty() })
    }

    @Test
    fun `narration that stops short ends on its last whole sentence`() = runTest {
        val stage = Stage(
            narrator = listOf(said("The tank hums. You turn")),
            voices = mapOf("Helga Berg" to said("Helga coughs.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, ask = narrated).last())

        assertEquals("The tank hums.\n\nHelga coughs.", done.text)
    }

    @Test
    fun `with nobody there to answer, the narrator brings something to the scene, and may take the whole beat`() =
        runTest {
            val empty = story.copy(id = StoryId("elsewhere"))
            val stage = Stage(narrator = listOf(said("The street is empty.")), voices = emptyMap())

            val done = assertIs<WritingProgress.Written>(written(stage, empty).last())

            assertEquals("The street is empty.", done.text)
            val prompt = stage.narrated.single().messages.user()
            assertTrue(BeatPrompt.ALONE in prompt)
            assertTrue(BeatPrompt.SOMETHING_HAPPENS in prompt)
            assertTrue("your narration is no more than 105 words, in one short paragraph." in prompt)
        }

    @Test
    fun `with much talk, two people answer in turn, and the second hears the first`() = runTest {
        val rich = story.copy(style = StoryStyle(dialogue = StoryStyle.Dialogue.Rich))
        val stage = Stage(
            narrator = listOf(said("Pip vaults the hedge. [[Pip]]")),
            voices = mapOf("Pip" to said("\"Hiya!\" Pip says."), "Helga Berg" to said("*Helga sighs.*")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, rich, narrated).last())

        assertEquals(listOf(Speaker.Person(pip.id), Speaker.Person(helga.id)), done.telling?.speakers)
        assertTrue("Hiya!" in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `an older story's whispered line is marked for the narrator, and only its listener hears it`() = runTest {
        val said = Telling(listOf(Told("Keep this quiet.", Hearers.Only(setOf(pip.id)))))
        val whispered = story.copy(
            beats = story.beats.dropLast(1) +
                Beat(BeatId("b4"), Beat.Kind.Turn, said.text, TurnMode.Say, tellings = listOf(said)),
        )
        val stage = Stage(
            narrator = listOf(said("Helga turns. [[Helga]]")),
            voices = mapOf("Helga Berg" to said("Helga waits.")),
        )

        written(stage, whispered, narrated)

        assertTrue(
            "[The player's turn: what you say to Pip alone, out of everyone else's hearing]" in
                stage.narrated.first().messages.user(),
        )
        assertFalse("Keep this quiet." in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `a voice that fails fails the beat`() = runTest {
        val failure = GenerationError.Interrupted
        val stage = Stage(narrator = emptyList(), voices = mapOf("Helga Berg" to listOf(TextEvent.Failed(failure))))

        assertEquals(WritingProgress.Failed(DraftingError.Generation(failure)), written(stage).last())
    }

    @Test
    fun `a beat written again is voiced from before the version turned down`() = runTest {
        val turnedDown = story.copy(beats = story.beats + Beat(BeatId("b5"), Beat.Kind.Narration, "Pip sneezes."))
        val stage = Stage(narrator = listOf(said("[[Helga]]")), voices = mapOf("Helga Berg" to said("Helga nods.")))

        written(stage, turnedDown, BeatAsk.Again(reason = "Pip is not here"))

        assertFalse("Pip sneezes" in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `what the player asks of a beat written again reaches the narrator and every voice, like a direction`() =
        runTest {
            val turnedDown = story.copy(beats = story.beats + Beat(BeatId("b5"), Beat.Kind.Narration, "Pip sneezes."))
            val stage = Stage(
                narrator = listOf(said("[[Helga]]")),
                voices = mapOf("Helga Berg" to said("\"Out with it.\"")),
            )
            val asked = "Helga replies directly, only dialogue"

            val done = assertIs<WritingProgress.Written>(
                written(stage, turnedDown, BeatAsk.Again(guide = "Keep it brisk.", reason = asked)).last(),
            )

            val narrator = stage.narrated.single().messages.user()
            assertTrue(BeatPrompt.AS_DIRECTED in narrator && asked in narrator)
            val voice = stage.voiced.getValue("Helga Berg").single().messages.user()
            assertTrue("Keep it brisk. $asked" in voice)
            assertEquals(listOf(Speaker.Person(helga.id)), done.telling?.parts?.map { it.speaker })
        }

    @Test
    fun `a direction for the next beat reaches the voices too`() = runTest {
        val stage = Stage(
            narrator = listOf(said("[[Helga]]")),
            voices = mapOf("Helga Berg" to said("\"Fine.\"")),
        )

        written(stage, ask = BeatAsk.Next(guide = "Helga is short with you."))

        assertTrue("Helga is short with you." in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `the whole beat, the narration and every voice together, keeps to its length`() = runTest {
        val short = story.copy(style = StoryStyle(length = StoryStyle.Length.Short))
        val stage = Stage(
            narrator = listOf(said("Helga looks up. [[Helga]]")),
            voices = mapOf("Helga Berg" to said(*Array(30) { "Helga waits. " })),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, short, narrated).last())

        assertEquals("Helga looks up.\n\n" + List(29) { "Helga waits." }.joinToString(" "), done.text)
        assertTrue(done.text.length <= 400)
        assertTrue("No more than 50 words in all." in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `the narration keeps to its share, so the people always have the rest`() = runTest {
        val short = story.copy(style = StoryStyle(length = StoryStyle.Length.Short))
        val stage = Stage(
            narrator = listOf(said(*Array(30) { "The lamp gutters. " })),
            voices = mapOf("Helga Berg" to said("\"Fine.\"")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, short, narrated).last())

        assertEquals(List(8) { "The lamp gutters." }.joinToString(" ") + "\n\n\"Fine.\"", done.text)
        val narration = stage.narrated.single()
        assertEquals(82, narration.tuning.maxTokens, "a ceiling for the narration's share alone")
        assertTrue(
            "your narration is no more than 21 words, then the moment is the people's." in narration.messages.user(),
        )
    }

    @Test
    fun `the voiced prompts read as they should`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga squints at you. [[Helga]]")),
            voices = mapOf("Helga Berg" to said("\"Hm,\" says Helga.")),
        )

        written(stage, ask = narrated)

        assertGolden("beat-voiced", stage.narrated.single().messages.transcript())
        assertGolden("voice", stage.voiced.getValue("Helga Berg").single().messages.transcript())
    }

    @Test
    fun `a line that claims what its speaker never perceived is written once more, told what it claimed`() = runTest {
        val stage = fenceStage(
            said("\"Pip broke your fence, I heard.\"", cost = "0.002"),
            said("\"Someone broke your fence. Couldn't say who.\"", cost = "0.001"),
        )
        val check = FenceCheck()

        val done = assertIs<WritingProgress.Written>(written(stage, check = check).last())

        assertTrue("Couldn't say who." in done.text)
        assertFalse("Pip broke" in done.text)
        assertEquals(BigDecimal("0.003"), done.cost)
        val (first, again) = stage.voiced.getValue("Helga Berg")
        assertEquals(first.messages, again.messages.take(2))
        assertEquals("\"Pip broke your fence, I heard.\"", (again.messages[2] as ChatMessage.Assistant).text)
        assertTrue("- \"Pip broke your fence\": who broke the fence" in again.messages[3].text)
        assertEquals(1, check.read.size, "the line written again is not checked again")
        assertEquals("Helga Berg", check.read.single().first.perspective.self.name)
    }

    @Test
    fun `a line the check finds fine is written once`() = runTest {
        val stage = fenceStage(said("\"Hm,\" says Helga."))

        val done = assertIs<WritingProgress.Written>(written(stage, check = FenceCheck()).last())

        assertTrue("\"Hm,\" says Helga." in done.text)
        assertEquals(1, stage.voiced.getValue("Helga Berg").size)
    }

    @Test
    fun `when writing a line again fails, the first one stands`() = runTest {
        val stage = fenceStage(
            said("\"Pip broke your fence, I heard.\""),
            listOf(TextEvent.Failed(GenerationError.Interrupted)),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, check = FenceCheck()).last())

        assertTrue("Pip broke your fence" in done.text)
    }

    @Test
    fun `the default check reads the line against what the speaker was given, and drops claims it gives`() = runTest {
        val structured = QueuedStructuredGenerator(
            Outcome.Success(
                CheckPayload(
                    listOf(
                        CheckClaim("Pip broke your fence", "who broke the fence", "Helga squints at you"),
                        CheckClaim("you look different", "how you look", "you look different today"),
                    ),
                ),
            ),
        )
        val stage = fenceStage(said("\"Pip broke your fence, I heard.\""), said("\"Hm.\""))

        written(stage, check = DefaultCheckLine(structured))

        val again = stage.voiced.getValue("Helga Berg").last().messages
        assertTrue("who broke the fence" in again.last().text)
        assertFalse("how you look" in again.last().text)
        val asked = structured.requests.single().messages.last().text
        assertTrue("[You say aloud] Morning, Helga!" in asked, asked)
        assertTrue("\"Pip broke your fence, I heard.\"" in asked)
        assertFalse("Pip broke the fence" in asked, "Pip's secret is not Helga's to be checked against")
    }

    @Test
    fun `a check that cannot be made lets the line stand`() = runTest {
        val structured = QueuedStructuredGenerator(Outcome.Failure(GenerationError.Interrupted))
        val stage = fenceStage(said("\"Pip broke your fence, I heard.\""))

        written(stage, check = DefaultCheckLine(structured))

        assertEquals(1, stage.voiced.getValue("Helga Berg").size)
    }
}
