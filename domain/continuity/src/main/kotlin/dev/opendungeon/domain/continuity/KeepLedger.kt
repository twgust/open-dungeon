package dev.opendungeon.domain.continuity

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** Keeps a story's ledger in step with its beats while it is played. */
public interface KeepLedger {
    /**
     * Follows [story] until cancelled. Each beat a model wrote is read once it is stored, oldest first; a beat
     * written again or edited, or the turn before it, is read again; what was read of a beat taken back is
     * dropped. Reading waits while no model can read; see [ResolveStoryModels.reader]. A read that fails leaves its beat and those after it
     * unread until the story's beats next change, so the ledger never skips a beat. Never throws a storage
     * or generation failure; a failure only leaves beats unread.
     */
    public suspend operator fun invoke(story: StoryId)
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultKeepLedger(
    private val stories: StoryRepository,
    private val ledgers: LedgerRepository,
    private val readBeat: ReadBeat,
    private val models: ResolveStoryModels,
) : KeepLedger {

    override suspend fun invoke(story: StoryId) {
        val beats = stories.observe(story).filterNotNull().distinctUntilChangedBy { it.beats }
        combine(beats, models.reader(story)) { read, model -> read to model }.collectLatest { (read, model) ->
            catchUp(read, model)
        }
    }

    /** Brings the log in step with [story]'s beats as they are now. A newer change cancels it part way. */
    private suspend fun catchUp(story: Story, model: DraftingModel?) {
        val log = forgetGone(story) ?: return
        if (model != null) readChanged(story, log, model)
    }

    /** Forgets what was read from beats no longer in [story]; the log that is left, or `null` if that failed. */
    private suspend fun forgetGone(story: Story): List<LedgerOp>? {
        val log = ledgers.log(story.id).first()
        val beats = story.beats.mapTo(HashSet(), Beat::id)
        val gone = log.mapNotNull { it.scrapedFrom() }.filterNotTo(HashSet(), beats::contains)
        if (gone.isEmpty()) return log
        if (ledgers.forget(story.id, gone) is Outcome.Failure) return null
        return log.filterNot { it.scrapedFrom() in gone }
    }

    /** Reads, in order, every model beat whose words changed since it was last read, stopping at a failure. */
    private suspend fun readChanged(story: Story, start: List<LedgerOp>, model: DraftingModel) {
        var log = start
        val read = log.filterIsInstance<LedgerOp.Scene>()
            .filter { it.source == Source.Scraper(it.beat) }
            .associate { it.beat to it.read }
        for (beat in story.beats.filter { it.kind != Beat.Kind.Turn }) {
            if (read[beat.id] == ReadBeat.digest(story, beat.id)) continue
            val ledger = DefaultStoryLedgers.fold(story, log)
            val ops = when (val answer = readBeat(story, ledger, beat.id, model)) {
                is Outcome.Failure -> return
                is Outcome.Success -> answer.value
            }
            if (ledgers.reread(story.id, beat.id, ops) is Outcome.Failure) return
            log = log.filterNot { it.scrapedFrom() == beat.id } + ops
        }
    }

    private fun LedgerOp.scrapedFrom(): BeatId? = (source as? Source.Scraper)?.beat
}
