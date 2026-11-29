package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode

/**
 * Who perceived what of a story's beats, worked out in code: who was in each scene, from the ledger, and who could
 * perceive each part of a beat, from how it was told. No model decides it.
 *
 * A beat whose telling was recorded is perceived part by part. One without is perceived whole by everyone in its
 * scene, except a thought, which is the player's character's alone.
 *
 * @param beats the story's beats, oldest first, the ones [ledger] was folded from.
 */
public class Witness(private val ledger: Ledger, private val beats: List<Beat>) {

    init {
        require(ledger.points.size == beats.size + 1) { "The ledger was folded from these beats" }
    }

    /**
     * Who besides the player's character was in the scene of beat [index]: the people the ledger says, once it has
     * read the beat; before that, those of the last scene it read, since people stay until a scene says they left.
     * Whoever speaks in a beat was there either way. A turn is in the scene of the beat that answers it, once
     * that beat is read.
     */
    public fun presentAt(index: Int): Set<CharacterId> {
        // A turn is not read on its own: it plays out in the scene of the beat that answers it.
        val answer = index + 1
        if (beats[index].kind == Beat.Kind.Turn && answer < beats.size && ledger.wasRead(ledger.points[answer + 1])) {
            return presentAt(answer)
        }
        val point = ledger.points[index + 1]
        val scene = if (ledger.wasRead(point)) {
            ledger.present(point)
        } else {
            ledger.points.subList(0, index + 1).lastOrNull(ledger::wasRead)?.let(ledger::present).orEmpty()
        }
        return scene + speakersIn(beats[index]) - ledger.you
    }

    /**
     * The parts of beat [index] that [who] perceived, in order; none when they were not there.
     *
     * What the player wrote they do is what they meant, not what others saw: once a beat told part by part answers
     * it, or while one is being written, others perceive it only as that beat tells it. A line said aloud is heard as
     * written, and a turn answered by a beat told whole is perceived whole, as before beats were told by parts.
     */
    public fun perceived(who: CharacterId, index: Int): List<Told> {
        if (who == ledger.you) return parts(beats[index])
        if (isToldByItsAnswer(index)) return emptyList()
        val present = presentAt(index)
        return parts(beats[index]).filter { it.perceivedBy(who, present) }
    }

    private fun isToldByItsAnswer(index: Int): Boolean {
        val beat = beats[index]
        if (beat.kind != Beat.Kind.Turn || beat.mode != TurnMode.Do) return false
        val answer = beats.getOrNull(index + 1) ?: return true
        return answer.kind != Beat.Kind.Turn && answer.telling != null
    }

    public companion object {
        /** [beat] as its parts: as it was told, or whole when that was not recorded. */
        public fun parts(beat: Beat): List<Told> {
            beat.telling?.let { return it.parts }
            val heardBy = if (beat.kind == Beat.Kind.Turn &&
                beat.mode == TurnMode.Think
            ) {
                Hearers.You
            } else {
                Hearers.Present
            }
            return listOf(Told(beat.text.trim(), heardBy))
        }

        /** Whether [who], one of the people in a scene with [present] people, perceived this part. */
        public fun Told.perceivedBy(who: CharacterId, present: Set<CharacterId>): Boolean = when {
            speaker == Speaker.Person(who) -> true
            else -> when (val hearers = heardBy) {
                Hearers.Present -> who in present
                is Hearers.Only -> who in hearers.people
            }
        }

        private fun speakersIn(beat: Beat): Set<CharacterId> =
            beat.telling?.speakers.orEmpty().filterIsInstance<Speaker.Person>().mapTo(HashSet()) { it.id }
    }
}
