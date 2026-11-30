package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.CharacterId
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Tom shares a dormitory with Ellis, who wrongly believes Tom was expelled, and keeps one thing always in mind. */
class BeliefsAndPinsTest {

    private val you = CharacterId("tom")
    private val ellis = CharacterId("ellis")
    private val mara = CharacterId("mara")
    private val arrival = BeatId("arrival")
    private val night = BeatId("night")
    private val beats = listOf(arrival, night)

    private var next = 0

    private fun id() = OpId("op${next++}")

    private fun perceive(fact: FactId, who: CharacterId, at: Moment = Moment.Start, how: How = How.FromTheStart) =
        LedgerOp.Perceive(id(), Source.Player, Perception(PerceptionId("p$next"), fact, who, at, how))

    private fun pin(fact: FactId, who: CharacterId, pinned: Boolean = true) =
        LedgerOp.Pin(id(), Source.Player, fact, who, pinned)

    private val expelled = Fact(FactId("expelled"), "Tom was expelled from his last school", setOf(you), untrue = true)
    private val dark = Fact(FactId("dark"), "Tom is afraid of the dark", setOf(you))

    private val base = listOf(
        LedgerOp.Scene(id(), Source.Scraper(arrival), arrival, null, setOf(ellis)),
        LedgerOp.Scene(id(), Source.Scraper(night), night, null, setOf(ellis, mara)),
        LedgerOp.Establish(id(), Source.Player, expelled),
        perceive(expelled.id, ellis),
        LedgerOp.Establish(id(), Source.Player, dark),
        perceive(dark.id, ellis, Moment.At(night), How.Told(you)),
        perceive(dark.id, you),
    )

    private fun fold(ops: List<LedgerOp>) = LedgerFold.fold(ops, beats, you)

    @Nested
    inner class Beliefs {
        @Test
        fun `a belief is held by those who perceive it, and by nobody else`() {
            val ledger = fold(base)
            assertTrue(ledger.knows(ellis, expelled.id))
            assertFalse(ledger.knows(you, expelled.id))
            assertFalse(ledger.knows(mara, expelled.id))
        }

        @Test
        fun `a belief is not something that happened which others have yet to learn`() {
            val ledger = fold(base)
            assertTrue(ledger.unknownTo(mara).none { it.id == expelled.id })
            assertTrue(ledger.unknownTo(mara).any { it.id == dark.id })
        }

        @Test
        fun `a belief is private, no property, and replaces nothing`() {
            assertThrows<IllegalArgumentException> { expelled.copy(audience = Audience.Visible) }
            assertThrows<IllegalArgumentException> { expelled.copy(property = "Record") }
            assertThrows<IllegalArgumentException> { expelled.copy(replaces = dark.id) }
        }
    }

    @Nested
    inner class Pins {
        @Test
        fun `a pin is per person and the latest one wins`() {
            val ledger = fold(base + pin(dark.id, ellis) + pin(expelled.id, ellis) + pin(expelled.id, ellis, false))
            assertEquals(setOf(dark.id), ledger.pinned(ellis))
            assertEquals(emptySet(), ledger.pinned(you))
        }

        @Test
        fun `a pin of a fact that is gone pins nothing and asks nothing`() {
            val ledger = fold(base + pin(dark.id, ellis) + LedgerOp.Retract(id(), Source.Player, dark.id))
            assertEquals(emptySet(), ledger.pinned(ellis))
            assertTrue(ledger.checks.isEmpty())
        }

        @Test
        fun `a pin taken back is as if never made`() {
            val pinning = pin(dark.id, ellis)
            val ledger = fold(base + pinning + LedgerOp.Withdraw(id(), Source.Player, pinning.id))
            assertEquals(emptySet(), ledger.pinned(ellis))
        }
    }
}
