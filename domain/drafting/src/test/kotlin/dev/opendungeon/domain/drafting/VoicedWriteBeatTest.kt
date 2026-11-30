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
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Phrase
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
            genres = listOf(Phrase.Offered("Slice of life")),
            protagonist = you,
            premise = Phrase.Own("Alex woke up a girl after stealing from a fortune-teller"),
            setting = Phrase.Own("a quiet street"),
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
        BundledNamingGuide(),
        DefaultSentenceBuilder(),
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

    @Test
    fun `the narrator stops at a cue, the person speaks for themselves, and the narrator goes on from what they did`() =
        runTest {
            val stage = Stage(
                narrator = listOf(
                    said(
                        "Helga looks up from her roses. <you>The ring is heavy in your pocket.</you>\n\n[[Helga]] and more",
                    ),
                    said("You wave back."),
                ),
                voices = mapOf("Helga Berg" to said("\"Morning,\" she says. \"You look different.\"", cost = "0.002")),
            )

            val progress = written(stage)
            val done = assertIs<WritingProgress.Written>(progress.last())

            val telling = Telling(
                listOf(
                    Told("Helga looks up from her roses."),
                    Told("The ring is heavy in your pocket.", Hearers.You),
                    Told(
                        "\"Morning,\" she says. \"You look different.\"",
                        speaker = Speaker.Person(helga.id),
                        opensParagraph = true,
                    ),
                    Told("You wave back.", opensParagraph = true),
                ),
            )
            assertEquals(WritingProgress.Written(telling.text, BigDecimal("0.002"), telling), done)
            assertFalse(
                progress.any {
                    it is WritingProgress.Writing &&
                        ("<you>" in it.text || "[[" in it.text || "and more" in it.text)
                },
            )
            val goOn = stage.narrated.last().messages
            assertEquals(
                "Helga looks up from her roses. <you>The ring is heavy in your pocket.</you>\n\n[[Helga]]",
                (goOn[2] as ChatMessage.Assistant).text,
            )
            assertTrue("Helga Berg, as they said and did it: \"Morning,\" she says." in goOn[3].text)
        }

    @Test
    fun `a person speaks from only what they perceived, with their own secret and nobody else's`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga squints at you. [[Helga]]"), said("")),
            voices = mapOf("Helga Berg" to said("\"Hm,\" says Helga.")),
        )

        written(stage)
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
            narrator = listOf(said("You smile. [[Helga: you hide the stolen ring]]"), said("")),
            voices = mapOf("Helga Berg" to said("Helga waves.")),
        )

        written(stage)

        assertFalse("stolen" in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `the narrator is told who is in the scene and to leave their words to them`() = runTest {
        val stage = Stage(narrator = listOf(said("The street is quiet.")), voices = emptyMap())

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        val prompt = stage.narrated.single().messages
        assertEquals(BeatPrompt.VOICED, prompt.first().text)
        assertTrue("In the scene with you now: Helga Berg." in prompt.user())
        assertEquals(Telling(listOf(Told("The street is quiet."))), done.telling)
    }

    @Test
    fun `someone who walks in joins the scene, and someone the story never met knows only what everyone does`() =
        runTest {
            val stage = Stage(
                narrator = listOf(
                    said("Pip vaults the hedge. [[Pip]]"),
                    said("The postman stops at the gate. [[the postman]]"),
                    said(""),
                ),
                voices = mapOf("Pip" to said("\"Hiya!\" Pip says."), "the postman" to said("\"Letter for Berg.\"")),
            )

            val done = assertIs<WritingProgress.Written>(written(stage).last())

            assertEquals(
                listOf(Speaker.Person(pip.id), Speaker.Unnamed("the postman")),
                done.telling?.speakers,
            )
            val postman = stage.voiced.getValue("the postman").single().messages.user()
            assertTrue("Pip vaults the hedge." in postman && "Hiya!" in postman)
            assertFalse("Helga squints" in postman || "Sunday. Helga is watering" in postman)
            assertFalse("Pip broke the fence" in postman)
        }

    @Test
    fun `a cue for the player's character ends the beat there, since their words are the player's own`() = runTest {
        val stage = Stage(narrator = listOf(said("Helga waits for an answer. [[Alex]] You say")), voices = emptyMap())

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals("Helga waits for an answer.", done.text)
        assertEquals(1, stage.narrated.size)
    }

    @Test
    fun `after the most voices a beat holds, the narrator is asked to finish without cues`() = runTest {
        val stage = Stage(
            narrator = List(5) { said("Helga goes on. [[Helga]]") },
            voices = emptyMap(),
            lines = mapOf(
                "Helga Berg" to
                    listOf("first", "second", "third", "fourth").map { said("\"My $it point,\" says Helga.") },
            ),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals(4, done.telling?.parts?.count { it.speaker != null })
        assertTrue(BeatPrompt.FINISH in stage.narrated.last().messages.last().text)
    }

    @Test
    fun `a narrator that starts writing someone's words is cut there and asked to hand the moment over`() = runTest {
        val stage = Stage(
            narrator = listOf(
                said("Helga looks up. \"Out,\" she says. [[Helga]]"),
                said("[[Helga]]"),
                said("The kettle clicks off."),
            ),
            voices = mapOf("Helga Berg" to said("\"Out,\" says Helga.")),
        )

        val progress = written(stage)
        val done = assertIs<WritingProgress.Written>(progress.last())

        assertEquals("Helga looks up. \"Out,\" says Helga. The kettle clicks off.", done.text)
        val handOver = stage.narrated[1].messages
        assertEquals("Helga looks up.", handOver[handOver.size - 2].text)
        assertEquals(
            "${BeatPrompt.HAND_OVER} The beat has room for no more than 102 more words, everyone's words included.",
            handOver.last().text,
        )
        assertTrue(progress.none { "she says" in (it as? WritingProgress.Writing)?.text.orEmpty() })
    }

    @Test
    fun `a narrator that keeps writing others' words ends the beat where it was last cut`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga looks up. 'Out,' she says."), said("She points. 'Now.'"), said("'Go.'")),
            voices = emptyMap(),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals("Helga looks up. She points.", done.text)
        assertEquals(3, stage.narrated.size)
    }

    @Test
    fun `a beat that ends on a cut ends on its last whole sentence`() = runTest {
        val stage = Stage(
            narrator = listOf(
                said("Helga looks up. Pip pipes up from the end of the table, \"Me?\""),
                said("Pip grins, 'Sure.'"),
                said("'Go.'"),
            ),
            voices = emptyMap(),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals("Helga looks up.", done.text)
    }

    @Test
    fun `a beat whose narration stops short ends on its last whole sentence`() = runTest {
        val stage = Stage(narrator = listOf(said("The tank hums. You turn")), voices = emptyMap())

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals("The tank hums.", done.text)
    }

    @Test
    fun `a narrator that repeats itself later in a stretch keeps only what is new`() = runTest {
        val stage = Stage(
            narrator = listOf(
                said("The lamp gutters. Helga looks up from the ledger. [[Helga]]"),
                said("The rain eases.\n\nHelga looks up from the ledger again."),
            ),
            voices = mapOf("Helga Berg" to said("\"Yes?\" Helga says.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals(1, Regex("looks up from the ledger").findAll(done.text).count(), done.text)
        assertTrue("The rain eases." in done.text, done.text)
    }

    @Test
    fun `someone who only says again what they said in the beat ends it there`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Pip looks up. [[Pip]]"), said("Pip waits. [[Pip]]"), said("The tank hums.")),
            voices = mapOf("Pip" to said("\"What's under your pillow?\" Pip asks.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals("Pip looks up. \"What's under your pillow?\" Pip asks. Pip waits.", done.text)
        assertEquals(2, stage.narrated.size)
    }

    @Test
    fun `a narrator that starts over after a hand-over keeps only what is new`() = runTest {
        val stage = Stage(
            narrator = listOf(
                said("Pip looks up from the bowl and squints at the room. \"What?\""),
                said("Pip looks up from the bowl, squinting at the room. [[Pip]]"),
                said("The tank hums."),
            ),
            voices = mapOf("Pip" to said("\"What?\" says Pip.")),
        )

        val done = assertIs<WritingProgress.Written>(written(stage).last())

        assertEquals(
            "Pip looks up from the bowl and squints at the room. \"What?\" says Pip. The tank hums.",
            done.text,
        )
    }

    @Test
    fun `an older story's whispered line is marked for the narrator, and only its listener hears it`() = runTest {
        val said = Telling(listOf(Told("Keep this quiet.", Hearers.Only(setOf(pip.id)))))
        val whispered = story.copy(
            beats = story.beats.dropLast(1) +
                Beat(BeatId("b4"), Beat.Kind.Turn, said.text, TurnMode.Say, tellings = listOf(said)),
        )
        val stage =
            Stage(
                narrator = listOf(said("Helga turns. [[Helga]]"), said("")),
                voices = mapOf("Helga Berg" to said("Helga waits.")),
            )

        written(stage, whispered)

        assertTrue(
            "[The player's turn: what you say to Pip alone, out of everyone else's hearing]" in
                stage.narrated.first().messages.user(),
        )
        assertFalse("Keep this quiet." in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `a voice that fails fails the beat, and nothing after it is asked`() = runTest {
        val failure = GenerationError.Interrupted
        val stage = Stage(
            narrator = listOf(said("Helga turns. [[Helga]]")),
            voices = mapOf("Helga Berg" to listOf(TextEvent.Failed(failure))),
        )

        assertEquals(WritingProgress.Failed(DraftingError.Generation(failure)), written(stage).last())
        assertEquals(1, stage.narrated.size)
    }

    @Test
    fun `a beat written again is voiced from before the version turned down`() = runTest {
        val turnedDown = story.copy(beats = story.beats + Beat(BeatId("b5"), Beat.Kind.Narration, "Pip sneezes."))
        val stage =
            Stage(
                narrator = listOf(said("Helga nods. [[Helga]]"), said("")),
                voices = mapOf("Helga Berg" to said("Helga nods.")),
            )

        written(stage, turnedDown, BeatAsk.Again(reason = "Pip is not here"))

        assertFalse("Pip sneezes" in stage.voiced.getValue("Helga Berg").single().messages.user())
    }

    @Test
    fun `the whole beat, every voice and the narration together, keeps to its length`() = runTest {
        val short = story.copy(style = StoryStyle(length = StoryStyle.Length.Short))
        val stage = Stage(
            narrator = listOf(said("Helga looks up. [[Helga]]"), said(*Array(30) { "The kettle clicks. " })),
            voices = mapOf("Helga Berg" to said(*Array(30) { "Helga waits. " })),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, short).last())

        val line = List(14) { "Helga waits." }.joinToString(" ")
        val after = List(10) { "The kettle clicks." }.joinToString(" ")
        assertEquals("Helga looks up. $line $after", done.text)
        assertTrue(done.text.length <= 400)
        // Half of what was left when she was cued is hers; the narrator is told what remains after her.
        assertTrue("No more than 24 words in all." in stage.voiced.getValue("Helga Berg").single().messages.user())
        assertTrue("no more than 26 more words" in stage.narrated.last().messages.last().text)
    }

    @Test
    fun `nobody is cued once the beat has no room left for a line`() = runTest {
        val short = story.copy(style = StoryStyle(length = StoryStyle.Length.Short))
        val stage = Stage(
            narrator = listOf(said(List(21) { "The lamp gutters." }.joinToString(" ") + " [[Helga]]")),
            voices = emptyMap(),
        )

        val done = assertIs<WritingProgress.Written>(written(stage, short).last())

        assertEquals(List(21) { "The lamp gutters." }.joinToString(" "), done.text)
        assertTrue(stage.voiced.isEmpty())
        assertEquals(1, stage.narrated.size)
    }

    @Test
    fun `the voiced prompts read as they should`() = runTest {
        val stage = Stage(
            narrator = listOf(said("Helga squints at you. [[Helga]]"), said("")),
            voices = mapOf("Helga Berg" to said("\"Hm,\" says Helga.")),
        )

        written(stage)

        assertGolden("beat-voiced", stage.narrated.first().messages.transcript())
        assertGolden("beat-voiced-go-on", stage.narrated.last().messages.drop(2).transcript())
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
        assertTrue("Helga squints at you." in asked)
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
