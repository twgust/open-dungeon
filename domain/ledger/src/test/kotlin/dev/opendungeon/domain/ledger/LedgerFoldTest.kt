package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The linden story in miniature: Alex wakes up on Sunday as a girl. Mom saw her son on Thursday, Helga only knew
 * the son from before the story, and Saga is told on Sunday noon.
 */
class LedgerFoldTest {

    private val you = CharacterId("alex")
    private val mom = CharacterId("mom")
    private val helga = CharacterId("helga")
    private val saga = CharacterId("saga")

    private val thursday = BeatId("thursday")
    private val sundayDawn = BeatId("dawn")
    private val sundayNoon = BeatId("noon")
    private val sundayAfternoon = BeatId("afternoon")
    private val beats = listOf(thursday, sundayDawn, sundayNoon, sundayAfternoon)

    private var next = 0

    private fun id() = OpId("op${next++}")

    private fun scene(beat: BeatId, time: String, present: Set<CharacterId> = emptySet()) =
        LedgerOp.Scene(id(), Source.Scraper(beat), beat, StoryTime(time), present)

    private fun establish(fact: Fact, source: Source = Source.Creation) = LedgerOp.Establish(id(), source, fact)

    private fun perceive(
        fact: FactId,
        who: CharacterId,
        at: Moment,
        how: How = How.Witnessed,
        certainty: Certainty = Certainty.Sure,
        source: Source = Source.Creation,
        id: String = "p$next",
    ) = LedgerOp.Perceive(id(), source, Perception(PerceptionId(id), fact, who, at, how, certainty))

    private val boy = Fact(FactId("boy"), "a boy", setOf(you), "Body", audience = Audience.Visible)
    private val girl = Fact(
        FactId("girl"),
        "a girl",
        setOf(you),
        "Body",
        since = Moment.At(sundayDawn),
        replaces = boy.id,
        audience = Audience.Visible,
    )
    private val lina = Fact(FactId("lina"), "Mom arranged for you to show Lina around", since = Moment.At(thursday))
    private val fair =
        Fact(FactId("fair"), "The fair was on Saturday", since = Moment.At(thursday), audience = Audience.Public)

    private val base: List<LedgerOp> = listOf(
        scene(thursday, "Thursday evening", setOf(mom)),
        scene(sundayDawn, "Sunday, dawn"),
        scene(sundayNoon, "Sunday noon", setOf(saga)),
        scene(sundayAfternoon, "Sunday afternoon", setOf(helga)),
        establish(boy),
        perceive(boy.id, mom, Moment.Start, How.FromTheStart),
        perceive(boy.id, helga, Moment.Start, How.FromTheStart),
        perceive(boy.id, saga, Moment.Start, How.FromTheStart),
        establish(lina, Source.Scraper(thursday)),
        perceive(lina.id, you, Moment.At(thursday), source = Source.Scraper(thursday)),
        perceive(lina.id, mom, Moment.At(thursday), source = Source.Scraper(thursday)),
        perceive(
            lina.id,
            helga,
            Moment.At(thursday),
            How.Told(mom),
            source = Source.Scraper(thursday),
            id = "helga-lina",
        ),
        establish(fair, Source.Scraper(thursday)),
        establish(girl, Source.Scraper(sundayDawn)),
    )

    private fun fold(ops: List<LedgerOp> = base, beatList: List<BeatId> = beats) = LedgerFold.fold(ops, beatList, you)

    @Nested
    inner class Time {
        @Test
        fun `points run from the start through every beat, carrying the story's time`() {
            val ledger = fold()
            assertEquals(listOf(0, 1, 2, 3, 4), ledger.points.map { it.order })
            assertEquals(StoryTime("Sunday afternoon"), ledger.now.time)
            assertNull(ledger.start.time)
        }

        @Test
        fun `a beat nobody read keeps the time before it`() {
            val ledger = fold(base.filterNot { it is LedgerOp.Scene && it.beat == sundayNoon })
            assertEquals(StoryTime("Sunday, dawn"), ledger.points[3].time)
        }

        @Test
        fun `the past keeps its own truth`() {
            val ledger = fold()
            val thursdayPoint = ledger.points[1]
            assertEquals(listOf("a boy"), ledger.properties(you, thursdayPoint).map { it.fact.text })
            assertEquals(listOf("a girl"), ledger.properties(you).map { it.fact.text })
            assertEquals(listOf(boy.id), ledger.history(girl.id).map { it.id })
            assertEquals(ledger.points[2], ledger.entry(boy.id)?.until)
        }
    }

