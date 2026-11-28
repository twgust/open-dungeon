package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.tools.continuity.JUDGE
import dev.opendungeon.tools.continuity.KAEL
import dev.opendungeon.tools.continuity.MARA
import dev.opendungeon.tools.continuity.context.ContextBlock
import dev.opendungeon.tools.continuity.context.PolicySpec
import dev.opendungeon.tools.continuity.context.Reader
import dev.opendungeon.tools.continuity.ledger.EntryId
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScrapedKnowledgeTest {

    private class FakeScraper(vararg answers: Outcome<TurnReading, GenerationError>) : TurnScraper {
        private val queue = ArrayDeque(answers.toList())
        val prompts = mutableListOf<String>()

        override suspend fun read(
            messages: List<ChatMessage>,
            model: ModelChoice,
        ): Outcome<TurnReading, GenerationError> {
            prompts += messages.last().text
            return queue.removeFirst()
        }
    }

    private fun reading(
        time: String = "",
        present: List<String> = emptyList(),
        thoughts: List<String> = emptyList(),
        asides: List<AsideReading> = emptyList(),
        record: List<RecordReading> = emptyList(),
        tell: List<TellReading> = emptyList(),
    ): Outcome<TurnReading, GenerationError> =
        Outcome.Success(TurnReading(time, present, thoughts, asides, record, tell))

    private fun record(
        key: String,
        text: String,
        knownBy: List<String> = emptyList(),
        replaces: String = "",
        public: Boolean = false,
    ) = RecordReading(key, text, public, knownBy, replaces)

    /** A sound reading of each of the tiny story's four turns. */
    private fun tinyReadings(): Array<Outcome<TurnReading, GenerationError>> = arrayOf(
        reading(
            time = "dusk",
            present = listOf("kael"),
            record = listOf(record("n1", "The lighthouse is dark.", public = true)),
        ),
        reading(
            present = listOf("kael", "mara"),
            asides = listOf(AsideReading(listOf(2), emptyList())),
            record = listOf(
                record("n1", "Mara poisoned the wine."),
                record("n2", "Mara poured the wine.", listOf("kael", "mara")),
            ),
        ),
        reading(time = "night", record = listOf(record("n1", "You have the brass key."))),
        reading(
            present = listOf("mara"),
            record = listOf(record("n1", "Mara has the brass key.", listOf("mara"), replaces = "f4")),
        ),
    )

    private suspend fun play(
        scraped: ScrapedKnowledge,
        spec: String,
        scenario: Scenario,
        reader: Reader,
    ): List<ContextBlock> {
        val session = PolicySpec.parse(spec, listOf(scraped)).getOrThrow().open(scenario)
        scenario.turns.forEach { session.advance(it) }
        return session.contextFor(reader)
    }

    @Test
    fun `a character's transcript and ledger come from the scrape alone`() = runTest {
        val scraped = ScrapedKnowledge(SingleCallReader(FakeScraper(*tinyReadings()), JUDGE))

        val kael = play(scraped, "perceived/full+dated@scrape", tinyScenario(), Reader.Character(KAEL))

        assertEquals("What Kael knows, and when", kael.first().heading)
        assertEquals(
            listOf("- (since dusk) The lighthouse is dark.", "- (since dusk) Mara poured the wine."),
            kael.first().body.lines(),
        )
        assertFalse("phial" in kael.last().body, kael.last().body)
        assertTrue("Mara pours the wine." in kael.last().body, kael.last().body)
    }

    @Test
    fun `the narrator's dated ledger shows a replaced fact until its successor began`() = runTest {
        val scraped = ScrapedKnowledge(SingleCallReader(FakeScraper(*tinyReadings()), JUDGE))

        val dated = play(scraped, "none+dated@scrape", tinyScenario(), Reader.Narrator).first()

        assertTrue(
            "- (from night until night, no longer true) You have the brass key." in dated.body.lines(),
            dated.body,
        )
        assertTrue("- (since night) Mara has the brass key." in dated.body.lines(), dated.body)
    }

    @Test
    fun `the scraper never reads the scenario's own record`() = runTest {
        val scraper = FakeScraper(*tinyReadings())

        play(ScrapedKnowledge(SingleCallReader(scraper, JUDGE)), "none@scrape", tinyScenario(), Reader.Narrator)

        val first = scraper.prompts.first()
        assertTrue("(nothing yet)" in first, first)
        // The second turn's passages arrive as one text, with nothing saying the phial was private.
        assertTrue("[1] Mara pours the wine. [2] You alone see the phial." in scraper.prompts[1], scraper.prompts[1])
        assertTrue("present besides you: Kael (kael)." in scraper.prompts[1], scraper.prompts[1])
        assertTrue("[f1] (since dusk; public) The lighthouse is dark." in scraper.prompts[1], scraper.prompts[1])
    }

    @Test
    fun `every policy on one source reads the same scrape, paid for once`() = runTest {
        val scraper = FakeScraper(*tinyReadings())
        val scraped = ScrapedKnowledge(SingleCallReader(scraper, JUDGE))

        play(scraped, "full+dated@scrape", tinyScenario(), Reader.Narrator)
        play(scraped, "perceived/recent:1+common@scrape", tinyScenario(), Reader.Character(MARA))

        assertEquals(4, scraper.prompts.size)
        val trace = scraped.trace(tinyScenario())!!
        assertEquals(listOf(Replacement(EntryId("f4"), EntryId("f5"))), trace.steps[3].replaced)
        assertEquals(5, trace.ledger.entries.size)
    }

    @Test
    fun `what does not hold up is listed and left out`() = runTest {
        val scraper = FakeScraper(
            reading(present = listOf("kael", "ghost", "you")),
            reading(
                thoughts = listOf("I never typed this"),
                asides = listOf(AsideReading(listOf(9), listOf("kael"))),
                record = listOf(record("n1", "Mara poisoned the wine.", replaces = "f9")),
                tell = listOf(TellReading("f7", listOf("kael"))),
            ),
            reading(),
            reading(),
        )
        val scraped = ScrapedKnowledge(SingleCallReader(scraper, JUDGE))

        play(scraped, "none@scrape", tinyScenario(), Reader.Narrator)

        val steps = scraped.trace(tinyScenario())!!.steps
        assertEquals(setOf(KAEL), steps[0].present)
        assertEquals(listOf("present: no one has the id 'ghost'"), steps[0].rejected)
        assertEquals(
            listOf(
                "thought not in the player's line: \"I never typed this\"",
                "aside: the story has no sentence 9",
                "record n1: replaces 'f9', which is not in the ledger",
                "tell: no fact 'f7'",
            ),
            steps[1].rejected,
        )
        assertEquals(listOf(EntryId("f1")), steps[1].recorded)
    }

    @Test
    fun `a turn the scraper cannot read changes nothing and keeps the scene`() = runTest {
        val scraper = FakeScraper(
            reading(time = "dusk", present = listOf("kael")),
            Outcome.Failure(GenerationError.Access(DataError.MissingApiKey)),
            reading(),
            reading(),
        )
        val scraped = ScrapedKnowledge(SingleCallReader(scraper, JUDGE))

        play(scraped, "none@scrape", tinyScenario(), Reader.Narrator)

        val failed = scraped.trace(tinyScenario())!!.steps[1]
        assertEquals(setOf(KAEL), failed.present)
        assertEquals("dusk", failed.time)
        assertTrue(failed.error != null)
    }

    @Test
    fun `the prompt holds at most the slice of the ledger, the facts bearing on the turn first`() = runTest {
        val many =
            (1..6).map { record("n$it", "Kael fact $it.", listOf("kael")) } + record("m", "Mara fact.", listOf("mara"))
        val scraper = FakeScraper(reading(present = listOf("kael"), record = many), reading(), reading(), reading())
        val scraped = ScrapedKnowledge(SingleCallReader(scraper, JUDGE, slice = 2))

        play(scraped, "none@scrape", tinyScenario(), Reader.Narrator)

        val steps = scraped.trace(tinyScenario())!!.steps
        assertEquals(listOf(2, 2, 2), steps.drop(1).map { it.shown })
        assertEquals(7, steps[1].held)
        // Turn 2 names Mara, and Kael was in the last scene: Mara's fact and the newest of Kael's go in.
        assertTrue("Mara fact." in scraper.prompts[1] && "Kael fact 6." in scraper.prompts[1], scraper.prompts[1])
        assertFalse("Kael fact 5." in scraper.prompts[1], scraper.prompts[1])
    }

    @Test
    fun `a fact the ledger already holds is not recorded twice, and its key names the one held`() = runTest {
        val scraper = FakeScraper(
            reading(record = listOf(record("n1", "The lighthouse is dark.", public = true))),
            reading(
                record = listOf(record("n1", "the lighthouse is dark.")),
                tell = listOf(TellReading("n1", listOf(MARA.value))),
            ),
            reading(),
            reading(),
        )
        val scraped = ScrapedKnowledge(SingleCallReader(scraper, JUDGE))

        play(scraped, "none@scrape", tinyScenario(), Reader.Narrator)

        val trace = scraped.trace(tinyScenario())!!
        assertEquals(listOf("record n1: the ledger holds it already as f1"), trace.steps[1].rejected)
        assertEquals(1, trace.ledger.entries.size)
    }

    @Test
    fun `a scraped policy is named for it, and refused without a scraper`() {
        val scraped = ScrapedKnowledge(SingleCallReader(FakeScraper(), JUDGE))

        assertEquals(
            "perceived/recent:3+common+dated@scrape",
            PolicySpec.parse("perceived/recent:3+common+dated@scrape", listOf(scraped)).getOrThrow().name,
        )
        assertEquals(
            "perceived/recent:2@scrape",
            PolicySpec.parse("perceived/recent:2@scrape", listOf(scraped)).getOrThrow().name,
        )
        assertTrue(PolicySpec.parse("full+dated@scrape").isFailure)
        assertEquals("@scrape", PolicySpec.sourceOf("full@scrape"))
        assertNull(PolicySpec.sourceOf("perceived/full+dated"))
        assertNull(PolicySpec.parse("full+dated", listOf(scraped)).getOrThrow().name.takeIf { "@" in it })
    }
}
