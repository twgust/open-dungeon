package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Story
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Decides the moves of a story's next turn told by its cast: who moves, how, in what order, and how attempts go. */
public interface PlanTurn {
    /**
     * The moves after [story]'s last beat, in order, each to be written as its own beat; the player's own moves of
     * this turn are already among the beats. Opened as [lead] asks. Never empty.
     */
    public operator fun invoke(story: Story, lead: BeatLead): List<Cue>
}

/**
 * Plans a turn by the rules in [EnsembleRules], with [chance] deciding everything left open:
 *
 * - A turn holds one outcome and up to three moves by the cast: a line and an action for each in the scene while
 *   there is room. One person there both speaks and acts; with two, one does both and the other one of them; with
 *   more, three of them move. At least one move is an action.
 * - The order is shuffled, and drawn again once when it would repeat the last turn's.
 * - Attempts not yet resolved, the player's or the cast's, are resolved by the outcome wherever it falls in the turn,
 *   with the cast's attempts made before it; only a line never comes first while the player's attempt hangs.
 *   With nothing to resolve, the turn ends on the outcome, resolving the attempts made in it.
 * - The dice for every attempt an outcome resolves are rolled here, so the narrator only tells them.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultPlanTurn(private val chance: Chance) : PlanTurn {

    override fun invoke(story: Story, lead: BeatLead): List<Cue> {
        val scene = Scene.next(story)
        val attempts = unresolved(story.beats)
        return when (lead) {
            BeatLead.DescribeScene, BeatLead.TimePasses -> listOf(outcome(scene, attempts, interruption = false))
            BeatLead.SomethingHappens -> listOf(outcome(scene, attempts, interruption = true)) + moves(scene, story)
            BeatLead.People -> turn(story, scene, attempts)
        }
    }

    private fun turn(story: Story, scene: Set<CharacterId>, attempts: List<Actor>): List<Cue> {
        // With nobody else there, the narrator alone moves the story, and something breaks in when nothing was tried.
        if (scene.isEmpty()) {
            return listOf(
                outcome(scene, attempts, interruption = if (attempts.isEmpty()) true else null),
            )
        }
        val moves = moves(scene, story)
        val at = if (attempts.isEmpty()) moves.size else outcomeAt(moves, playerTried = Actor.Player in attempts)
        val before = moves.take(at)
        val resolved = attempts + before.filter { it.act == Act.Do }.map { it.by }
        return before + outcome(scene, resolved, interruption = null) + moves.drop(at)
    }

    /** Where the outcome falls among [moves]: anywhere, but never behind a line opening the turn the player acted in. */
    private fun outcomeAt(moves: List<Cue>, playerTried: Boolean): Int {
        val lineFirst = playerTried && moves.firstOrNull()?.act == Act.Say
        return if (lineFirst) 0 else chance.below(moves.size + 1)
    }

    /** The cast's moves in [scene], beside the turn's outcome, at least one an attempt, drawn again once if they repeat. */
    private fun moves(scene: Set<CharacterId>, story: Story): List<Cue> {
        if (scene.isEmpty()) return emptyList()
        val last = lastTurn(story.beats)
        val first = draw(scene)
        val moves = if (first.pattern() == last) draw(scene) else first
        return moves.map { (person, act) -> Cue(Actor.Person(person), act, scene) }
    }

    private fun draw(scene: Set<CharacterId>): List<Pair<CharacterId, Act>> {
        val people = scene.toList()
        val pool = people.flatMap { listOf(it to Act.Say, it to Act.Do) }
        val size = minOf(EnsembleRules.MAX_MOVES - 1, pool.size)
        val drawn = mutableListOf(chance.pick(people) to Act.Do)
        for (person in chance.shuffled(people)) {
            if (drawn.size >= size) break
            if (drawn.none { it.first == person }) drawn += person to chance.pick(listOf(Act.Say, Act.Do))
        }
        val rest = chance.shuffled(pool.filterNot { it in drawn })
        drawn += rest.take(size - drawn.size)
        return chance.shuffled(drawn)
    }

    /**
     * The narrator's outcome, resolving [attempts]: a roll for each, and one for something breaking in from outside,
     * when [interruption] says so or, left `null`, when chance does.
     */
    private fun outcome(scene: Set<CharacterId>, attempts: List<Actor>, interruption: Boolean?): Cue {
        val rolls = attempts.map { Roll(it, roll()) }
        val breaksIn = interruption ?: chance.percent(EnsembleRules.INTERRUPTION_PERCENT)
        val all = if (breaksIn) rolls + Roll(null, Roll.Result.Interruption) else rolls
        return Cue(Actor.Narrator, Act.Outcome, scene, all)
    }

    private fun roll(): Roll.Result {
        val roll = chance.below(EnsembleRules.PERCENT)
        return when {
            roll < EnsembleRules.SUCCESS_BELOW -> Roll.Result.Success
            roll < EnsembleRules.PARTIAL_BELOW -> Roll.Result.Partial
            else -> Roll.Result.Failure
        }
    }

    private companion object {
        fun unresolved(beats: List<Beat>): List<Actor> = Attempts.since(beats).mapNotNull { with(Attempts) { it.by() } }

        /** Who moved how in the last turn the cast told, in order; empty when there was none. */
        fun lastTurn(beats: List<Beat>): List<Pair<Actor, Act>> = beats
            .dropLastWhile { it.kind == Beat.Kind.Turn }
            .takeLastWhile { it.kind == Beat.Kind.Narration && it.cue != null }
            .mapNotNull { beat -> beat.cue?.takeIf { it.by is Actor.Person }?.let { it.by to it.act } }

        fun List<Pair<CharacterId, Act>>.pattern(): List<Pair<Actor, Act>> = map { Actor.Person(it.first) to it.second }
    }
}
