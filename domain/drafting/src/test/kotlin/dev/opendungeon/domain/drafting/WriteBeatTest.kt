package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ReasoningSupport
import dev.opendungeon.domain.context.DefaultAssembleNarration
import dev.opendungeon.domain.context.DefaultAssemblePerspective
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.CreationFacts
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
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WriteBeatTest {

    private fun writer(vararg events: TextEvent) = ScriptedTextGenerator(events.toList()).let { generator ->
        val ledgers = InMemoryLedgers()
        generator to DefaultWriteBeat(
            generator,
            DefaultAssembleNarration(ledgers),
            DefaultAssemblePerspective(ledgers),
            DefaultSpeakInCharacter(generator, CheckLine.None),
            DefaultChooseResponders(),
            BundledNamingGuide(),
            DefaultSentenceBuilder(),
            Voicing.Narrator,
        )
    }

    private val done = TextEvent.Completed(usage = null, cutOff = false)

    private val thinking = ReasoningSupport(
        mandatory = false,
        enabledByDefault = true,
        supportedEfforts = emptyList(),
        defaultEffort = null,
        supportsBudget = false,
    )

    private val maren = Character(
        id = CharacterId("maren"),
        role = "reliquary keeper",
        name = "Maren Kask",
        wants = "To buy back the relic her brother sold",
        properties = listOf(Property("Age", "fifty"), Property("Species", "selkie")),
        habits = listOf(Habit("counts the coins twice", "when she is lying")),
        voice = Voice(style = "dry", examples = listOf("Saints don't haggle.", "I do."), neverSays = listOf("please")),
        secret = Secret.Sealed("She forged the relic herself"),
    )

    private val story = Story(
        id = StoryId("story-3"),
        setup = StorySetup(
            genres = listOf(Phrase.Offered("Gothic")),
            twist = Phrase.Offered("a heist"),
            setting = Phrase.Offered("a salt-war border town"),
            premise = Phrase.Own("You owe the salt-wardens a cargo you sank."),
            cast = listOf(maren),
        ),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "Rain falls on the salt flats and does not wash them."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "You lay your hand over hers, on the key."),
            Beat(BeatId("b3"), Beat.Kind.Narration, "Maren does not pull away."),
        ),
    )

    private val prompt = BeatPrompt(StoryBrief(DefaultSentenceBuilder()), BundledNamingGuide())

    /** The prompt's transcript for [ask] on [story], with the context [ledgers] give it. */
    private suspend fun prompted(story: Story, ask: BeatAsk, ledgers: InMemoryLedgers = InMemoryLedgers()): String {
        val upTo = if (ask is BeatAsk.Again) story.beats.size - 1 else story.beats.size
        return prompt.messages(DefaultAssembleNarration(ledgers)(story, upTo), story, ask).transcript()
    }

    @Test
    fun `a beat streams as it is written and ends written`() = runTest {
        val (_, write) = writer(
            TextEvent.Delta("\n The key "),
            TextEvent.Reasoning("thinking"),
            TextEvent.Delta("is cold."),
            TextEvent.Delta("\n"),
            done,
        )

        assertEquals(
            listOf(
                WritingProgress.Writing("The key"),
                WritingProgress.Writing("The key is cold."),
                WritingProgress.Written("The key is cold."),
            ),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `quotes around the whole beat come off, but dialogue keeps its marks`() = runTest {
        val (_, bare) = writer(TextEvent.Delta("\"The key is cold.\""), done)
        assertEquals(WritingProgress.Written("The key is cold."), bare(story, BeatAsk.Next(), drafter).toList().last())

        val (_, spoken) = writer(TextEvent.Delta("\"Go,\" she says. \"Now.\""), done)
        assertEquals(
            WritingProgress.Written("\"Go,\" she says.\n\n\"Now.\""),
            spoken(story, BeatAsk.Next(), drafter).toList().last(),
        )
    }

    @Test
    fun `a beat with no sentence to end on is cut at its length`() = runTest {
        val (_, write) = writer(TextEvent.Delta("a".repeat(Story.MAX_BEAT_LENGTH + 50)), done)

        val written = write(story, BeatAsk.Next(), drafter).toList().last() as WritingProgress.Written
        assertEquals(BeatBudget.of(StoryStyle.Length.Medium).chars, written.text.length)
    }

    @Test
    fun `a beat runs no longer than its length, and ends on its last whole sentence that fits`() = runTest {
        val short = story.copy(style = StoryStyle(length = StoryStyle.Length.Short))
        val (_, write) = writer(*Array(40) { TextEvent.Delta("The rain falls. ") }, done)

        val progress = write(short, BeatAsk.Next(), drafter).toList()

        val written = assertIs<WritingProgress.Written>(progress.last())
        assertEquals(List(25) { "The rain falls." }.joinToString(" "), written.text)
        assertTrue(progress.all { (it as? WritingProgress.Writing)?.text.orEmpty().length <= 400 })
    }

    @Test
    fun `a beat cut off at the token limit ends on its last whole sentence`() = runTest {
        val (_, write) = writer(TextEvent.Delta("The key is cold. You lift it to"), done.copy(cutOff = true))

        assertEquals(WritingProgress.Written("The key is cold."), write(story, BeatAsk.Next(), drafter).toList().last())
    }

    @Test
    fun `a model that runs past the beat's length is read to its end, for what it cost`() = runTest {
        val usage = Usage(promptTokens = 900, completionTokens = 280, cost = BigDecimal("0.0042"))
        val (_, write) = writer(
            *Array(60) { TextEvent.Delta("The rain falls. ") },
            TextEvent.Completed(usage, cutOff = true),
        )

        val written = assertIs<WritingProgress.Written>(write(story, BeatAsk.Next(), drafter).toList().last())

        assertEquals(BigDecimal("0.0042"), written.cost)
        assertTrue(written.text.length <= BeatBudget.of(StoryStyle.Length.Medium).chars)
    }

    @Test
    fun `a model that may reason is stopped at the beat's length, since nothing else stops it soon`() = runTest {
        var sent = 0
        val endless = object : TextGenerator {
            override fun stream(request: TextRequest): Flow<TextEvent> = flow {
                repeat(10_000) {
                    sent++
                    emit(TextEvent.Delta("The rain falls. "))
                }
                emit(done)
            }
        }
        val thinker = drafter.copy(model = drafter.model.copy(reasoning = thinking))
        val ledgers = InMemoryLedgers()
        val write = DefaultWriteBeat(
            endless,
            DefaultAssembleNarration(ledgers),
            DefaultAssemblePerspective(ledgers),
            DefaultSpeakInCharacter(endless, CheckLine.None),
            DefaultChooseResponders(),
            BundledNamingGuide(),
            DefaultSentenceBuilder(),
            Voicing.Narrator,
        )

        val written = assertIs<WritingProgress.Written>(write(story, BeatAsk.Next(), thinker).toList().last())

        assertTrue(sent < 100, "read $sent deltas")
        assertTrue(written.text.length <= BeatBudget.of(StoryStyle.Length.Medium).chars)
    }

    @Test
    fun `a model that writes nothing has written nothing usable`() = runTest {
        val (_, write) = writer(TextEvent.Delta("  \n"), done)

        assertEquals(
            listOf(WritingProgress.Failed(DraftingError.Unusable)),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `a failed request keeps its reason`() = runTest {
        val error = GenerationError.Access(DataError.Network)
        val (_, write) = writer(TextEvent.Delta("The key"), TextEvent.Failed(error))

        assertEquals(
            listOf(WritingProgress.Writing("The key"), WritingProgress.Failed(DraftingError.Generation(error))),
            write(story, BeatAsk.Next(), drafter).toList(),
        )
    }

    @Test
    fun `the request goes to the chosen model, tuned, in the story's session`() = runTest {
        val (generator, write) = writer(done)

        write(story, BeatAsk.Next(), drafter).toList()

        val request = generator.requests.single()
        assertEquals(drafter.model, request.model)
        // Capped at what a beat of the default length holds, with room to finish its sentence.
        assertEquals(drafter.tuning.copy(maxTokens = 282), request.tuning)
        assertEquals("story-3", request.sessionId)
    }

    @Test
    fun `a model that may reason keeps the player's tuning, since reasoning shares the token limit`() = runTest {
        val (generator, write) = writer(done)
        val thinker = drafter.copy(model = drafter.model.copy(reasoning = thinking))

        write(story, BeatAsk.Next(), thinker).toList()

        assertEquals(drafter.tuning, generator.requests.single().tuning)
    }

    @Test
    fun `the player's own lower cap holds`() = runTest {
        val (generator, write) = writer(done)
        val capped = drafter.copy(tuning = drafter.tuning.copy(maxTokens = 90))

        write(story, BeatAsk.Next(), capped).toList()

        assertEquals(90, generator.requests.single().tuning.maxTokens)
    }

    @Test
    fun `a model with a small context is given fewer beats, leaving room for its reply`() = runTest {
        val long = story.copy(
            beats = story.beats + (4..12).map { n ->
                val kind = if (n % 2 == 0) Beat.Kind.Turn else Beat.Kind.Narration
                Beat(BeatId("b$n"), kind, "Beat $n ".padEnd(1_500, '.'))
            },
        )
        val small = drafter.copy(model = drafter.model.copy(contextLength = 8_192))
        val (generator, write) = writer(done)

        write(long, BeatAsk.Next(), drafter).toList()
        write(long, BeatAsk.Next(), small).toList()

        val (roomy, tight) = generator.requests.map { request ->
            (4..12).count { "Beat $it " in request.messages.transcript() }
        }
        assertEquals(8, roomy, "Twelve thousand characters of the newest beats")
        assertEquals(1, tight)
    }

    @Test
    fun `only a beat a model wrote is written again`() = runTest {
        val (_, write) = writer(done)
        val onTurn = story.copy(beats = story.beats.dropLast(1))

        assertFailsWith<IllegalArgumentException> { write(onTurn, BeatAsk.Again(), drafter).toList() }
    }

    @Test
    fun `the lore cards are listed after the people, as the player wrote them`() = runTest {
        val cards = listOf(
            LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Burned down the summer Mom left"),
            LoreCard(LoreId("guild"), LoreKind.Group, "The Ferrymen"),
        )
        val ask = prompted(story.copy(setup = story.setup.copy(lore = cards)), BeatAsk.Next())

        assertTrue(
            "Places, things and lore in the story:\n- The Old Mill (a place): Burned down the summer Mom left\n" +
                "- The Ferrymen (a group)" in ask,
        )
        assertFalse("Places, things and lore" in prompted(story, BeatAsk.Next()), "left out while there are none")
    }

    @Test
    fun `no secret reaches the prompt`() = runTest {
        assertFalse("forged" in prompted(story, BeatAsk.Next()))
    }

    @Test
    fun `writing again leaves the turned-down beat out of the story and quotes it as turned down`() = runTest {
        val transcript = prompted(story, BeatAsk.Again(reason = "Too neat."))

        assertEquals(1, Regex("Maren does not pull away").findAll(transcript).count())
        assertTrue("turned down this version" in transcript)
    }

    @Test
    fun `the prompt for the next beat`() = runTest {
        assertGolden("beat-next", prompted(story, BeatAsk.Next()))
    }

    @Test
    fun `the prompt marks each turn as the player meant it`() = runTest {
        val turns = story.copy(
            beats = story.beats + listOf(
                Beat(BeatId("b4"), Beat.Kind.Turn, "Saints don't haggle?", TurnMode.Say),
                Beat(BeatId("b5"), Beat.Kind.Narration, "Maren laughs once."),
                Beat(BeatId("b6"), Beat.Kind.Turn, "She is counting the coins again.", TurnMode.Think),
                Beat(BeatId("b7"), Beat.Kind.Narration, "The rain eases."),
                Beat(BeatId("b8"), Beat.Kind.Turn, "A bell rings out over the flats.", TurnMode.Story),
            ),
        )
        assertGolden("beat-modes", prompted(turns, BeatAsk.Next()))
    }

    @Test
    fun `the prompt carries the story's style and the player's standing note`() = runTest {
        val styled = story.copy(
            style = StoryStyle(
                length = StoryStyle.Length.Long,
                dialogue = StoryStyle.Dialogue.Rich,
                pace = StoryStyle.Pace.Slow,
                note = "Keep Maren's lines short.",
            ),
        )
        assertGolden("beat-styled", prompted(styled, BeatAsk.Next(guide = "Maren lies about the coins.")))
    }

    @Test
    fun `the prompt for the next beat with a direction`() = runTest {
        assertGolden(
            "beat-guided",
            prompted(story, BeatAsk.Next(guide = "Maren lies about the coins.")),
        )
    }

    @Test
    fun `the prompt for writing the last beat again`() = runTest {
        assertGolden("beat-again", prompted(story, BeatAsk.Again()))
    }

    @Test
    fun `the prompt for writing the last beat again for a reason, with a direction`() = runTest {
        val ask = BeatAsk.Again(guide = "Keep it in the rain.", reason = "Too neat. She gives the answer away.")
        assertGolden("beat-again-reason", prompted(story, ask))
    }

    @Test
    fun `a story with no choices still makes a prompt`() = runTest {
        val bare = Story(StoryId("s"), StorySetup(), listOf(Beat(BeatId("b"), Beat.Kind.Opening, "It begins.")))
        assertGolden("beat-bare", prompted(bare, BeatAsk.Next()))
    }

    @Test
    fun `a long story carries its newest beats and says the earlier ones are left out`() = runTest {
        val long = story.copy(
            beats = (1..40).map { Beat(BeatId("b$it"), Beat.Kind.Narration, "Beat $it. " + "x".repeat(500)) },
        )
        val transcript = prompted(long, BeatAsk.Next())

        assertTrue("its earlier beats left out" in transcript)
        assertTrue("Beat 40." in transcript)
        assertFalse("Beat 1." in transcript)
    }

    private val alex = Character(CharacterId("alex"), name = "Alex", properties = listOf(Property("Body", "a boy")))

    /** The story with Alex playing it, read into a ledger beat by beat: Alex became a girl as Maren took the key. */
    private val read = story.copy(setup = story.setup.copy(protagonist = alex))

    private suspend fun readLedger(): InMemoryLedgers {
        val (b1, b3) = BeatId("b1") to BeatId("b3")
        val scraped = Source.Scraper(b3)
        val girl = Fact(
            id = FactId("girl"),
            text = "a girl",
            about = setOf(alex.id),
            property = "Body",
            since = Moment.At(b3),
            replaces = CreationFacts.propertyId(alex.id, "Body"),
            audience = Audience.Visible,
        )
        val key = Fact(FactId("key"), "Maren gave Alex the key", setOf(maren.id, alex.id), since = Moment.At(b3))
        val ledgers = InMemoryLedgers()
        ledgers.append(
            read.id,
            listOf(
                LedgerOp.Scene(OpId("s1"), Source.Scraper(b1), b1, StoryTime("Thursday evening"), emptySet()),
                LedgerOp.Scene(OpId("s3"), scraped, b3, StoryTime("Sunday dawn"), setOf(maren.id)),
                LedgerOp.Establish(OpId("e1"), scraped, girl),
                LedgerOp.Establish(OpId("e2"), scraped, key),
                LedgerOp.Perceive(
                    OpId("p1"),
                    scraped,
                    Perception(PerceptionId("p1"), key.id, alex.id, Moment.At(b3), How.Witnessed),
                ),
                LedgerOp.Perceive(
                    OpId("p2"),
                    scraped,
                    Perception(PerceptionId("p2"), key.id, maren.id, Moment.At(b3), How.Witnessed),
                ),
            ),
        )
        return ledgers
    }

    @Test
    fun `the prompt carries what the story established, dated, and the people as they are now`() = runTest {
        val transcript = prompted(read, BeatAsk.Next(), readLedger())

        assertTrue("- Body: a girl" in transcript)
        assertTrue("(from the start until Sunday dawn, no longer true) Alex — Body: a boy" in transcript)
        assertTrue("(since Sunday dawn; known to you and Maren Kask alone) Maren gave Alex the key" in transcript)
        assertTrue("Now: Sunday dawn." in transcript)
        assertGolden("beat-remembered", transcript)
    }

    @Test
    fun `writing a beat again forgets what was read from the version turned down`() = runTest {
        val transcript = prompted(read, BeatAsk.Again(), readLedger())

        assertFalse("Maren gave Alex the key" in transcript)
        assertFalse("a girl" in transcript)
        assertTrue("- Body: a boy" in transcript)
    }

    @Test
    fun `a written beat carries what OpenRouter charged for it`() = runTest {
        val usage = Usage(promptTokens = 900, completionTokens = 120, cost = BigDecimal("0.0042"))
        val (_, write) = writer(TextEvent.Delta("The key is cold."), TextEvent.Completed(usage, cutOff = false))

        assertEquals(
            WritingProgress.Written("The key is cold.", BigDecimal("0.0042")),
            write(story, BeatAsk.Next(), drafter).toList().last(),
        )
    }

    @Test
    fun `a revision of the setup is marked after the beat it followed`() = runTest {
        val transcript = prompted(story.copy(revisedAfter = BeatId("b2")), BeatAsk.Next())

        val mark = "You lay your hand over hers, on the key.\n\n[The player revised the setup here"
        assertTrue(mark in transcript)
        assertFalse("since the earliest beats" in transcript)
    }

    @Test
    fun `a revision before the beats in view is said before them`() = runTest {
        val long = story.copy(
            beats = (1..40).map { Beat(BeatId("b$it"), Beat.Kind.Narration, "Beat $it. " + "x".repeat(500)) },
            revisedAfter = BeatId("b1"),
        )
        assertTrue("The player revised the setup since the earliest beats" in prompted(long, BeatAsk.Next()))
    }
}
