package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.drafting.chronicle.CaptureEvent
import dev.opendungeon.domain.drafting.chronicle.ChronicleError
import dev.opendungeon.domain.drafting.chronicle.CondenseChronicle
import dev.opendungeon.domain.drafting.chronicle.KeepChronicle
import dev.opendungeon.domain.drafting.chronicle.ResolveSummaryModel
import dev.opendungeon.domain.drafting.chronicle.ResummarizeChronicle
import dev.opendungeon.domain.story.AddToChronicle
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.RewritePassage
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * The chronicle of the story on screen: kept in the background for as long as the screen lives, and what the player
 * does to it. What it says shows through play, which follows it; this is the work on it.
 */
public interface ChronicleBook {
    public val state: StateFlow<ChronicleState>

    /** What the player asked for that could not be done. */
    public val failures: Flow<PlayFailure>

    /** Keeps [story]'s chronicle from now on. Ignored once a story is open. */
    public fun open(story: StoryId)

    /** Rewrites [passage] as [text], as the player's own. */
    public fun rewrite(passage: PassageId, text: String)

    /** Adds [text] after the newest lines, as the player's own. */
    public fun add(text: String)

    /**
     * Reads what just happened into a line, the player having seen something significant. The chronicle is never
     * written but when asked: this is how it grows. Ignored while busy.
     */
    public fun capture()

    /** Summarizes the story again from the start, keeping the player's own lines. Ignored while busy. */
    public fun resummarize()

    /** Folds the chronicle down now, keeping the player's own lines. Ignored while busy. */
    public fun condense()

    public fun interface Factory {
        public fun create(scope: CoroutineScope): ChronicleBook
    }
}

public data class ChronicleState(
    /** The chronicle is being written: captured, summarized again or condensed. Asking for more meanwhile is ignored. */
    val busy: Boolean = false,
    /** The model that keeps it, once known; `null` while none can. */
    val model: SummaryLine? = null,
)

/** The model that keeps the chronicle by [name]; [chosen] when it was chosen for summaries, not the story's own. */
public data class SummaryLine(val name: String, val chosen: Boolean)

internal class DefaultChronicleBook(
    private val scope: CoroutineScope,
    private val keepChronicle: KeepChronicle,
    private val models: ResolveSummaryModel,
    private val rewritePassage: RewritePassage,
    private val addToChronicle: AddToChronicle,
    private val captureEvent: CaptureEvent,
    private val resummarizeChronicle: ResummarizeChronicle,
    private val condenseChronicle: CondenseChronicle,
) : ChronicleBook {

    private val writing = MutableStateFlow(false)
    private val model = MutableStateFlow<SummaryLine?>(null)

    override val state: StateFlow<ChronicleState> =
        combine(writing, model) { writing, model -> ChronicleState(writing, model) }
            .stateIn(scope, SharingStarted.Eagerly, ChronicleState())

    private val failureChannel = Channel<PlayFailure>(Channel.BUFFERED)
    override val failures: Flow<PlayFailure> = failureChannel.receiveAsFlow()

    private var story: StoryId? = null

    override fun open(story: StoryId) {
        if (this.story != null) return
        this.story = story
        // Kept beside play and never in its way: a bug in it is said, and play goes on.
        scope.launch { reportingBugs(::reportBug) { keepChronicle(story) } }
        scope.launch {
            reportingBugs(::reportBug) {
                models(story).collect { model.value = it?.let { SummaryLine(it.model.name, it.chosen) } }
            }
        }
    }

    override fun rewrite(passage: PassageId, text: String) = work { story ->
        rewritePassage(story, passage, text).storageFailure()
    }

    override fun add(text: String) = work { story -> addToChronicle(story, text).storageFailure() }

    override fun capture() = write { story -> captureEvent(story) }

    override fun resummarize() = write { story -> resummarizeChronicle(story) }

    override fun condense() = write { story -> condenseChronicle(story) }

    /** Runs [job], one of the model's writes, alone and busy meanwhile; ignored while another runs. */
    private fun write(job: suspend (StoryId) -> Outcome<*, ChronicleError>) {
        if (writing.value) return
        work { story ->
            writing.value = true
            try {
                (job(story) as? Outcome.Failure)?.error?.let { error ->
                    when (error) {
                        is ChronicleError.Drafting -> PlayFailure.Drafting(error.error)
                        is ChronicleError.Storage -> PlayFailure.Storage(error.error)
                    }
                }
            } finally {
                writing.value = false
            }
        }
    }

    /** Runs [job] on the open story, saying the failure it comes to; ignored before a story is open. */
    private fun work(job: suspend (StoryId) -> PlayFailure?) {
        val open = story ?: return
        scope.launch {
            reportingBugs(::reportBug) { job(open)?.let { failureChannel.send(it) } }
        }
    }

    private suspend fun reportBug(cause: Exception) = failureChannel.send(PlayFailure.Unexpected(cause))

    private fun <T> Outcome<T, StorageError>.storageFailure(): PlayFailure? =
        (this as? Outcome.Failure)?.let { PlayFailure.Storage(it.error) }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultChronicleBookFactory(
    private val keepChronicle: KeepChronicle,
    private val models: ResolveSummaryModel,
    private val rewritePassage: RewritePassage,
    private val addToChronicle: AddToChronicle,
    private val captureEvent: CaptureEvent,
    private val resummarizeChronicle: ResummarizeChronicle,
    private val condenseChronicle: CondenseChronicle,
) : ChronicleBook.Factory {
    override fun create(scope: CoroutineScope): ChronicleBook = DefaultChronicleBook(
        scope,
        keepChronicle,
        models,
        rewritePassage,
        addToChronicle,
        captureEvent,
        resummarizeChronicle,
        condenseChronicle,
    )
}
