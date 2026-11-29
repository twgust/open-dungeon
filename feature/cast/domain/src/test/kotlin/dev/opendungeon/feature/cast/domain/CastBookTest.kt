package dev.opendungeon.feature.cast.domain

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.CreationFacts
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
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
import dev.opendungeon.domain.story.Feature
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Voice
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The linden story: Alex wakes up a girl at dawn with only Mom home, Saga comes over at noon, and Helga, who
 * has read Alex's diary, sees Alex from her hedge in the afternoon.
 */
class CastBookTest {

    private val alex = Character(
        id = CharacterId("alex"),
        name = "Alex",
        role = "a sixteen-year-old",
        properties = listOf(Property("Body", "a boy"), Property("Age", "sixteen")),
    )
    private val mom = Character(CharacterId("mom"), name = "Ingrid", role = "your mother")
    private val helga = Character(
        CharacterId("helga"),
        name = "Helga",
        role = "the neighbour",
        secret = Secret.Sealed("Helga has read your diary"),
    )
    private val saga = Character(CharacterId("saga"), name = "Saga")
    private val pip = Character(CharacterId("pip"), name = "Pip", properties = listOf(Property("Species", "house cat")))

    private val dawn = BeatId("dawn")
    private val noon = BeatId("noon")
    private val afternoon = BeatId("afternoon")

    private val story = Story(
        id = StoryId("linden"),
        title = "Linden",
        setup = StorySetup(protagonist = alex, cast = listOf(mom, helga, saga, pip)),
        beats = listOf(
            Beat(dawn, Beat.Kind.Opening, "You wake up a girl."),
            Beat(noon, Beat.Kind.Narration, "Saga comes over."),
            Beat(afternoon, Beat.Kind.Narration, "Helga waves from her hedge."),
        ),
    )

    private val girl = Fact(
        FactId("girl"),
        "a girl",
        setOf(alex.id),
        "Body",
        Moment.At(dawn),
        replaces = CreationFacts.propertyId(alex.id, "Body"),
        audience = Audience.Visible,
    )
    private val plan = Fact(FactId("plan"), "Saga will tell the school you moved away", since = Moment.At(noon))

    private val log = listOf(
        scene(dawn, "Sunday, dawn"),
        knewFromTheStart("p-boy-mom", CreationFacts.propertyId(alex.id, "Body"), mom.id),
        knewFromTheStart("p-age-mom", CreationFacts.propertyId(alex.id, "Age"), mom.id),
        scene(noon, "Sunday noon", saga),
        scene(afternoon, "Sunday afternoon", helga),
        LedgerOp.Establish(OpId("o-girl"), Source.Scraper(dawn), girl),
        LedgerOp.Establish(OpId("o-plan"), Source.Scraper(noon), plan),
        perceive("p-plan-you", plan.id, alex.id, noon),
        perceive("p-plan-saga", plan.id, saga.id, noon),
        perceive("p-plan-mom", plan.id, mom.id, noon, Certainty.Unsure),
    )

    private fun scene(beat: BeatId, time: String, vararg present: Character) = LedgerOp.Scene(
        OpId("s-${beat.value}"),
        Source.Scraper(beat),
        beat,
        StoryTime(time),
        present.mapTo(HashSet()) { it.id },
    )

    private fun knewFromTheStart(id: String, fact: FactId, who: CharacterId) = LedgerOp.Perceive(
        OpId(id),
        Source.Creation,
        Perception(PerceptionId(id), fact, who, Moment.Start, How.FromTheStart),
    )

    private fun perceive(
        id: String,
        fact: FactId,
        who: CharacterId,
        at: BeatId,
        certainty: Certainty = Certainty.Sure,
    ) = LedgerOp.Perceive(
        OpId(id),
        Source.Scraper(at),
        Perception(PerceptionId(id), fact, who, Moment.At(at), How.Witnessed, certainty),
    )

