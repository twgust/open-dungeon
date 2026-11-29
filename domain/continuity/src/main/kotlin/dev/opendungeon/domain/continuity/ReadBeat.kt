package dev.opendungeon.domain.continuity

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.TurnMode
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** Reads one beat a model wrote and says, as ledger ops, what it changed. */
public interface ReadBeat {
    /**
     * What [beat] of [story] changed, read against [ledger] as it stood before the beat: its scene, the facts it
     * made true and who learned what, all from the scraper of [beat]. Where the story leaves unclear whether
     * someone perceived something, their perception is [dev.opendungeon.domain.ledger.Certainty.Unsure], for the
     * player to check. [beat] must be one a model wrote.
     */
    public suspend operator fun invoke(
        story: Story,
        ledger: Ledger,
        beat: BeatId,
        model: DraftingModel,
    ): Outcome<List<LedgerOp>, DraftingError>

    public companion object {
        /**
         * A short mark of the words a read of [beat] covers: the beat, and the player's turn it answers. When
         * it changes, the beat needs reading again.
         */
        public fun digest(story: Story, beat: BeatId): String? {
            val index = story.beats.indexOfFirst { it.id == beat }.takeIf { it >= 0 } ?: return null
            val turn = story.beats.getOrNull(index - 1)?.takeIf { it.kind == Beat.Kind.Turn }
            // A turn meant as done marks nothing, so beats read before turns had modes keep their marks.
            val mode = turn?.mode?.takeIf { it != TurnMode.Do }?.let { "${it.name}\u0000" }.orEmpty()
            val words = mode + turn?.text.orEmpty() + "\u0000" + story.beats[index].text
            return "${words.length}:${Integer.toHexString(words.hashCode())}"
        }
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultReadBeat(private val generator: StructuredGenerator, private val ids: IdGenerator) : ReadBeat {

    override suspend fun invoke(
        story: Story,
        ledger: Ledger,
        beat: BeatId,
        model: DraftingModel,
    ): Outcome<List<LedgerOp>, DraftingError> {
        val frame = ReadingFrame(story, ledger, beat)
        val request = StructuredRequest(
            model = model.model,
            messages = ReadPrompt.messages(frame),
            serializer = BeatReading.serializer(),
            descriptions = BeatReading.DESCRIPTIONS,
            examples = listOf(BeatReading.EXAMPLE),
            // Reading is bookkeeping, not writing: the player's tuning for prose does not apply.
            sessionId = story.id.value,
        )
        return when (val answer = generator.generate(request)) {
            is Outcome.Failure -> Outcome.Failure(DraftingError.Generation(answer.error))
            is Outcome.Success -> {
                val digest = checkNotNull(ReadBeat.digest(story, beat)) { "$beat was checked by the frame" }
                Outcome.Success(ReadingOps(frame, ids, digest).of(answer.value))
            }
        }
    }
}
