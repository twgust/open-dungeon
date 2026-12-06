package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.ResolveStoryModels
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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Keeps a story's chronicle in step with its beats, in the background, while the story is open.
 *
 * Work the player never waits on: a beat is written without it, and the narrator reads whatever lines are kept by
 * then. Something that cannot be read now is left until the story changes, not asked about again and again.
 */
public interface KeepChronicle {
    /** Follows the story [story] until cancelled; it never returns by itself. */
    public suspend operator fun invoke(story: StoryId)
}

/**
 * One step at a time, each written before the next is decided on the story as it then stands:
 *
 * 1. Passages that no longer tell the beats as they read are taken out: [Chronicle.outdated][dev.opendungeon.domain.story.Chronicle.outdated].
 * 2. The oldest settled exchange with beats no passage tells is read into a passage of its own, after the lines before
 *    it, so each line follows on from the last.
 * 3. Once the lines the model wrote grow past [FOLD_ABOVE], the oldest [FOLD_LINES] or so are folded into one arc.
 *    Lines the player wrote are never folded, and fold only with those around them they never break.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultKeepChronicle(
    private val stories: StoryRepository,
    private val models: ResolveStoryModels,
    private val chronicler: Chronicler,
    private val ids: IdGenerator,
) : KeepChronicle {

    override suspend fun invoke(story: StoryId) {
        // What failed, by what it was asked of, so it is asked again only once the beats change.
        val failed = HashSet<String>()
        var beats: List<Beat>? = null
        stories.observe(story)
            .filterNotNull()
            .distinctUntilChanged { old, new -> old.beats == new.beats && old.chronicle == new.chronicle }
            .conflate()
            .collect { now ->
                if (now.beats != beats) {
                    failed.clear()
                    beats = now.beats
                }
                step(now, failed)
            }
    }

    private suspend fun step(story: Story, failed: MutableSet<String>) {
        val outdated = story.chronicle.outdated(story.beats)
        if (outdated.isNotEmpty()) {
            stories.editChronicle(story.id, remove = outdated.map(Passage::id), expected = outdated)
            return
        }
        val current = story.chronicle.current(story.beats)
        val unread = unread(story.beats, current)
        if (unread != null) {
            read(story, current, unread, failed)
        } else {
            foldable(current)?.let { fold(story, it, failed) }
        }
    }

    /** The beats of the oldest settled exchange that no passage tells; `null` when every one is told. */
    private fun unread(beats: List<Beat>, current: List<Passage>): List<Beat>? {
        val told = current.flatMapTo(HashSet(), Passage::beats)
        return Exchanges.settled(beats).firstNotNullOfOrNull { exchange ->
            exchange.filterNot { it.id in told }.takeIf { it.isNotEmpty() }
        }
    }

    private suspend fun read(story: Story, current: List<Passage>, unread: List<Beat>, failed: MutableSet<String>) {
        val fingerprint = Passage.fingerprintOf(unread)
        if (fingerprint in failed) return
        val model = models.writer(story.id).first()?.drafting?.model ?: return
        val at = story.beats.indexOf(unread.first())
        val before = story.beats.take(at).mapTo(HashSet(), Beat::id)
        val earlier = current.filter { it.beats.first() in before }.flatMap(Passage::lines).takeLast(EARLIER_LINES)
        when (val read = chronicler.read(story.id, story.setup, earlier, unread, model)) {
            is Outcome.Failure -> failed += fingerprint
            is Outcome.Success -> {
                val passage = Passage(PassageId(ids.next()), read.value, unread.map(Beat::id), fingerprint)
                stories.editChronicle(story.id, put = listOf(passage))
            }
        }
    }

    /** The oldest run of passages the model wrote that is long enough to fold, once there are enough to; else `null`. */
    private fun foldable(current: List<Passage>): List<Passage>? {
        if (current.filter(::mayFold).sumOf { it.lines.size } <= FOLD_ABOVE) return null
        // Runs of the model's passages, broken wherever an arc or the player's own passage stands.
        val runs = current.fold(listOf(emptyList<Passage>())) { runs, passage ->
            if (mayFold(passage)) runs.dropLast(1) + listOf(runs.last() + passage) else runs + listOf(emptyList())
        }
        return runs.firstNotNullOfOrNull(::oldestFold)
    }

    /** The oldest passages of [run] that hold [FOLD_LINES] lines between them; `null` when it holds too few. */
    private fun oldestFold(run: List<Passage>): List<Passage>? {
        val taken = mutableListOf<Passage>()
        var lines = 0
        for (passage in run) {
            if (lines >= FOLD_LINES) break
            taken += passage
            lines += passage.lines.size
        }
        return taken.takeIf { it.size > 1 && lines >= FOLD_LINES }
    }

    private fun mayFold(passage: Passage): Boolean = !passage.arc && !passage.kept

    private suspend fun fold(story: Story, run: List<Passage>, failed: MutableSet<String>) {
        val beats = run.flatMap(Passage::beats)
        val byId = story.beats.associateBy(Beat::id)
        val fingerprint = Passage.fingerprintOf(beats.map(byId::getValue))
        val asked = "fold:$fingerprint"
        if (asked in failed) return
        val model = models.writer(story.id).first()?.drafting?.model ?: return
        when (val folded = chronicler.fold(story.id, story.setup, run.flatMap(Passage::lines), model)) {
            is Outcome.Failure -> failed += asked
            is Outcome.Success -> {
                val arc = Passage(PassageId(ids.next()), listOf(folded.value), beats, fingerprint, arc = true)
                stories.editChronicle(story.id, put = listOf(arc), remove = run.map(Passage::id), expected = run)
            }
        }
    }

    internal companion object {
        /** The latest lines a read is given, so it carries on from them and never says again what they say. */
        const val EARLIER_LINES: Int = 24

        /** Past this many lines the model wrote, the oldest are folded. */
        const val FOLD_ABOVE: Int = 40

        /** About how many lines fold into one arc. */
        const val FOLD_LINES: Int = 12
    }
}
