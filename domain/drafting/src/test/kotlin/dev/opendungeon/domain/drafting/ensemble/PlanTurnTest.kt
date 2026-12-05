package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Unsent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanTurnTest {

    private val seeds = 0 until 400

    private val bothHere = ensembleStory().copy(unsent = Unsent(scene = setOf(skippa.id, biscuit.id)))

    @Test
    fun `every turn is three or four moves, each person moving at most once each way, and someone acts`() {
        for (seed in seeds) {
            val moves = DefaultPlanTurn(seeded(seed))(bothHere, BeatLead.People)
            assertTrue(moves.size in 3..4, "seed $seed: ${moves.size} moves")
            val cast = moves.filter { it.by is Actor.Person }
            assertEquals(cast.size, cast.map { it.by to it.act }.toSet().size, "seed $seed: a move twice")
            assertTrue(cast.any { it.act == Act.Do }, "seed $seed: nobody acts")
            assertTrue(moves.count { it.act == Act.Outcome } <= 1, "seed $seed: two outcomes")
        }
    }

    @Test
    fun `an attempt not yet resolved opens the turn with an outcome rolling for it`() {
        val story = ensembleStory(move(Actor.Player, Act.Do, "I open the box."))
        for (seed in seeds) {
            val first = DefaultPlanTurn(seeded(seed))(story, BeatLead.People).first()
            assertEquals(Act.Outcome, first.act, "seed $seed")
            assertEquals(Actor.Player, first.rolls.first().by)
            assertTrue(first.rolls.first().result != Roll.Result.Interruption)
        }
    }

    @Test
    fun `a closing outcome resolves the attempts made before it in the same turn`() {
        val closing = seeds.map { DefaultPlanTurn(seeded(it))(bothHere, BeatLead.People) }
            .filter { it.last().act == Act.Outcome }
        assertTrue(closing.isNotEmpty(), "Some turns end on an outcome")
        closing.forEach { moves ->
            val tried = moves.filter { it.act == Act.Do }.map { it.by }
            assertEquals(tried, moves.last().rolls.mapNotNull { it.by })
        }
    }

    @Test
    fun `nothing resolved and nothing to resolve leaves some turns without an outcome, for the next to open on`() {
        val open = seeds.map { DefaultPlanTurn(seeded(it))(bothHere, BeatLead.People) }
        assertTrue(open.any { moves -> moves.none { it.act == Act.Outcome } })
        assertTrue(open.none { it.first().act == Act.Outcome })
    }

    @Test
    fun `everyone in the scene moves while there is room, and nobody else`() {
        for (seed in seeds) {
            val moves = DefaultPlanTurn(seeded(seed))(bothHere, BeatLead.People)
            val movers = moves.mapNotNull { (it.by as? Actor.Person)?.id }.toSet()
            assertEquals(setOf(skippa.id, biscuit.id), movers, "seed $seed")
            assertTrue(moves.all { it.scene == setOf(skippa.id, biscuit.id) })
        }
    }

    @Test
    fun `with nobody else there the narrator alone moves, and something breaks in`() {
        val alone = ensembleStory().copy(unsent = Unsent(scene = emptySet()))
        val moves = DefaultPlanTurn(seeded(1))(alone, BeatLead.People)
        assertEquals(1, moves.size)
        assertEquals(Roll.Result.Interruption, moves.single().rolls.single().result)
    }

    @Test
    fun `something happens opens on an interruption, then the cast reacts`() {
        val moves = DefaultPlanTurn(seeded(3))(bothHere, BeatLead.SomethingHappens)
        assertEquals(Act.Outcome, moves.first().act)
        assertTrue(moves.first().rolls.any { it.result == Roll.Result.Interruption })
        assertTrue(moves.drop(1).all { it.by is Actor.Person })
    }

    @Test
    fun `describing the scene is the narrator's alone, with nothing breaking in`() {
        val moves = DefaultPlanTurn(seeded(3))(bothHere, BeatLead.DescribeScene)
        assertEquals(1, moves.size)
        assertTrue(moves.single().rolls.none { it.result == Roll.Result.Interruption })
    }

    @Test
    fun `the dice land on every result over many rolls`() {
        val story = ensembleStory(move(Actor.Player, Act.Do, "I open the box."))
        val results = seeds.flatMap { seed -> DefaultPlanTurn(seeded(seed))(story, BeatLead.People).first().rolls }
            .map { it.result }.toSet()
        assertEquals(Roll.Result.entries.toSet(), results)
    }
}