    private val stories = InMemoryStories(story)
    private val logs = InMemoryLedgers(mapOf(story.id to log))
    private val book = DefaultCastBook(DefaultStoryLedgers(stories, logs), logs, stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    private suspend fun sheet(person: Character, at: Int? = null, author: Boolean = false): PersonSheet =
        checkNotNull(book.person(story.id, person.id, at, author).first())

    @Test
    fun `the people list puts you first, with what the player knows of each now`() = runTest {
        val people = checkNotNull(book.people(story.id).first())

        assertEquals(listOf("Alex", "Ingrid", "Helga", "Saga", "Pip"), people.people.map { it.name })
        assertTrue(people.people.first().you)
        assertEquals("sixteen · a girl", people.people.first().summary)
        assertEquals(1, people.people.first().changed)
        assertEquals("house cat", people.people.last().summary, "a cat's species is as much a property as an age")
        assertEquals(1, people.checks)
    }

    @Test
    fun `the past keeps its own truth, and the clock says where the sheet stands`() = runTest {
        val start = sheet(alex, at = 0)
        assertEquals(listOf("a boy", "sixteen"), start.now.map { it.value })
        assertTrue(start.time.showing.isStart)

        val now = sheet(alex)
        assertTrue(now.time.isNow)
        assertEquals("Sunday afternoon", now.time.showing.time)
        val body = now.now.single { it.label == "Body" }
        assertEquals("a girl", body.value)
        assertEquals(Author.Story, body.by)
        assertEquals(listOf(PastValue("a boy", TimeMark(0, null))), body.before)
    }

    @Test
    fun `a sealed secret and what the player has not learned stay sealed until the author looks`() = runTest {
        assertEquals(ShownSecret.Sealed, sheet(helga).secret)
        val diary = sheet(helga).knows.single { it.fact == CreationFacts.secretId(helga.id) }
        assertNull(diary.text)

        val authored = sheet(helga, author = true)
        assertEquals(ShownSecret.Shown("Helga has read your diary", sealed = true), authored.secret)
        assertEquals("Helga has read your diary", authored.knows.single { it.fact == diary.fact }.text)
    }

    @Test
    fun `what someone knows says how, and what they missed is listed`() = runTest {
        val helgaNow = sheet(helga)
        val sawGirl = helgaNow.knows.single { it.fact == girl.id }
        assertEquals(Learning.Saw, sawGirl.how)
        assertEquals("Alex · Body", sawGirl.about)
        assertEquals(
            listOf(CreationFacts.propertyId(pip.id, "Species"), plan.id),
            helgaNow.unaware.map { it.fact },
            "she has never seen the cat, and was not there for the plan",
        )

        val momNow = sheet(mom)
        val boy = momNow.knows.single { it.fact == CreationFacts.propertyId(alex.id, "Body") }
        assertTrue(boy.stale, "Mom knew her son, has not seen Alex since, and still thinks so")
        assertEquals(listOf(Surprise("Body", "a girl", "a boy")), momNow.surprises)
        val unsure = assertIs<CheckLine.Unsure>(momNow.checks.single())
        assertEquals(PerceptionId("p-plan-mom"), unsure.perception)
    }

    @Test
    fun `fixing the record rewords a property, from now on starts a new value and keeps the old`() = runTest {
        book.person(story.id, pip.id, null, false).test {
            assertEquals(listOf("house cat"), awaitItem().now())

            book.setProperty(story.id, pip.id, "species", "a talking cat", Verb.FixTheRecord)
            val fixed = checkNotNull(awaitItem())
            assertEquals(listOf("a talking cat"), fixed.now.map { it.value })
            assertEquals("species", fixed.now.single().label, "the label is the player's to fix too")
            assertEquals(emptyList(), fixed.now.single().before, "a fix has no past")

            book.setProperty(story.id, pip.id, "Species", "Emperor of the Nine Moons' cat", Verb.FromNowOn)
            val changed = checkNotNull(awaitItem()).now.single()
            assertEquals("Emperor of the Nine Moons' cat", changed.value)
            assertEquals(3, changed.since.order)
            assertEquals(listOf("a talking cat"), changed.before.map { it.value })

            book.setProperty(story.id, pip.id, "Age", "nine lives in", Verb.FixTheRecord)
            val aged = checkNotNull(awaitItem()).now
            assertEquals(listOf("Age", "species"), aged.map { it.label })
            assertTrue(aged.first().since.isStart, "a property fixed in is true from the start")
        }
    }

    @Test
    fun `knowledge is edited by never knew, knew all along and learns it now, and checks settle`() = runTest {
        book.neverKnew(story.id, PerceptionId("p-plan-saga"))
        assertTrue(sheet(saga).knows.none { it.fact == plan.id })

        book.knewAllAlong(story.id, helga.id, plan.id)
        assertEquals(Learning.Witnessed, sheet(helga).knows.single { it.fact == plan.id }.how)
        assertEquals(2, sheet(helga).knows.single { it.fact == plan.id }.since.order)

        book.learnsNow(story.id, pip.id, plan.id)
        val pipKnows = sheet(pip).knows.single { it.fact == plan.id }
        assertEquals(Learning.Told(null), pipKnows.how)
        assertEquals(3, pipKnows.since.order)

        book.confirm(story.id, PerceptionId("p-plan-mom"))
        assertEquals(emptyList(), sheet(mom).checks)
        assertTrue(sheet(mom).knows.single { it.fact == plan.id }.let { !it.unsure })
    }

    @Test
    fun `an edit that lost its place waits on its person's sheet until it is let go`() = runTest {
        val lost = LedgerOp.Establish(
            OpId("o-lost"),
            Source.Player,
            Fact(FactId("lost"), "a red scarf", setOf(saga.id), "Wears", Moment.At(BeatId("written-again"))),
        )
        logs.append(story.id, listOf(lost))
        assertEquals(listOf<CheckLine>(CheckLine.Detached(lost.id, "a red scarf")), sheet(saga).checks)
        assertEquals(2, checkNotNull(book.people(story.id).first()).checks, "Mom's unsure plan, and the scarf")

        book.dismiss(story.id, lost.id)

        assertEquals(emptyList(), sheet(saga).checks)
        assertEquals(1, checkNotNull(book.people(story.id).first()).checks)
    }

    @Test
    fun `retracting a change brings back what it replaced`() = runTest {
        book.retract(story.id, girl.id)

        assertEquals("a boy", sheet(alex).now.single { it.label == "Body" }.value)
    }

    @Test
    fun `the card is edited in place, and how they started stays with the ledger`() = runTest {
        val text = CardText.of(helga).copy(
            name = "Helga Berg",
            says = "Lovely morning.\n\nAnd you are?",
            habits = "prunes the hedge — when she is listening",
            looks = "! a green gardening hat\nmud on her knees",
            personality = "nosy, kind,",
        )

        assertEquals(Outcome.Success(Unit), book.editCard(story.id, helga.id, text))

        val card = sheet(helga, author = true).card
        assertEquals("Helga Berg", card.name)
        assertEquals(Voice(examples = listOf("Lovely morning.", "And you are?")), card.voice)
        assertEquals(listOf(Habit("prunes the hedge", "when she is listening")), card.habits)
        assertEquals(
            listOf(Feature("a green gardening hat", pinned = true), Feature("mud on her knees")),
            card.features,
        )
        assertEquals(listOf("nosy", "kind"), card.personality)
        assertEquals(helga.secret, stories.stored(story.id)?.setup?.cast?.get(1)?.secret)
        assertEquals(CardText.of(card), CardText.of(text.applyTo(helga)))
    }

    @Test
    fun `a property already held as given changes nothing, and a missing person or blank value is ignored`() = runTest {
        book.setProperty(story.id, pip.id, "Species", "house cat", Verb.FromNowOn)
        book.setProperty(story.id, CharacterId("nobody"), "Age", "old", Verb.FromNowOn)
        book.setProperty(story.id, pip.id, "Age", "  ", Verb.FromNowOn)

        assertEquals(emptyList(), logs.writes)
        assertNull(book.person(story.id, CharacterId("nobody"), null, false).first())
    }

    @Test
    fun `someone met in play is on the list and has a sheet, and writing their card keeps them`() = runTest {
        val lina = CharacterId("lina")
        logs.append(story.id, listOf(LedgerOp.Meet(OpId("m-lina"), Source.Scraper(noon), noon, lina, "Lina", null)))

        val met = checkNotNull(book.people(story.id).first()).people.last()
        assertEquals("Lina" to true, met.name to met.met)
        assertEquals("Lina", book.person(story.id, lina, null, false).first()?.card?.name)

        val text = CardText.of(Character(lina, name = "Lina")).copy(role = "Helga's niece", wants = "a summer away")
        assertEquals(Outcome.Success(Unit), book.editCard(story.id, lina, text))

        val kept = stories.stored(story.id)?.setup?.cast?.last()
        assertEquals(Character(lina, role = "Helga's niece", name = "Lina", wants = "a summer away"), kept)
        val row = checkNotNull(book.people(story.id).first()).people.last()
        assertEquals("Helga's niece" to false, row.role to row.met)
        assertEquals(1, book.people(story.id).first()?.people?.count { it.id == lina })
    }

    @Test
    fun `someone added by the player joins the cast with a new id, and nobody is added from blanks`() = runTest {
        assertEquals(Outcome.Success(null), book.addPerson(story.id, "  ", ""))
        assertEquals(Outcome.Success(null), book.addPerson(StoryId("gone"), "Lina", ""))
        assertEquals(emptyList(), stories.writes)

        val added = book.addPerson(story.id, " Lina ", "")

        assertEquals(Outcome.Success(CharacterId("new-1")), added)
        val row = checkNotNull(book.people(story.id).first()).people.last()
        assertEquals(Triple(CharacterId("new-1"), "Lina", null), Triple(row.id, row.name, row.role))
        assertEquals(false, row.met)
    }

    private fun PersonSheet?.now(): List<String?> = checkNotNull(this).now.map { it.value }
}
