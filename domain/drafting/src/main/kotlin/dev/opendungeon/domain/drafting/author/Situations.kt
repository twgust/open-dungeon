package dev.opendungeon.domain.drafting.author

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The situations read for each story, so a beat need not wait for its read.
 *
 * The situation is read from the story alone: what the player asks of a beat never changes it. So it can be read
 * while the player reads the last beat and types, and a beat written again reads nothing anew. A situation read before
 * the player's turn is used for the beat after that turn: the planners see the turn in the story itself, so only the
 * reader's line about the attempt is left out.
 *
 * One situation is kept per story, the latest; a story that changed since is read again.
 */
internal class Situations(
    private val read: suspend (Story, Int, DraftingModel) -> Outcome<SituationPayload, GenerationError>,
) {
    private val lock = Mutex()
    private val held = HashMap<StoryId, Held>()

    /** Reads [story] as it stands, for the beat after it, unless that read is held or under way. */
    suspend fun prepare(story: Story, model: DraftingModel) {
        val key = Key.of(story, story.beats.size, model)
        val pending = CompletableDeferred<Outcome<SituationPayload, GenerationError>?>()
        lock.withLock {
            if (held[story.id]?.key == key) return
            held[story.id] = Held(key, pending)
        }
        var situation: Outcome<SituationPayload, GenerationError>? = null
        try {
            situation = read(story, story.beats.size, model)
        } finally {
            // Failed, cancelled or thrown: whoever waits on it reads for themselves, and the next prepare reads again.
            val usable = situation.takeIf { it is Outcome.Success }
            pending.complete(usable)
            if (usable == null) lock.withLock { if (held[story.id]?.situation === pending) held.remove(story.id) }
        }
    }

    /**
     * The situation for the beat after [story]'s first [upTo] beats: the one held, or under way, for those beats or for
     * them without the player's latest turn; else read now, and held.
     */
    suspend fun of(story: Story, upTo: Int, model: DraftingModel): Outcome<SituationPayload, GenerationError> {
        val whole = Key.of(story, upTo, model)
        val settled = story.beats.subList(0, upTo).dropLastWhile { it.kind == Beat.Kind.Turn }.size
        val beforeTurn = Key.of(story, settled, model)
        val found = lock.withLock { held[story.id]?.takeIf { it.key == whole || it.key == beforeTurn } }
        val answer = found?.situation?.await()
        if (answer is Outcome.Success) {
            return if (found.key == whole) answer else Outcome.Success(answer.value.copy(attempt = ""))
        }
        val fresh = read(story, upTo, model)
        if (fresh is Outcome.Success) lock.withLock { held[story.id] = Held(whole, CompletableDeferred(fresh)) }
        return fresh
    }

    /** Which beats, worded how, a situation was read from, and by which model. */
    private data class Key(val model: ModelId, val beats: List<Pair<BeatId, String>>) {
        companion object {
            fun of(story: Story, upTo: Int, model: DraftingModel): Key =
                Key(model.model.id, story.beats.subList(0, upTo).map { it.id to it.text })
        }
    }

    /** A situation read or under way; `null` once it ended without one. */
    private class Held(val key: Key, val situation: CompletableDeferred<Outcome<SituationPayload, GenerationError>?>)
}
