package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode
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
 * - Attempts not yet resolved, the player's or the cast's, open the turn with an outcome that resolves them.
 * - Everyone in the scene gets at most one line and one action; at least one of them acts, everyone moves while there
 *   is room, and the rest is drawn. A turn holds three or four moves, its outcome included.
 * - The order is shuffled, and drawn again once when it would repeat the last turn's.
 * - A turn that did not open on an outcome ends on one half the time; otherwise its attempts open the next turn.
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
            BeatLead.SomethingHappens ->
                listOf(outcome(scene, attempts, interruption = true)) + moves(scene, total() - 1, story)
            BeatLead.People -> turn(story, scene, attempts)
        }
    }

    private fun total(): Int =
        EnsembleRules.MIN_MOVES + chance.below(EnsembleRules.MAX_MOVES - EnsembleRules.MIN_MOVES + 1)

    private fun turn(story: Story, scene: Set<CharacterId>, attempts: List<Actor>): List<Cue> {
        // With nobody else there, the narrator alone moves the story, and something breaks in when nothing was tried.
        if (scene.isEmpty()) {
            return listOf(
                outcome(scene, attempts, interruption = if (attempts.isEmpty()) true else null),
            )
        }
        val total = total()
        if (attempts.isNotEmpty()) {
            return listOf(outcome(scene, attempts, interruption = null)) + moves(scene, total - 1, story)
        }
        val closing = chance.percent(EnsembleRules.CLOSING_OUTCOME_PERCENT)
        val moves = moves(scene, if (closing) total - 1 else total, story)
        if (!closing) return moves
        val done = moves.filter { it.act == Act.Do }.map { it.by }
        return moves + outcome(scene, done, interruption = null)
    }

    /** At most [room] moves by the cast in [scene], at least one an attempt, drawn again once if they repeat. */
    private fun moves(scene: Set<CharacterId>, room: Int, story: Story): List<Cue> {
        if (scene.isEmpty()) return emptyList()
        val last = lastTurn(story.beats)
        val first = draw(scene, room)
        val moves = if (first.pattern() == last) draw(scene, room) else first
        return moves.map { (person, act) -> Cue(Actor.Person(person), act, scene) }
    }

    private fun draw(scene: Set<CharacterId>, room: Int): List<Pair<CharacterId, Act>> {
        val people = scene.toList()
        val pool = people.flatMap { listOf(it to Act.Say, it to Act.Do) }
        val size = room.coerceIn(1, pool.size)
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
        /**
         * Who made the attempts since the last beat that resolved any: an outcome, or a narrator's beat or the opening
         * from before moves were recorded, which told whatever came before it.
         */
        fun unresolved(beats: List<Beat>): List<Actor> = beats
            .takeLastWhile { !it.resolves() }
            .mapNotNull { it.attempt() }

        fun Beat.resolves(): Boolean = cue?.act == Act.Outcome || (cue == null && kind != Beat.Kind.Turn)

        fun Beat.attempt(): Actor? {
            val cue = cue
            return when {
                cue != null -> cue.by.takeIf { cue.act == Act.Do }
                kind == Beat.Kind.Turn && mode == TurnMode.Do -> Actor.Player
                else -> null
            }
        }

        /** Who moved how in the last turn the cast told, in order; empty when there was none. */
        fun lastTurn(beats: List<Beat>): List<Pair<Actor, Act>> = beats
            .dropLastWhile { it.kind == Beat.Kind.Turn }
            .takeLastWhile { it.kind == Beat.Kind.Narration && it.cue != null }
            .mapNotNull { beat -> beat.cue?.takeIf { it.by is Actor.Person }?.let { it.by to it.act } }

        fun List<Pair<CharacterId, Act>>.pattern(): List<Pair<Actor, Act>> = map { Actor.Person(it.first) to it.second }
    }
}