    @Nested
    inner class Knowing {
        @Test
        fun `public facts are known to everyone from when they hold`() {
            val ledger = fold()
            assertTrue(ledger.knows(helga, fair.id))
            assertFalse(ledger.knows(helga, fair.id, ledger.start))
        }

        @Test
        fun `whoever shares a scene with a visible change sees it, nobody else does`() {
            val ledger = fold()
            assertTrue(ledger.knows(you, girl.id, ledger.points[2]))
            assertTrue(ledger.knows(saga, girl.id, ledger.points[3]))
            assertEquals(How.Saw, ledger.learned(helga, girl.id)?.how)
            assertEquals(ledger.now, ledger.learned(helga, girl.id)?.at)
            assertFalse(ledger.knows(mom, girl.id))
        }

        @Test
        fun `someone who missed a change still holds the old fact`() {
            val ledger = fold()
            val boyForMom = ledger.knowledgeOf(mom).single { it.entry.id == boy.id }
            assertNull(boyForMom.endsForThem)
            val boyForSaga = ledger.knowledgeOf(saga).single { it.entry.id == boy.id }
            assertEquals(ledger.points[2], boyForSaga.endsForThem)
        }

        @Test
        fun `what changed since Helga last saw you is worked out from presence`() {
            val ledger = fold()
            val changes = ledger.changedSince(helga, you)
            assertEquals(listOf(girl.id), changes.map { it.now.id })
            assertEquals(boy.id, changes.single().theyKnow?.id)
            assertNull(ledger.lastTogether(helga, you))
            assertTrue(ledger.changedSince(saga, you).isEmpty())
        }

        @Test
        fun `what someone does not know is listed for the author`() {
            val ledger = fold()
            assertEquals(listOf(girl.id), ledger.unknownTo(mom).map { it.id })
            assertEquals(listOf(lina.id), ledger.unknownTo(saga).map { it.id })
        }
    }

