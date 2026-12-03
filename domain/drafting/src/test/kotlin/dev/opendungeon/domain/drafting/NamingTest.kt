package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.CastMember
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.Phrase
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class NamingTest {

    private val draft = fullDraft.copy(
        genres = listOf(Phrase.Offered("Slice of life")),
        setting = Phrase.Own("a call centre in Leeds"),
    )

    private fun resolve(generator: QueuedStructuredGenerator) =
        DefaultResolveNameTradition(generator, nameTraditions, DefaultSentenceBuilder())

    private fun answer(id: String): Outcome<Any, GenerationError> = Outcome.Success(TraditionPayload(id))

    @Test
    fun `the model's choice of tradition is kept, and asked for once per story`() = runTest {
        val generator = QueuedStructuredGenerator(answer(" English "), answer("nordic"))
        val resolve = resolve(generator)

        assertEquals(Outcome.Success(tradition("english")), resolve(draft, drafter))
        assertEquals(Outcome.Success(tradition("english")), resolve(draft, drafter))
        assertEquals(1, generator.requests.size)

        assertEquals(Outcome.Success(tradition("nordic")), resolve(draft.copy(setting = Phrase.Own("Malmö")), drafter))
    }

    @Test
    fun `an answer that names no tradition is read as the open one`() = runTest {
        assertEquals(
            Outcome.Success(tradition("open")),
            resolve(QueuedStructuredGenerator(answer("elvish")))(draft, drafter),
        )
    }

    @Test
    fun `a failed request keeps its reason`() = runTest {
        val generator = QueuedStructuredGenerator(Outcome.Failure(GenerationError.Refused))

        assertEquals(
            Outcome.Failure(DraftingError.Generation(GenerationError.Refused)),
            resolve(generator)(draft, drafter),
        )
    }

    @Test
    fun `the request goes to the drafting model, in the draft's session`() = runTest {
        val generator = QueuedStructuredGenerator(answer("english"))

        resolve(generator)(draft, drafter)

        val request = generator.requests.single()
        assertEquals(drafter.model, request.model)
        assertEquals(drafter.tuning, request.tuning)
        assertEquals("draft-7", request.sessionId)
        assertEquals(listOf(TraditionPayload.EXAMPLE), request.examples)
    }

    @Test
    fun `the prompt for a story's tradition`() {
        val story = StoryBrief(DefaultSentenceBuilder()).of(draft, withPremise = true)

        assertGolden("tradition", TraditionPrompt(nameTraditions.all).messages(story).transcript())
    }

    @Test
    fun `a sample is a few of the tradition's names, none of them taken`() {
        val english = tradition("english")

        val sample = DefaultSampleNames(Random(7))(english, taken = listOf("Gary Johnson", "Karen"))

        assertEquals(SampleNames.FIRST, sample.feminine.size)
        assertEquals(SampleNames.FIRST, sample.masculine.size)
        assertEquals(SampleNames.FAMILY, sample.family.size)
        assertTrue(english.feminine.containsAll(sample.feminine) && english.family.containsAll(sample.family))
        assertTrue(listOf("Gary", "Johnson", "Karen").none { it in sample.masculine + sample.feminine + sample.family })
        assertTrue(DefaultSampleNames(Random(7))(tradition("open")).isEmpty)
    }

    @Test
    fun `samples differ from story to story`() {
        val sampler = DefaultSampleNames(Random(7))

        assertTrue(sampler(tradition("english")) != sampler(tradition("english")))
    }

    @Test
    fun `naming is prepared from the story's tradition, offering nobody's name twice`() = runTest {
        val gary = CastMember(Character(CharacterId("g"), name = "Gary"), CastMember.Origin.Own, inStory = true)
        val prepare =
            DefaultPrepareNaming(resolve(QueuedStructuredGenerator(answer("english"))), DefaultSampleNames(Random(1)))

        val naming = assertIs<Outcome.Success<Naming>>(prepare(draft.copy(cast = listOf(gary)), drafter)).value

        assertEquals(tradition("english"), naming.tradition)
        assertTrue("Gary" !in naming.offered.masculine)
    }

    @Test
    fun `the prompt notes for a medieval story let only strange power go its own way`() {
        val naming = Naming(tradition("old-norse"), NameSample(listOf("Sigrid"), listOf("Ulf"), emptyList()))

        val notes = NamingNotes(BundledNamingGuide()).of(draft, naming)

        assertTrue("such as a high mage" in notes, notes)
        assertTrue("Family names" !in notes, notes)
    }

    @Test
    fun `a tradition with no names offered falls back to the genre notes`() {
        val notes = NamingNotes(BundledNamingGuide()).of(draft, Naming(tradition("open"), NameSample.NONE))

        assertEquals(BundledNamingGuide().notes(draft), notes)
    }

    @Test
    fun `a mixed tradition draws on the traditions it names`() {
        val mixed = tradition("mixed")

        assertTrue(mixed.feminine.containsAll(tradition("korean").feminine))
        assertTrue(mixed.family.containsAll(tradition("west-african").family))
    }

    @Test
    fun `a broken tradition list is refused`() {
        fun entry(id: String, check: String = "real", from: List<String> = emptyList()) =
            TraditionEntry(id, "x", check, false, listOf("Ann"), listOf("Bob"), from = from)
        val open = TraditionEntry("open", "x", "open", false)

        assertFailsWith<IllegalArgumentException> { traditionsOf(listOf(entry("a"), entry("a"), open)) }
        assertFailsWith<IllegalArgumentException> { traditionsOf(listOf(entry("a", check = "strict"), open)) }
        assertFailsWith<IllegalArgumentException> { traditionsOf(listOf(entry("a", from = listOf("b")), open)) }
        assertFailsWith<IllegalArgumentException> { traditionsOf(listOf(entry("a"))) }
        assertFailsWith<IllegalArgumentException> {
            traditionsOf(listOf(TraditionEntry("a", "x", "real", false), open))
        }
    }
}
