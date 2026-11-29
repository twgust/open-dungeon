package dev.opendungeon.domain.continuity

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Check
import dev.opendungeon.domain.ledger.CreationFacts
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ReadBeatTest {

    private val noon = BeatId("noon")
    private val dawn = BeatId("dawn")

    /** The ledger as the opening left it: the setup's facts and a read of dawn, Mom there. */
    private val log = listOf(
        LedgerOp.Scene(
            OpId("dawn-scene"),
            Source.Scraper(dawn),
            dawn,
            StoryTime("Sunday, dawn"),
            setOf(mom.id),
        ),
    )
    private val ledger = DefaultStoryLedgers.fold(linden, log)

    private fun record(
        text: String,
        about: List<String> = emptyList(),
        involved: List<String> = emptyList(),
        property: String = "",
        visible: Boolean = false,
        public: Boolean = false,
        knownBy: List<String> = emptyList(),
        unsureOf: List<String> = emptyList(),
        replaces: String = "",
        key: String = "",
        concerns: List<String> = emptyList(),
    ) = RecordReading(key, text, about, involved, property, public, visible, knownBy, unsureOf, concerns, replaces)

    private val reading = BeatReading(
        time = " ",
        newcomers = emptyList(),
        present = listOf("c3", "you", "nobody"),
        record = listOf(
            record("a girl", about = listOf("you"), property = "body ", visible = true),
            record("sixteen", about = listOf("you"), property = "Age", visible = true),
            record(
                "Saga promised to keep your secret from Helga",
                about = listOf("c3"),
                knownBy = listOf("c3"),
                unsureOf = listOf("c2", "c3"),
            ),
            record("  "),
            record("loud", property = "Voice"),
            record("Helga will call the police at noon", about = listOf("c1"), involved = listOf("c2")),
        ),
        tell = listOf(
            TellReading(fact = "[f1]", to = listOf("c3", "c2"), by = "c2", unsure = true),
            TellReading(fact = "f9", to = listOf("c1"), by = "", unsure = false),
        ),
    )

    private suspend fun read(
        answer: Outcome<Any, GenerationError> = Outcome.Success(reading),
        before: Ledger = ledger,
        story: Story = linden,
    ) = ScriptedStructuredGenerator(answer).let { generator ->
        generator to DefaultReadBeat(generator, CountingIds())(story, before, noon, reader)
    }

    @Test
    fun `a reading becomes one scene and the facts it holds up, all from the beat's scraper`() = runTest {
        val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read().second).value

        assertTrue(ops.all { it.source == Source.Scraper(noon) })
        val scene = assertIs<LedgerOp.Scene>(ops.first())
        assertEquals(setOf(saga.id), scene.present, "you and handles that name no one are left out")
        assertEquals(StoryTime("Sunday, dawn"), scene.time, "no time given keeps the last scene's")
        assertEquals(ReadBeat.digest(linden, noon), scene.read)

        val facts = ops.filterIsInstance<LedgerOp.Establish>().map { it.fact }
        assertEquals(
            listOf(
                "a girl",
                "Saga promised to keep your secret from Helga",
                "loud",
                "Helga will call the police at noon",
            ),
            facts.map { it.text },
            "a blank claim and an age that did not change are not new",
        )
        val body = facts.first()
        assertEquals("Body", body.property, "the ledger's own spelling of the label")
        assertEquals(CreationFacts.propertyId(alex.id, "Body"), body.replaces)
        assertEquals(Audience.Visible, body.audience)
        assertEquals(null, facts[2].property, "a property of nobody is a plain fact")
    }

    @Test
    fun `a handle written into a fact's text is spelled as the name it stands for`() = runTest {
        val named = BeatReading(
            time = "",
            newcomers = listOf(NewcomerReading(handle = "new1", name = "Lina", role = "Helga's niece")),
            present = emptyList(),
            record = listOf(record("c1 told [c3] that new1 is staying, and c9 left", about = listOf("c1"))),
            tell = emptyList(),
        )

        val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read(Outcome.Success(named)).second).value

        val text = ops.filterIsInstance<LedgerOp.Establish>().single().fact.text
        assertEquals(
            "${linden.setup.cast[0].name} told ${linden.setup.cast[2].name} that Lina is staying, and c9 left",
            text,
        )
    }

    @Test
    fun `you perceive what is recorded, the unclear are unsure, and a telling names its teller`() = runTest {
        val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read().second).value
        val after = DefaultStoryLedgers.fold(linden, log + ops)
        val promise = after.entries.single { it.fact.text.startsWith("Saga promised") }

        assertTrue(after.knows(alex.id, promise.id))
        assertTrue(after.knows(saga.id, promise.id))
        assertEquals(Certainty.Unsure, after.learned(helga.id, promise.id, includeUnsure = true)?.certainty)
        assertTrue(!after.knows(helga.id, promise.id), "unsure is not known until the player confirms it")

        val diary = CreationFacts.secretId(helga.id)
        val told = assertIs<How.Told>(after.learned(saga.id, diary, includeUnsure = true)?.how)
        assertEquals(helga.id, told.by)
        assertEquals(1, after.perceptions(diary).count { it.who == helga.id }, "who knew already learns nothing")
        assertEquals(2, after.checks.filterIsInstance<Check.Unsure>().size)
        assertEquals(
            listOf("a girl"),
            after.properties(alex.id).filter { it.fact.property == "Body" }.map { it.fact.text },
        )
    }

    @Test
    fun `whoever is involved in a fact knows it, even away from the scene`() = runTest {
        val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read().second).value
        val after = DefaultStoryLedgers.fold(linden, log + ops)
        val plan = after.entries.single { it.fact.text.startsWith("Helga will call") }

        assertTrue(after.knows(helga.id, plan.id), "who made the plan knows it")
        assertTrue(!after.knows(mom.id, plan.id), "who it is about does not, unless involved or present")
    }

    @Test
    fun `someone new is met, named by their handle in the reading, and a name already known is that person`() =
        runTest {
            val meeting = reading.copy(
                newcomers = listOf(
                    NewcomerReading("new1", name = "Lina", role = "Helga's niece"),
                    NewcomerReading("new2", name = "helga berg", role = ""),
                    NewcomerReading("new3", name = " ", role = ""),
                ),
                present = listOf("new1", "NEW2"),
                record = listOf(
                    record("Lina is staying the summer", about = listOf("new1"), involved = listOf("new1")),
                ),
                tell = emptyList(),
            )

            val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read(Outcome.Success(meeting)).second).value
            val after = DefaultStoryLedgers.fold(linden, log + ops)

            val lina = after.newcomers.single()
            assertEquals(
                Triple("Lina", "Helga's niece", noon),
                Triple(lina.name, lina.role, (lina.at.moment as Moment.At).beat),
            )
            assertEquals(setOf(lina.id, helga.id), after.present(checkNotNull(after.point(Moment.At(noon)))))
            val stay = after.entries.single { it.fact.text.startsWith("Lina is staying") }
            assertEquals(setOf(lina.id), stay.fact.about)
            assertTrue(after.knows(lina.id, stay.id))
        }

    @Test
    fun `a beat read again meets the same person under the same id, so what other reads say still names them`() =
        runTest {
            val first = reading.copy(
                newcomers = listOf(NewcomerReading("new1", name = "Lina", role = "")),
                present = listOf("new1"),
                record = emptyList(),
                tell = emptyList(),
            )
            val ops = assertIs<Outcome.Success<List<LedgerOp>>>(read(Outcome.Success(first)).second).value
            val lina = DefaultStoryLedgers.fold(linden, log + ops).newcomers.single().id

            val again = DefaultStoryLedgers.fold(linden, log + ops)
            val repeat = assertIs<Outcome.Success<List<LedgerOp>>>(read(Outcome.Success(first), again).second).value

            assertEquals(lina, assertIs<LedgerOp.Meet>(repeat.first()).person)
            assertEquals(setOf(lina), repeat.filterIsInstance<LedgerOp.Scene>().single().present)
        }

    @Test
    fun `the prompt names people and facts by handle, with what is true of them before the beat`() = runTest {
        val (generator, _) = read()
        val ask = (generator.requests.single().messages.last() as ChatMessage.User).text

        assertTrue(
            "\"You\" (you) is the player's character, Alex Lind, a sixteen-year-old; Body: a boy; Age: sixteen." in ask,
        )
        assertTrue("- c2: Helga Berg, the neighbour" in ask)
        assertTrue("- [f1] (since the start; known by Helga Berg (c2)) Helga has read your diary" in ask)
        assertTrue("The last scene: Sunday, dawn; present besides you: Ingrid Lind (c1)." in ask)
        val beat = "Beat 2, the beat to read:\n[The player's turn: what you do]\nI text Saga to come over.\n[Story]"
        assertTrue(beat in ask)
    }

    @Test
    fun `lore cards are named by handle, and a fact concerns the cards its reading names`() = runTest {
        val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Burned down the summer Mom left")
        val key = LoreCard(LoreId("key"), LoreKind.Thing, "Grandpa's key")
        val story = linden.copy(setup = linden.setup.copy(lore = listOf(mill, key)))
        val answer = reading.copy(
            record = listOf(
                record(
                    "Saga hid Grandpa's key in the Old Mill",
                    involved = listOf("c3"),
                    concerns = listOf("l2", "[L1]", "l9"),
                ),
                record("in the Old Mill", about = listOf("c3"), property = "Where", concerns = listOf("l1")),
            ),
            tell = emptyList(),
        )

        val (generator, outcome) = read(Outcome.Success(answer), story = story)
        val facts = assertIs<Outcome.Success<List<LedgerOp>>>(outcome).value
            .filterIsInstance<LedgerOp.Establish>().map { it.fact }

        assertEquals(setOf(key.id, mill.id), facts[0].concerns, "a handle that names no card is left out")
        assertEquals(emptySet(), facts[1].concerns, "a property is someone's, not a card's")
        val ask = (generator.requests.single().messages.last() as ChatMessage.User).text
        assertTrue(
            "Places, things and lore, by handle:\n- l1: The Old Mill (a place): Burned down the summer Mom left\n" +
                "- l2: Grandpa's key (a thing)" in ask,
        )
    }

    @Test
    fun `a thought or the player's own words are marked for what they are, and a mode changes the digest`() = runTest {
        val thought = linden.copy(
            beats = linden.beats.map {
                if (it.kind == Beat.Kind.Turn) it.copy(mode = TurnMode.Think) else it
            },
        )
        val generator = ScriptedStructuredGenerator(Outcome.Success(reading))
        DefaultReadBeat(generator, CountingIds())(thought, ledger, noon, reader)
        val ask = (generator.requests.single().messages.last() as ChatMessage.User).text

        assertTrue("[The player's turn: what you think; nobody else perceives it]\nI text Saga" in ask)
        assertNotEquals(ReadBeat.digest(linden, noon), ReadBeat.digest(thought, noon))
    }

    @Test
    fun `a beat told part by part is read with who alone perceived each part and who spoke, and speakers were there`() =
        runTest {
            val told = Telling(
                listOf(
                    Told("Saga stares at you from the doorway."),
                    Told("You pray she cannot tell.", Hearers.You),
                    Told("\"Is that you?\" Helga calls from her hedge.", speaker = Speaker.Person(helga.id)),
                    Told("\"Hi, Mrs Berg,\" the postman says.", speaker = Speaker.Unnamed("the postman")),
                ),
            )
            val whisper = Telling(listOf(Told("I text Saga to come over.", Hearers.Only(setOf(saga.id)))))
            val voiced = linden.copy(
                beats = listOf(
                    linden.beats[0],
                    linden.beats[1].copy(tellings = listOf(whisper)),
                    Beat(noon, Beat.Kind.Narration, told.text, tellings = listOf(told)),
                ),
            )
            val generator = ScriptedStructuredGenerator(Outcome.Success(reading.copy(present = emptyList())))

            val ops = assertIs<Outcome.Success<List<LedgerOp>>>(
                DefaultReadBeat(generator, CountingIds())(voiced, ledger, noon, reader),
            ).value
            val ask = (generator.requests.single().messages.last() as ChatMessage.User).text

            assertTrue("[The player's turn: what you say, heard only by Saga (c3)]\nI text Saga" in ask)
            assertTrue("[Story, told part by part]\nSaga stares at you from the doorway." in ask)
            assertTrue("\n[only you perceive this] You pray she cannot tell." in ask)
            assertTrue("\n[Helga Berg (c2) speaks and acts] \"Is that you?\"" in ask)
            assertTrue("\n[the postman, not in the cast, speaks and acts] " in ask)
            assertEquals(setOf(helga.id), assertIs<LedgerOp.Scene>(ops.first()).present)
        }

    @Test
    fun `a failed request is a generation failure`() = runTest {
        assertEquals(
            Outcome.Failure(DraftingError.Generation(GenerationError.Refused)),
            read(Outcome.Failure(GenerationError.Refused)).second,
        )
    }

    @Test
    fun `only a beat a model wrote is read, and its digest follows the turn it answers`() = runTest {
        assertFailsWith<IllegalArgumentException> {
            DefaultReadBeat(ScriptedStructuredGenerator(Outcome.Success(reading)), CountingIds())(
                linden,
                ledger,
                BeatId("t1"),
                reader,
            )
        }
        val rewritten = linden.copy(
            beats = linden.beats.map { if (it.id == BeatId("t1")) it.copy(text = "I wait.") else it },
        )
        assertNotEquals(ReadBeat.digest(linden, noon), ReadBeat.digest(rewritten, noon))
        assertEquals(ReadBeat.digest(linden, dawn), ReadBeat.digest(rewritten, dawn))
    }

    @Test
    fun `every description names a field the schema has, and every field is described`() {
        val names = listOf(
            BeatReading.serializer(),
            NewcomerReading.serializer(),
            RecordReading.serializer(),
            TellReading.serializer(),
        )
            .flatMap { serializer ->
                val descriptor = serializer.descriptor
                (0 until descriptor.elementsCount).map { "${descriptor.serialName}.${descriptor.getElementName(it)}" }
            }
        assertEquals(names.toSet(), BeatReading.DESCRIPTIONS.keys)
    }
}
