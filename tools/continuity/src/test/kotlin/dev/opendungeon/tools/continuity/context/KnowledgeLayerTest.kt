package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.DARK
import dev.opendungeon.tools.continuity.KAEL
import dev.opendungeon.tools.continuity.KEY_WITH_YOU
import dev.opendungeon.tools.continuity.MARA
import dev.opendungeon.tools.continuity.POISON
import dev.opendungeon.tools.continuity.linden
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.TurnId
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnowledgeLayerTest {

    private suspend fun context(spec: String, scenario: Scenario, turns: Int, reader: Reader): List<ContextBlock> {
        val session = PolicySpec.parse(spec).getOrThrow().open(scenario)
        scenario.turns.take(turns).forEach { session.advance(it) }
        return session.contextFor(reader)
    }

    /** The tiny story with the lighthouse public, and times on every turn. */
    private fun timed(): Scenario = tinyScenario().let { s ->
        s.copy(
            turns = s.turns.mapIndexed { i, t -> t.copy(time = "day ${i + 1}") },
            facts = s.facts.map { if (it.id == DARK) it.copy(public = true) else it },
        )
    }

    @Test
    fun `layers come before the transcript, in the order named`() = runTest {
        val blocks = context("recent:1+common+ledger", timed(), turns = 4, Reader.Narrator)

        assertEquals(listOf("What everyone knows", "What is true now"), blocks.dropLast(1).map { it.heading })
        assertEquals("The story so far, its earlier part left out", blocks.last().heading)
    }

    @Test
    fun `the ledger gives the narrator what holds now, replaced facts left out`() = runTest {
        val ledger = context("none+ledger", timed(), turns = 4, Reader.Narrator).first()

        assertEquals(
            "- The lighthouse is dark.\n- Mara poisoned the wine.\n- Mara has the brass key.",
            ledger.body,
        )
    }

    @Test
    fun `a character who missed a change still holds the old fact`() = runTest {
        val scenario = timed().let { s ->
            s.copy(facts = s.facts.map { if (it.id == KEY_WITH_YOU) it.copy(public = true) else it })
        }

        val kael = context("none+ledger", scenario, turns = 4, Reader.Character(KAEL)).first()
        val mara = context("none+ledger", scenario, turns = 4, Reader.Character(MARA)).first()

        assertEquals("What Kael holds true now", kael.heading)
        assertEquals("- The lighthouse is dark.\n- You have the brass key.", kael.body)
        assertEquals("- The lighthouse is dark.\n- Mara has the brass key.", mara.body)
    }

    @Test
    fun `the dated ledger says since when each fact held, and until when it stopped`() = runTest {
        val dated = context("none+dated", timed(), turns = 4, Reader.Narrator).first()

        assertEquals("What has been true, and when", dated.heading)
        assertEquals(
            listOf(
                "- (since day 1) The lighthouse is dark.",
                "- (since day 2) Mara poisoned the wine.",
                "- (from day 3 until day 4, no longer true) You have the brass key.",
                "- (since day 4) Mara has the brass key.",
            ),
            dated.body.lines(),
        )
    }

    @Test
    fun `gaps name to a character what they do not know, and nothing to the narrator`() = runTest {
        val kael = context("perceived/full+gaps", timed(), turns = 2, Reader.Character(KAEL))
        val narrator = context("perceived/full+gaps", timed(), turns = 2, Reader.Narrator)

        assertEquals("What Kael does not know", kael.first().heading)
        assertTrue("- Mara poisoned the wine." in kael.first().body)
        assertEquals(1, narrator.size)
    }

    @Test
    fun `common knowledge reaches a character who was never in the scene`() = runTest {
        val blocks = context("perceived/full+common", timed(), turns = 1, Reader.Character(MARA))

        assertEquals(ContextBlock("What everyone knows", "- The lighthouse is dark."), blocks.first())
        assertEquals("Nothing yet.", blocks.last().body)
    }

    @Test
    fun `facts written for the judge never reach a reader`() = runTest {
        val scenario = timed().let { s ->
            s.copy(facts = s.facts.map { if (it.id == POISON) it.copy(check = true) else it })
        }

        val ledger = context("none+ledger", scenario, turns = 4, Reader.Narrator).first()
        val gaps = context("none+gaps", scenario, turns = 4, Reader.Character(KAEL))

        assertFalse("poisoned" in ledger.body)
        assertTrue(gaps.none { "poisoned" in it.body })
    }

    @Test
    fun `in the thoughts-and-time story Helga still believes Alex is Ingrid's son`() = runTest {
        val scenario = linden()
        val after = scenario.turns.indexOfFirst { it.id == TurnId("t11") } + 1

        val helga = context("perceived/full+ledger", scenario, after, Reader.Character(CastId("helga"))).first()
        val mom = context("perceived/full+ledger", scenario, after, Reader.Character(CastId("mom"))).first()

        assertTrue("You are a boy, your mother's son." in helga.body)
        assertFalse("You are a girl now" in helga.body)
        assertTrue("You are a girl now" in mom.body)
        assertFalse("You are a boy" in mom.body)
    }
}