    @Nested
    inner class Corrections {
        @Test
        fun `fixing the record rewords and redates a fact without adding to the story`() {
            val ledger = fold(
                base + LedgerOp.Amend(id(), Source.Player, lina.id, "Mom asked you to show Lina the fair", null) +
                    LedgerOp.Redate(id(), Source.Player, lina.id, Moment.Start),
            )
            val entry = ledger.entry(lina.id)
            assertEquals("Mom asked you to show Lina the fair", entry?.fact?.text)
            assertEquals(ledger.start, entry?.since)
            assertTrue(ledger.checks.isEmpty())
        }

        @Test
        fun `a retracted fact is gone, and what it replaced holds again`() {
            val ledger = fold(base + LedgerOp.Retract(id(), Source.Player, girl.id))
            assertNull(ledger.entry(girl.id))
            assertEquals(listOf("a boy"), ledger.properties(you).map { it.fact.text })
        }

        @Test
        fun `unperceiving removes one perception, a later telling still stands`() {
            val told =
                perceive(lina.id, saga, Moment.At(sundayNoon), How.Told(you), source = Source.Scraper(sundayNoon))
            val ledger = fold(
                base + told + LedgerOp.Unperceive(id(), Source.Player, PerceptionId("helga-lina")),
            )
            assertFalse(ledger.knows(helga, lina.id))
            assertTrue(ledger.knows(saga, lina.id))
        }

        @Test
        fun `a derived sighting can be taken back too`() {
            val ledger = fold(base + LedgerOp.Unperceive(id(), Source.Player, LedgerFold.sawId(girl.id, helga)))
            assertFalse(ledger.knows(helga, girl.id))
            assertTrue(ledger.checks.isEmpty())
        }

        @Test
        fun `an unsure perception is a check until confirmed, and does not count as known`() {
            val overheard = perceive(
                girl.id,
                helga,
                Moment.At(sundayNoon),
                certainty = Certainty.Unsure,
                source = Source.Scraper(sundayNoon),
                id = "overheard",
            )
            val unsure = fold(base + overheard)
            assertIs<Check.Unsure>(unsure.checks.single())
            assertFalse(unsure.knows(helga, girl.id, unsure.points[3]))
            assertTrue(unsure.knows(helga, girl.id, unsure.points[3], includeUnsure = true))

            val confirmed = fold(base + overheard + LedgerOp.Confirm(id(), Source.Player, PerceptionId("overheard")))
            assertTrue(confirmed.checks.isEmpty())
            assertTrue(confirmed.knows(helga, girl.id, confirmed.points[3]))
        }

        @Test
        fun `a correction whose fact is gone is detached, not lost`() {
            val fix = LedgerOp.Amend(id(), Source.Player, FactId("gone"), "anything", null)
            val ledger = fold(base + fix)
            assertEquals(listOf<Check>(Check.Detached(fix)), ledger.checks)
        }

        @Test
        fun `a scraper's ops from a beat taken back are dropped, a player's are detached`() {
            val later = BeatId("evening")
            val scraped = establish(Fact(FactId("x"), "something", since = Moment.At(later)), Source.Scraper(later))
            val change = establish(Fact(FactId("y"), "short hair", setOf(you), "Hair", Moment.At(later)), Source.Player)
            val ledger = fold(base + scraped + change)
            assertNull(ledger.entry(FactId("x")))
            assertEquals(listOf<Check>(Check.Detached(change)), ledger.checks)
        }

        @Test
        fun `a detached op the player lets go stops waiting, and letting go of anything else does nothing`() {
            val fix = LedgerOp.Amend(id(), Source.Player, FactId("gone"), "anything", null)
            val ledger = fold(base + fix + LedgerOp.Dismiss(id(), Source.Player, fix.id))
            assertTrue(ledger.checks.isEmpty())

            val placed = base.first()
            val untouched = fold(base + LedgerOp.Dismiss(id(), Source.Player, placed.id))
            assertEquals(fold(base).entries, untouched.entries)
            assertEquals(fold(base).checks, untouched.checks)
        }

        @Test
        fun `a withdrawn retraction never happened, and the fact holds again as it was`() {
            val retract = LedgerOp.Retract(id(), Source.Player, fair.id)
            val withdrawn = fold(base + retract + LedgerOp.Withdraw(id(), Source.Player, retract.id))
            assertEquals(fold(base).entries, withdrawn.entries)
            assertEquals(fold(base).knowledgeOf(helga), withdrawn.knowledgeOf(helga))
            assertTrue(withdrawn.checks.isEmpty())
        }

        @Test
        fun `a withdrawn unperceive gives back what they knew`() {
            val forgot = LedgerOp.Unperceive(id(), Source.Player, PerceptionId("helga-lina"))
            assertFalse(fold(base + forgot).knows(helga, lina.id))
            val ledger = fold(base + forgot + LedgerOp.Withdraw(id(), Source.Player, forgot.id))
            assertTrue(ledger.knows(helga, lina.id))
        }

        @Test
        fun `only a correction can be withdrawn, so a withdrawal of anything else does nothing`() {
            val placed = base.first()
            val retract = LedgerOp.Retract(id(), Source.Player, fair.id)
            val withdrawal = LedgerOp.Withdraw(id(), Source.Player, retract.id)
            val ledger = fold(
                base + retract + withdrawal +
                    LedgerOp.Withdraw(id(), Source.Player, placed.id) +
                    LedgerOp.Withdraw(id(), Source.Player, withdrawal.id),
            )
            assertEquals(fold(base).entries, ledger.entries)
            assertEquals(fold(base).points, ledger.points)
        }

        @Test
        fun `a property cannot be amended onto a fact about nobody`() {
            val fix = LedgerOp.Amend(id(), Source.Player, fair.id, "Saturday", "Day")
            assertEquals(listOf<Check>(Check.Detached(fix)), fold(base + fix).checks)
        }
    }

    @Nested
    inner class Newcomers {
        private val lina = CharacterId("lina")

        private fun meet(beat: BeatId, name: String?, role: String? = null) =
            LedgerOp.Meet(id(), Source.Scraper(beat), beat, lina, name, role)

        @Test
        fun `someone met is met once, at the earliest beat that brings them in, in the order they came`() {
            val ferryman = LedgerOp.Meet(
                id(),
                Source.Scraper(sundayDawn),
                sundayDawn,
                CharacterId("f"),
                null,
                "ferryman",
            )
            val ledger = fold(base + meet(sundayAfternoon, "Lina") + ferryman + meet(sundayNoon, "Lina", "a niece"))

            assertEquals(listOf(CharacterId("f"), lina), ledger.newcomers.map { it.id })
            val met = ledger.newcomers.last()
            assertEquals(Triple("Lina", "a niece", 3), Triple(met.name, met.role, met.at.order))
        }

        @Test
        fun `someone met in a beat taken back was never met`() {
            assertEquals(emptyList(), fold(base + meet(BeatId("evening"), "Lina")).newcomers)
        }
    }
}
