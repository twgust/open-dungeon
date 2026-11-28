package dev.opendungeon.tools.continuity.scenario

import dev.opendungeon.tools.continuity.DARK
import dev.opendungeon.tools.continuity.KAEL
import dev.opendungeon.tools.continuity.KEY_WITH_MARA
import dev.opendungeon.tools.continuity.KEY_WITH_YOU
import dev.opendungeon.tools.continuity.MARA
import dev.opendungeon.tools.continuity.POISON
import dev.opendungeon.tools.continuity.linden
import dev.opendungeon.tools.continuity.saltmere
import dev.opendungeon.tools.continuity.tinyScenario
import kotlinx.serialization.SerializationException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScenarioTest {

    @Test
    fun `the bundled scenario is sound`() {
        val scenario = saltmere()

        assertEquals(emptyList(), ScenarioCheck.problems(scenario))
        assertEquals(29, scenario.turns.size)
    }

    @Test
    fun `the thoughts-and-time scenario is sound`() {
        assertEquals(emptyList(), ScenarioCheck.problems(linden()))
    }

    @Test
    fun `the bundled scenario probes every failure the harness measures`() {
        val probes = saltmere().probes

        assertTrue(probes.any { it.ask is Ask.Question && it.expect.isNotEmpty() }, "narrator recall")
        assertTrue(probes.any { it.ask is Ask.Action && it.guard.isNotEmpty() }, "continuity")
        assertTrue(probes.any { it.ask is Ask.Voice && it.forbid.isNotEmpty() }, "leaks")
        assertTrue(probes.any { it.ask is Ask.Voice && it.expect.isNotEmpty() }, "character recall")
    }

    @Test
    fun `a scenario survives a round trip through JSON`() {
        val scenario = tinyScenario()

        assertEquals(scenario, ScenarioCodec.decode(ScenarioCodec.encode(scenario)))
    }

    @Test
    fun `a misspelt key fails instead of dropping data`() {
        val text = ScenarioCodec.encode(tinyScenario()).replace("\"perceivedBy\"", "\"perceivedby\"")

        assertThrows<SerializationException> { ScenarioCodec.decode(text) }
    }

    @Test
    fun `a passage without perceivers is perceived by everyone present`() {
        val turn = tinyScenario().turns[1]

        assertEquals(setOf(KAEL, MARA), turn.narration[0].perceivers(turn.present))
        assertEquals(emptySet(), turn.narration[1].perceivers(turn.present))
        assertTrue(turn.perceivedBy(KAEL))
        assertFalse(tinyScenario().turns[2].perceivedBy(KAEL))
    }

    @Test
    fun `the timeline measures distance and knows what still holds`() {
        val scenario = tinyScenario()
        val timeline = Timeline(scenario)
        val probe = scenario.probes.single { it.id == ProbeId("who-key") }

        assertEquals(2, timeline.distance(checkNotNull(scenario.fact(POISON)), probe))
        assertFalse(timeline.isSuperseded(checkNotNull(scenario.fact(KEY_WITH_YOU)), TurnId("t2")))
        assertTrue(timeline.isSuperseded(checkNotNull(scenario.fact(KEY_WITH_YOU)), TurnId("t3")))
        assertEquals(
            listOf(KEY_WITH_MARA),
            timeline.currentFacts(TurnId("t3")).map {
                it.id
            }.filter { it.value.startsWith("key") },
        )
    }

    @Test
    fun `broken ids are reported`() {
        val scenario = tinyScenario().let { it.copy(turns = it.turns + it.turns.last()) }

        assertEquals(listOf("Turn id 't3' is used more than once"), ScenarioCheck.problems(scenario))
    }

    @Test
    fun `a perceiver who is not present is reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(
                turns = s.turns.mapIndexed { i, t ->
                    if (i ==
                        2
                    ) {
                        t.copy(narration = listOf(Passage("x", setOf(KAEL))))
                    } else {
                        t
                    }
                },
            )
        }

        assertEquals(
            listOf("A passage of turn 't2' is perceived by 'kael', who is not present"),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `a probe that relies on a fact too early or after it was replaced is reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(
                probes = listOf(
                    Probe(ProbeId("early"), TurnId("t0"), Ask.Question("q"), expect = setOf(POISON)),
                    Probe(ProbeId("stale"), TurnId("t3"), Ask.Question("q"), expect = setOf(KEY_WITH_YOU)),
                ),
            )
        }

        assertEquals(
            listOf(
                "Probe 'early' relies on 'poison' before it is established",
                "Probe 'stale' expects 'key-with-you', which is superseded by then",
            ),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `a fact superseded by one that came first is reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(facts = s.facts.map { if (it.id == POISON) it.copy(supersededBy = FactId("dark")) else it })
        }

        assertEquals(
            listOf("Fact 'poison' is superseded by 'dark', which is not established after it"),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `a voice for someone outside the cast and a probe with no facts are reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(probes = listOf(Probe(ProbeId("ghost"), TurnId("t1"), Ask.Voice(CastId("fenn"), "Hello?"))))
        }

        assertEquals(
            listOf("Probe 'ghost' checks no fact", "Probe 'ghost' speaks to 'fenn', who is not in the cast"),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `only the opening may lack a player line`() {
        val scenario = tinyScenario().let { s ->
            s.copy(
                turns = s.turns.mapIndexed { i, t ->
                    if (i ==
                        2
                    ) {
                        t.copy(player = null)
                    } else {
                        t
                    }
                },
            )
        }

        assertEquals(
            listOf("Turn 't2' has no player line; only the opening may lack one"),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `what was said aloud is the player's line without its thoughts`() {
        val turn = ScriptedTurn(
            TurnId("t1"),
            player = "*I could run for it.* 'Lovely weather,' I say.",
            thoughts = listOf("*I could run for it.*"),
            narration = listOf(Passage("She nods.")),
            present = setOf(MARA),
        )

        assertEquals("'Lovely weather,' I say.", turn.spoken)
        assertFalse(turn.wholeToEveryonePresent)
        assertEquals(null, turn.copy(player = "*I could run for it.*").spoken)
    }

    @Test
    fun `a thought that is not in the player's line is reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(turns = s.turns.map { if (it.id == TurnId("t3")) it.copy(thoughts = listOf("I keep it.")) else it })
        }

        assertEquals(
            listOf("A thought of turn 't3' is not copied exactly from its player line"),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `a fact from a turn not everyone perceived whole must say who knows it`() {
        val scenario = tinyScenario().let { s ->
            s.copy(facts = s.facts.map { if (it.id == POISON) it.copy(knownBy = null) else it })
        }

        assertEquals(
            listOf(
                "Fact 'poison' is established in 't1', which not everyone present perceived whole; " +
                    "say who knows it with knownBy",
            ),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `impossible knowers are reported`() {
        val scenario = tinyScenario().let { s ->
            s.copy(
                facts = s.facts.map {
                    when (it.id) {
                        DARK -> it.copy(public = true, knownBy = setOf(KAEL))
                        POISON -> it.copy(knownBy = setOf(CastId("you")), toldTo = listOf(Telling(KAEL, TurnId("t0"))))
                        else -> it
                    }
                },
            )
        }

        assertEquals(
            listOf(
                "Fact 'dark' is public, so it cannot also name who knows it",
                "Fact 'poison' is known by 'you', who is not present when it is established",
                "Fact 'poison' is told to 'kael' before it is established",
            ),
            ScenarioCheck.problems(scenario),
        )
    }

    @Test
    fun `a character knows a fact they perceived, were told, or that everyone knows`() {
        val scenario = tinyScenario().let { s ->
            s.copy(
                facts = s.facts.map {
                    when (it.id) {
                        POISON -> it.copy(toldTo = listOf(Telling(KAEL, TurnId("t3"))))
                        KEY_WITH_YOU -> it.copy(public = true)
                        else -> it
                    }
                },
            )
        }
        val knowledge = Knowledge(scenario)
        val fact = { id: FactId -> requireNotNull(scenario.fact(id)) }

        assertTrue(knowledge.knows(KAEL, fact(DARK), TurnId("t0")), "perceived")
        assertFalse(knowledge.knows(KAEL, fact(POISON), TurnId("t2")), "not yet told")
        assertTrue(knowledge.knows(KAEL, fact(POISON), TurnId("t3")), "told")
        assertTrue(knowledge.knows(KAEL, fact(KEY_WITH_YOU), TurnId("t2")), "public")
        assertFalse(knowledge.knowsSuperseded(KAEL, fact(KEY_WITH_YOU), TurnId("t3")), "missed the hand-over")
        assertTrue(knowledge.knowsSuperseded(MARA, fact(KEY_WITH_YOU), TurnId("t3")), "took the key")
    }
}
