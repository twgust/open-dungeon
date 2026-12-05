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
    fun `two people make three moves, one both speaking and acting, beside one outcome`() {
        for (seed in seeds) {
            val moves = DefaultPlanTurn(seeded(seed))(bothHere, BeatLead.People)
            assertEquals(4, moves.size, "seed $seed")
            assertEquals(1, moves.count { it.act == Act.Outcome }, "seed $seed")
            val cast = moves.filter { it.by is Actor.Person }
            assertEquals(cast.size, cast.map { it.by to it.act }.toSet().size, "seed $seed: a move twice")
            assertTrue(cast.any { it.act == Act.Do }, "seed $seed: nobody acts")
        }
    }

    @Test
    fun `one person both speaks and acts every turn, beside one outcome`() {
        val alone = ensembleStory().copy(unsent = Unsent(scene = setOf(skippa.id)))
        for (seed in seeds) {
            val moves = DefaultPlanTurn(seeded(seed))(alone, BeatLead.People)
            assertEquals(3, moves.size, "seed $seed")
            val acts = moves.filter { it.by is Actor.Person }.map { it.act }.toSet()
            assertEquals(setOf(Act.Say, Act.Do), acts, "seed $seed")
            assertEquals(1, moves.count { it.act == Act.Outcome }, "seed $seed")
        }
    }

    @Test
    fun `the player's attempt is resolved anywhere in the turn but behind an opening line`() {
        val story = ensembleStory(move(Actor.Player, Act.Do, "I open the box."))
            .copy(unsent = Unsent(scene = setOf(skippa.id, biscuit.id)))
        val turns = seeds.map { DefaultPlanTurn(seeded(it))(story, BeatLead.People) }
        turns.forEach { moves ->
            assertTrue(moves.first().act != Act.Say, "a line opens the turn: $moves")
            val at = moves.indexOfFirst { it.act == Act.Outcome }
            val rolls = moves[at].rolls
            assertEquals(Actor.Player, rolls.first().by)
            assertTrue(rolls.first().result != Roll.Result.Interruption)
            val tried = moves.take(at).filter { it.act == Act.Do }.map { it.by }
            assertEquals(listOf(Actor.Player) + tried, rolls.mapNotNull { it.by })
        }
        assertEquals(setOf(0, 1, 2, 3), turns.map { moves -> moves.indexOfFirst { it.act == Act.Outcome } }.toSet())
    }

    @Test
    fun `with nothing to resolve the turn ends on an outcome resolving the attempts made in it`() {
        seeds.map { DefaultPlanTurn(seeded(it))(bothHere, BeatLead.People) }.forEach { moves ->
            assertEquals(Act.Outcome, moves.last().act)
            val tried = moves.filter { it.act == Act.Do }.map { it.by }
            assertEquals(tried, moves.last().rolls.mapNotNull { it.by })
        }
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
        val results = seeds
            .flatMap { seed ->
                DefaultPlanTurn(seeded(seed))(story, BeatLead.People).single { it.act == Act.Outcome }.rolls
            }
            .map { it.result }.toSet()
        assertEquals(Roll.Result.entries.toSet(), results)
    }
}
