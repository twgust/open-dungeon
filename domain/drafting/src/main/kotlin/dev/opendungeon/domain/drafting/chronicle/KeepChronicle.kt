package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map

/**
 * Keeps a story's chronicle in step with its beats, in the background, while the story is open.
 *
 * Work the player never waits on: a beat is written without it, and the narrator reads whatever lines are kept by
 * then. Something that cannot be read now is left until the story changes, not asked about again and again.
 */
public interface KeepChronicle {
    /**
     * Follows the story [story] until cancelled; it never returns by itself. [working] hears `true` while there is
     * work it is getting on with, and `false` once there is none it can do.
     */
    public suspend operator fun invoke(story: StoryId, working: (Boolean) -> Unit = {})
}

/**
 * One step at a time, each written before the next is decided on the story as it then stands:
 *
 * 1. Passages that no longer tell the beats as they read are taken out: [Chronicle.outdated][dev.opendungeon.domain.story.Chronicle.outdated].
 * 2. Once the chronicle grows past [FoldRules.Keeping], its oldest lines fold: events into an arc, arcs into one.
 *    Folding comes before reading on, so a long stretch read anew never piles up lines unfolded.
 * 3. The oldest settled exchanges with beats no passage tells are read into a passage, after the lines before them,
 *    so each line follows on from the last. One exchange, the usual case in play, adds at most one line; a stretch
 *    of many, read anew or never read, is read in larger parts, each adding a few.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultKeepChronicle(
    private val stories: StoryRepository,
    private val models: ResolveSummaryModel,
    private val chronicler: Chronicler,
    private val ids: IdGenerator,
) : KeepChronicle {

    override suspend fun invoke(story: StoryId, working: (Boolean) -> Unit) {
        // What failed, by what it was asked of, so it is asked again only once the beats change.
        val failed = HashSet<String>()
        var beats: List<Beat>? = null
        val stored = stories.observe(story)
            .filterNotNull()
            .distinctUntilChanged { old, new -> old.beats == new.beats && old.chronicle == new.chronicle }
        stored.combine(models(story).map { it?.model }.distinctUntilChanged()) { now, model -> now to model }
            .conflate()
            .collect { (now, model) ->
                if (now.beats != beats) {
                    failed.clear()
                    beats = now.beats
                }
                // A step that failed wrote nothing, so no change comes to wake the next: it is taken on this story.
                var step = step(now, model, failed, working)
                while (step == Step.Failed) step = step(now, model, failed, working)
                if (step == Step.Idle) working(false)
            }
    }

    /** What a step came to. */
    private enum class Step {
        /** Something was written, or found changed: the story as it now stands comes next. */
        Wrote,

        /** Asked and failed, now remembered: the next step on the same story asks something else. */
        Failed,

        /** Nothing left to do on this story. */
        Idle,
    }

    private suspend fun step(
        story: Story,
        model: AiModel?,
        failed: MutableSet<String>,
        working: (Boolean) -> Unit,
    ): Step {
        val outdated = story.chronicle.outdated(story.beats)
        if (outdated.isNotEmpty()) {
            working(true)
            val removed = stories.editChronicle(story.id, remove = outdated.map(Passage::id), expected = outdated)
            // Storage that fails here fails again on the same story: it waits for the next change.
            return if (removed is Outcome.Success) Step.Wrote else Step.Idle
        }
        if (model == null) return Step.Idle
        val current = story.chronicle.current(story.beats)
        val fold = Folds.next(current, FoldRules.Keeping)?.takeUnless { Folds.keyOf(story, it) in failed }
        if (fold != null) {
            working(true)
            return when (Folds.fold(story, fold, model, stories, chronicler, ids)) {
                is Outcome.Success -> Step.Wrote
                is Outcome.Failure -> Step.Failed.also { failed += Folds.keyOf(story, fold) }
            }
        }
        val part = unread(story.beats, current)?.takeUnless { Passage.fingerprintOf(it.beats) in failed }
            ?: return Step.Idle
        working(true)
        return read(story, current, part, model, failed)
    }

    /** Settled exchanges, in a row, with beats no passage tells. */
    private class Part(val exchanges: Int, val beats: List<Beat>)

    /**
     * The oldest settled exchanges, in a row, that no passage tells: as many as fit in one read, and only the first
     * of them in part told; `null` when every one is told.
     */
    private fun unread(beats: List<Beat>, current: List<Passage>): Part? {
        val told = current.flatMapTo(HashSet(), Passage::beats)
        val whole = Exchanges.settled(beats)
        val untold = whole.map { exchange -> exchange.filterNot { it.id in told } }
        val first = untold.indexOfFirst { it.isNotEmpty() }.takeIf { it >= 0 } ?: return null
        val taken = mutableListOf(untold[first])
        var length = untold[first].sumOf { it.text.length }
        for (index in first + 1 until untold.size) {
            val next = untold[index]
            val nextLength = next.sumOf { it.text.length }
            val fits = taken.size < PART_EXCHANGES && length + nextLength <= PART_LENGTH
            if (!fits || next.size != whole[index].size) break
            taken += next
            length += nextLength
        }
        return Part(taken.size, taken.flatten())
    }

    private suspend fun read(
        story: Story,
        current: List<Passage>,
        part: Part,
        model: AiModel,
        failed: MutableSet<String>,
    ): Step {
        val fingerprint = Passage.fingerprintOf(part.beats)
        val at = story.beats.indexOf(part.beats.first())
        val before = story.beats.take(at).mapTo(HashSet(), Beat::id)
        val earlier = current.filter { it.beats.first() in before }.flatMap(Passage::lines)
            .takeLast(Folds.EARLIER_LINES)
        val most = linesFor(part.exchanges)
        val read = chronicler.read(story.id, story.setup, earlier, part.beats, most, model)
        val written = (read as? Outcome.Success)?.let {
            val passage = Passage(PassageId(ids.next()), it.value, part.beats.map(Beat::id), fingerprint)
            stories.editChronicle(story.id, put = listOf(passage))
        }
        return if (written is Outcome.Success) {
            Step.Wrote
        } else {
            failed += fingerprint
            Step.Failed
        }
    }

    internal companion object {
        /** The most exchanges read at once. */
        const val PART_EXCHANGES: Int = 12

        /** About how much text, in characters, is read at once: some two and a half thousand tokens. */
        const val PART_LENGTH: Int = 10_000

        /** The most lines one read adds, however long its part. */
        const val MOST_LINES: Int = 4

        /** How many exchanges a part holds for each line it may add. */
        const val EXCHANGES_A_LINE: Int = 3

        /** The most lines a part of [exchanges] exchanges adds: one for up to three, one more for every three after. */
        fun linesFor(exchanges: Int): Int =
            ((exchanges + EXCHANGES_A_LINE - 1) / EXCHANGES_A_LINE).coerceIn(1, MOST_LINES)
    }
}
