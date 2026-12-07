package dev.opendungeon.feature.play.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.assistant.EditResult
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.SentContext
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.drafting.TuneModel
import dev.opendungeon.domain.drafting.WriteBeat
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.drafting.chronicle.KeepChronicle
import dev.opendungeon.domain.drafting.ensemble.PlanTurn
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Composer
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * A thin coordinator around the story: it opens it, decides what each verb may do to it, and keeps what
 * comes back.
 *
 * Verbs run one at a time on a single loop, which is the story's only writer while the session lives.
 * Each verb shows its result at once and then saves it; a save that fails takes the verb back and reports
 * why. Typing is the exception: text is shown as typed and saved once it settles, so a burst of keystrokes
 * is one write, and text that could not be saved stays on screen for the next save. Whatever is still
 * unsaved when the session's scope ends is saved on the way out.
 *
 * A model writing a beat is the other exception, since writing takes seconds and the player must be able
 * to stop it. The writing runs beside the loop and hands each piece back to it. While it runs, the screen
 * shows the story as the request left it, the turn sent and the direction used, but only a result is
 * saved: failing or leaving puts back the story as it was, turn and direction included. Stopping keeps
 * what was written so far. Whatever a model wrote, and every edit, can be taken back until the story
 * changes again.
 */
@Suppress("TooManyFunctions") // The verbs of PlaySession; everything else here is private.
internal class DefaultPlaySession(
    private val scope: CoroutineScope,
    private val repository: StoryRepository,
    private val writeBeat: WriteBeat,
    private val ids: IdGenerator,
    private val models: ResolveStoryModels,
    private val covers: StoryCover,
    private val planTurn: PlanTurn,
    private val keepChronicle: KeepChronicle,
    private val tuneModel: TuneModel,
    private val typingSettles: Duration = TYPING_SETTLES,
    private val moveGap: Duration = MOVE_GAP,
) : PlaySession {

    private val mutableState = MutableStateFlow<Play>(Play.Opening)
    override val state: StateFlow<Play> = mutableState.asStateFlow()

    private val outcomeChannel = Channel<PlayOutcome>(Channel.BUFFERED)
    override val outcomes: Flow<PlayOutcome> = outcomeChannel.receiveAsFlow()

    private val actions = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    // Read and written by the action loop only, so they need no locking.

    /** The story on screen. While a model writes, the story as it was before the request. */
    private var story: Story? = null

    /** The story as last written to the repository. */
    private var stored: Story? = null

    /** Saves typed text once typing pauses. */
    private var settling: Job? = null

    /** The model that writes the story, once known; `null` when none can. */
    private var drafting: StoryModel? = null

    /** The model writing a beat, if one is. */
    private var writing: Run? = null

    /** What the last change left for the line above the bar: what it changed, or its failure. */
    private var aftermath: Aftermath? = null

    /** What the narrator was sent for the latest beat asked for, to read as it does. */
    private var sent: SentContext? = null

    /** Changes that can be taken back, the latest last. Kept for as long as the session lives. */
    private val undoable = ArrayDeque<Step>()

    /** Changes taken back that can be made again, the latest taken back last. Any new change clears them. */
    private val redoable = ArrayDeque<Step>()

    private var confirmingLeave = false

    /** When the latest move of a turn told by the cast started, so the next keeps a moment after it. */
    private var lastMove: TimeMark = TimeSource.Monotonic.markNow() - MOVE_GAP

    /** Who opened the latest beat asked for, so writing it again opens it the same way. */
    private var lead: BeatLead = BeatLead.People

    /**
     * The story's people, lore cards and chronicle as stored, once read. Play never writes them, so they are followed: a
     * card edited on the people screen or by the assistant, or a line kept in the background, reaches the next beat
     * without the story being opened again.
     */
    private var cards: Cards? = null

    /** The story's cover and its painting, followed: the painting goes on whether or not the story stays open. */
    private var cover: CoverLine = CoverLine()

    init {
        scope.launch {
            try {
                for (action in actions) runIsolated(action)
            } finally {
                withContext(NonCancellable) { saveOnTheWayOut() }
            }
        }
    }

    override fun start(story: StoryId) = enqueue {
        if (this.story != null) return@enqueue
        mutableState.value = Play.Opening
        when (val read = repository.story(story)) {
            is Outcome.Failure -> mutableState.value = Play.Unreadable(read.error)
            is Outcome.Success -> {
                val opened = read.value
                if (opened == null) {
                    mutableState.value = Play.Missing
                } else {
                    stored = opened
                    show(opened)
                    followAround(opened.id)
                    // The chronicle is kept for as long as the story is open, beside play and never in its way.
                    scope.launch { reportingBugs(::reportBug) { keepChronicle(opened.id) } }
                }
            }
        }
    }

    /**
     * Follows what play reads but never writes, for as long as the session lives: the model that writes the story,
     * which the player may change any time; its people and lore cards as stored, which the people screen and the
     * assistant edit; its chronicle, kept in the background; and its cover.
     */
    private fun followAround(story: StoryId) {
        follow(models.writer(story), lost = null) { model ->
            drafting = model
            render()
        }
        val kept = repository.observe(story)
            .filterNotNull()
            .map { Cards(it.setup.protagonist, it.setup.cast, it.setup.lore, it.chronicle) }
            .distinctUntilChanged()
        // Cards that can no longer be followed stay as last read.
        follow<Cards?>(kept, lost = null) { it?.let(::takeCards) }
        // A cover that can no longer be followed stays as last seen.
        follow<CoverLine?>(covers.follow(story), lost = null) { now ->
            now?.let {
                cover = it
                render()
            }
        }
    }

    /**
     * Takes every value of [source] on the loop. A source that fails is a bug below, so play goes on with [lost] in its
     * place rather than die, and says so.
     */
    private fun <T> follow(source: Flow<T>, lost: T, take: (T) -> Unit) {
        scope.launch {
            source
                .catch { cause ->
                    if (cause is CancellationException || cause !is Exception) throw cause
                    enqueue {
                        take(lost)
                        report(PlayFailure.Unexpected(cause))
                    }
                }
                .collect { value -> enqueue { take(value) } }
        }
    }

    private fun takeCards(kept: Cards) {
        cards = kept
        // What is stored already holds them, so taking them in is no change to save.
        stored = stored?.withCards()
        render()
    }

    /** This story with the cards and chronicle as stored, when they have been read. */
    private fun Story.withCards(): Story = cards?.let {
        copy(setup = setup.copy(protagonist = it.protagonist, cast = it.cast, lore = it.lore), chronicle = it.chronicle)
    } ?: this

    override fun typeTurn(text: String) = type { current ->
        current.copy(unsent = current.unsent.copy(turn = text.take(Story.MAX_TURN_LENGTH)))
    }

    override fun chooseMode(mode: TurnMode) = type { current ->
        current.copy(unsent = current.unsent.copy(mode = mode))
    }

    override fun moveInOrOut(person: CharacterId) = type { current ->
        current.takeIf { it.ensemble }?.withSceneToggled(person)
    }

    override fun advance() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null } ?: return@enqueue
        next(current, BeatLead.People)
    }

    override fun narrate(lead: BeatLead) = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null } ?: return@enqueue
        next(current, lead)
    }

    override fun retry() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null && it.endsOnNarration() } ?: return@enqueue
        again(current, reason = null)
    }

    override fun openGuide() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer !is Composer.Guide } ?: return@enqueue
        place(current.withComposer(Composer.Guide(current.guide.orEmpty())))
    }

    override fun openReason() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null && it.endsOnNarration() } ?: return@enqueue
        place(current.withComposer(Composer.Reason("")))
    }

    override fun editBeat(beat: BeatId) = enqueue {
        val current = story ?: return@enqueue
        if (writing != null) return@enqueue refuse(Refusal.StopFirst)
        val open = current.unsent.composer
        if (open is Composer.Edit && open.beat == beat) return@enqueue
        if (open is Composer.Edit && current.editChanges(open)) return@enqueue refuse(Refusal.FinishEditFirst)
        val target = current.beats.firstOrNull { it.id == beat } ?: return@enqueue
        place(current.withComposer(Composer.Edit(beat, target.text)))
    }

    override fun typeNote(text: String) = type { current ->
        when (val open = current.unsent.composer) {
            null -> null
            is Composer.Guide -> current.withComposer(open.copy(text = text.take(Story.MAX_NOTE_LENGTH)))
            is Composer.Reason -> current.withComposer(open.copy(text = text.take(Story.MAX_NOTE_LENGTH)))
            is Composer.Edit -> current.withComposer(open.copy(text = text.take(Story.MAX_BEAT_LENGTH)))
        }
    }

    override fun submit() = enqueue {
        val current = idle() ?: return@enqueue
        when (val open = current.unsent.composer) {
            null -> Unit
            // The guide is kept before the beat is asked for, so a beat that fails, or is taken back, leaves it.
            is Composer.Guide -> {
                val guide = open.text.trim().ifEmpty { return@enqueue }
                val guided = current.copy(guide = guide).withComposer(null)
                if (commit(before = current, after = guided)) next(guided, BeatLead.People)
            }
            // An empty direction is a fresh take on the same beat.
            is Composer.Reason -> if (current.endsOnNarration()) again(current, open.text.trim().ifEmpty { null })
            is Composer.Edit -> saveEdit(current, open)
        }
    }

    override fun rewind() = enqueue {
        val current = idle()?.takeIf { it.canRewind() } ?: return@enqueue
        keep(before = current, after = current.copy(beats = current.beats.dropLast(1)), change = Status.Change.Rewound)
    }

    override fun deleteBeat() = enqueue {
        val current = idle() ?: return@enqueue
        val open = current.unsent.composer as? Composer.Edit ?: return@enqueue
        saveEdit(current, open.copy(text = ""))
    }

    override fun rewindTo(caret: Int) = enqueue {
        val current = idle() ?: return@enqueue
        val open = current.unsent.composer as? Composer.Edit ?: return@enqueue
        val after = current.rewoundTo(open, caret) ?: return@enqueue
        keep(before = current, after = after, change = Status.Change.RewoundTo, undoTo = current.withComposer(null))
    }

    override fun cancel() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer != null } ?: return@enqueue
        place(current.withComposer(null))
    }

    override fun setStyle(style: StoryStyle) = enqueue {
        val current = idle() ?: return@enqueue
        val note = style.note?.trim()?.take(StoryStyle.MAX_NOTE_LENGTH)?.takeIf(String::isNotEmpty)
        val after = current.copy(style = style.copy(note = note)).takeIf { it != current } ?: return@enqueue
        commit(before = current, after = after)
    }

    override fun removeGuide() = enqueue {
        val current = idle()?.takeIf { it.guide != null } ?: return@enqueue
        commit(before = current, after = current.copy(guide = null))
    }

    override fun stop() = enqueue {
        val run = writing ?: return@enqueue
        stopWriting()
        val kept = run.preview
        if (kept == null) {
            render()
        } else {
            // A stopped request reports no usage, so what it cost is not known here.
            val after = run.shown.withBeat(run.ask, kept, cost = null, ids)
            keptBy(run, after, Status.Change.Stopped)
        }
    }

    override fun reviseSetup(revision: SetupRevision) = enqueue {
        val current = idle() ?: return@enqueue
        val after = current.revised(revision).takeIf { it != current } ?: return@enqueue
        commit(before = current, after = after)
    }

    override fun setLimits(limits: ContentLimits) = enqueue {
        val current = idle() ?: return@enqueue
        val revision = SetupRevision.of(current.setup).copy(limits = limits)
        val after = current.revised(revision).takeIf { it != current } ?: return@enqueue
        commit(before = current, after = after)
    }

    override fun tune(sampler: Sampler, value: Double) = enqueue {
        idle() ?: return@enqueue
        val writer = drafting?.drafting ?: return@enqueue
        val line = samplersOf(writer.model, writer.tuning).find { it.sampler == sampler } ?: return@enqueue
        val tuning = line.tuned(writer.tuning, value).takeIf { it != writer.tuning } ?: return@enqueue
        // The writer is followed, so a kept tuning comes back through it and shows from there.
        when (val kept = tuneModel(writer.model.id, tuning)) {
            is Outcome.Success -> Unit
            is Outcome.Failure -> report(kept.error.asPlayFailure())
        }
    }

    override suspend fun reviseSetup(before: SetupRevision, after: SetupRevision): EditResult = answer {
        assisted(revisionFor(story, writing != null, before, after)) { current, revised ->
            commit(before = current, after = revised)
        }
    }

    /** A beat rewritten for the player is an edit like their own, so it can be taken back the same way. */
    override suspend fun rewriteBeat(beat: BeatId, before: String, after: String): EditResult = answer {
        assisted(rewriteFor(story, writing != null, beat, before, after)) { current, rewritten ->
            keep(before = current, after = rewritten, change = Status.Change.EditSaved)
        }
    }

    override fun repaintCover() = enqueue {
        story?.let { covers.repaint(it.id) }
    }

    override fun undo() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null } ?: return@enqueue
        val step = undoable.lastOrNull()?.takeIf { it.after.beats == current.beats } ?: return@enqueue
        takeBack(current, step)
    }

    /** Takes [step], the latest change kept, back from [current], so it can be made again. */
    private suspend fun takeBack(current: Story, step: Step) {
        val after = current.returning(from = step.after, to = step.before)
        if (commit(before = current, after = after, aftermath = Aftermath.Changed(Status.Change.Undone, after))) {
            undoable.removeLast()
            redoable.addLast(step)
            render()
        }
    }

    override fun redo() = enqueue {
        val current = idle()?.takeIf { it.unsent.composer == null } ?: return@enqueue
        val step = redoable.lastOrNull()?.takeIf { it.before.beats == current.beats } ?: return@enqueue
        val after = current.returning(from = step.before, to = step.after)
        if (commit(before = current, after = after, aftermath = Aftermath.Changed(Status.Change.Redone, after))) {
            redoable.removeLast()
            undoable.addLast(step)
            render()
        }
    }

    override fun previousVersion() = enqueue {
        val current = versioned() ?: return@enqueue
        val last = current.beats.last()
        if (last.take > 0) showVersion(current, last.take - 1)
    }

    override fun nextVersion() = enqueue {
        val current = versioned() ?: return@enqueue
        val last = current.beats.last()
        if (last.take + 1 < last.versions) showVersion(current, last.take + 1) else again(current, reason = null)
    }

    override fun tryAgain() = enqueue {
        val failed = aftermath as? Aftermath.Failed ?: return@enqueue
        val current = idle() ?: return@enqueue
        when (val ask = failed.ask) {
            // A turn told by the cast goes on from the move that failed, its moves before it kept.
            is BeatAsk.Next -> ask.cue?.let { cue ->
                move(listOf(cue) + failed.rest, ask.guide, ask.lead, from = current, shown = current)
            } ?: next(current, ask.lead)
            is BeatAsk.Again -> if (current.endsOnNarration()) again(current, ask.reason)
        }
    }

    override fun dismissFailure() = enqueue {
        if (aftermath !is Aftermath.Failed) return@enqueue
        aftermath = null
        render()
    }

    override fun back() = enqueue {
        if (story == null) return@enqueue outcomeChannel.send(PlayOutcome.Left)
        if (writing != null) {
            confirmingLeave = true
            render()
        } else {
            leave()
        }
    }

    override fun answerLeave(answer: LeaveAnswer) = enqueue {
        if (!confirmingLeave) return@enqueue
        when (answer) {
            LeaveAnswer.Stay -> {
                confirmingLeave = false
                render()
            }
            LeaveAnswer.Leave -> {
                stopWriting()
                render()
                leave()
            }
        }
    }

    /** Leaving keeps everything, so whatever was typed is saved first. */
    private suspend fun leave() {
        saveTyping()
        outcomeChannel.send(PlayOutcome.Left)
    }

    /**
     * The beat after the last one, opened by [lead], after the player's turn when they typed one, with their
     * direction.
     */
    private suspend fun next(current: Story, lead: BeatLead) {
        this.lead = lead
        val turn = current.unsent.turn.trim()
        val beats = if (turn.isEmpty()) current.beats else current.beats + current.turnBeat(BeatId(ids.next()))
        // The scene the player set is recorded by the turn's beats from here on, so it is set no longer.
        val played = current.copy(beats = beats, unsent = current.unsent.copy(turn = "", scene = null))
        if (lead == BeatLead.People && current.sendWaitsForLine()) {
            // An action told by the cast is a move of its own; the line that may follow it is said next.
            val after = played.copy(unsent = played.unsent.copy(mode = TurnMode.Say))
            keep(before = current, after = after, change = Status.Change.Added)
            return
        }
        val shown = played.copy(guide = null)
        if (!current.ensemble) {
            return startWriting(BeatAsk.Next(guide = current.guide, lead = lead), from = current, shown = shown)
        }
        // The moves are planned on the story with the player's scene still set, so they record it too.
        val moves = planTurn(current.copy(beats = beats), lead)
        move(moves, guide = current.guide, lead = lead, from = current, shown = shown)
    }

    /** The first of [moves], a turn told by the cast, and after it the rest, each kept as its own beat. */
    private suspend fun move(moves: List<Cue>, guide: String?, lead: BeatLead, from: Story, shown: Story) {
        val ask = BeatAsk.Next(guide = guide, lead = lead, cue = moves.first())
        startWriting(ask, from = from, shown = shown, rest = moves.drop(1))
    }

    /** The last beat again, for [reason] when the player gave one, with their direction. */
    private suspend fun again(current: Story, reason: String?) {
        val shown = current.copy(guide = null).withComposer(null)
        startWriting(BeatAsk.Again(guide = current.guide, reason = reason, lead = lead), from = current, shown = shown)
    }

    private suspend fun saveEdit(current: Story, edit: Composer.Edit) {
        if (!current.editChanges(edit) || !current.canSave(edit)) return
        val text = edit.text.trim()
        val closed = current.withComposer(null)
        val after = if (text.isEmpty()) {
            closed.copy(beats = current.beats.filterNot { it.id == edit.beat })
        } else {
            closed.copy(beats = current.beats.map { if (it.id == edit.beat) it.edited(text) else it })
        }
        val change = if (text.isEmpty()) Status.Change.BeatDeleted else Status.Change.EditSaved
        keep(before = current, after = after, change = change, undoTo = closed)
    }

    /** The story, when its last beat is one a model wrote and the player may look through its versions. */
    private fun versioned(): Story? = idle()?.takeIf { it.unsent.composer == null && it.endsOnNarration() }

    private suspend fun showVersion(current: Story, take: Int) {
        val after = current.copy(beats = current.beats.dropLast(1) + current.beats.last().showing(take))
        keep(before = current, after = after, change = Status.Change.VersionShown)
    }

    /**
     * Commits [after] as a change that can be taken back, to [undoTo]: the story as it was before, with its
     * composer closed. Making a new change forgets what was taken back.
     */
    private suspend fun keep(before: Story, after: Story, change: Status.Change, undoTo: Story = before): Boolean {
        if (!commit(before = before, after = after, aftermath = Aftermath.Changed(change, after))) return false
        undoable.addLast(Step(before = undoTo, after = after))
        while (undoable.size > HISTORY) undoable.removeFirst()
        redoable.clear()
        render()
        return true
    }

    private fun enqueue(action: suspend () -> Unit) {
        actions.trySend(action)
    }

    /** Makes the change [assisted] comes to with [make], or answers why not. */
    private suspend fun assisted(assisted: Assisted, make: suspend (Story, Story) -> Boolean): EditResult =
        when (assisted) {
            is Assisted.Answer -> assisted.result
            is Assisted.Change -> if (make(assisted.from, assisted.to)) EditResult.Made else EditResult.Failed
        }

    /** Runs [action] on the loop, like any verb, and gives what it answered; [EditResult.Failed] when it threw. */
    private suspend fun answer(action: suspend () -> EditResult): EditResult {
        val answered = CompletableDeferred<EditResult>()
        enqueue {
            try {
                answered.complete(action())
            } finally {
                answered.complete(EditResult.Failed)
            }
        }
        return answered.await()
    }

    /** The story on screen, when nothing is writing it. */
    private fun idle(): Story? = story?.takeIf { writing == null }

    /**
     * Shows what typing made of the story at once and saves it once typing settles. Typing waits while a
     * model writes, and puts away whatever the last change left on the line above the bar.
     */
    private fun type(transform: (Story) -> Story?) = enqueue {
        val before = idle() ?: return@enqueue
        val after = transform(before)?.takeIf { it != before } ?: return@enqueue
        aftermath = null
        place(after)
    }

    /** Shows [after] and saves it once typing settles, for changes too small to take back, like opening a composer. */
    private fun place(after: Story) {
        if (after.unsent.composer != story?.unsent?.composer) aftermath = aftermath.takeIf { it is Aftermath.Failed }
        show(after)
        settling?.cancel()
        settling = scope.launch {
            delay(typingSettles)
            enqueue(::saveTyping)
        }
    }

    /**
     * Shows [after] at once, then saves it; if the save fails, [before] comes back, with what the last
     * change left, and the failure is reported. Any change replaces what the last change left with
     * [aftermath], which is nothing unless the change can be taken back.
     */
    private suspend fun commit(before: Story, after: Story, aftermath: Aftermath? = null): Boolean {
        val aftermathBefore = this.aftermath
        this.aftermath = aftermath
        show(after)
        val saved = save(after)
        if (saved is Outcome.Failure) {
            this.aftermath = aftermathBefore
            show(before)
            report(PlayFailure.Storage(saved.error))
        }
        return saved is Outcome.Success
    }

    /**
     * Writes a beat beside the loop. Each piece comes back through the loop, tagged with this run, so a
     * piece that arrives after the run was stopped, or replaced, is dropped.
     */
    private suspend fun startWriting(ask: BeatAsk, from: Story, shown: Story, rest: List<Cue> = emptyList()) {
        val model = drafting?.drafting
        if (model == null) {
            aftermath = Aftermath.Failed(ask, DraftingError.NoModel)
            render()
            return
        }
        // What was typed before asking is kept even if the request fails.
        saveTyping()
        val run = Run(ask, from, shown, rest)
        sent = writeBeat.context(shown, ask, model)
        // A move that follows another waits a moment, so each is read as it comes rather than all at once.
        val wait = if (ask is BeatAsk.Next && ask.cue != null) moveGap - lastMove.elapsedNow() else Duration.ZERO
        lastMove = TimeSource.Monotonic.markNow()
        run.job = scope.launch(start = CoroutineStart.LAZY) {
            if (wait.isPositive()) delay(wait)
            write(run, model)
        }
        writing = run
        aftermath = null
        render()
        run.job.start()
    }

    /** Runs off the loop: it only hands pieces to it. */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun write(run: Run, model: DraftingModel) {
        try {
            writeBeat(run.shown, run.ask, model).collect { progress -> enqueue { onWritten(run, progress) } }
            // Reached only when the writer ended without its last word, which no writer should do.
            enqueue { endUnexpectedly(run, IllegalStateException("The beat writer ended without a result")) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // As in [runIsolated]: a writer that throws has a bug, and play outlives it.
            enqueue { endUnexpectedly(run, e) }
        }
    }

    private suspend fun onWritten(run: Run, progress: WritingProgress) {
        if (writing !== run) return
        when (progress) {
            is WritingProgress.Writing -> {
                run.preview = progress.text
                render()
            }
            is WritingProgress.Written -> {
                endWriting()
                val after = run.shown.withBeat(run.ask, progress.text, progress.cost, ids)
                    .spending(progress.cost)
                val change = if (run.ask is BeatAsk.Again) Status.Change.Rewritten else Status.Change.Added
                val kept = keptBy(run, after, change)
                val ask = run.ask
                // Each move is kept on its own, so the next starts from the story with it, as the player now reads it.
                if (kept && run.rest.isNotEmpty() && ask is BeatAsk.Next) {
                    move(run.rest, ask.guide, ask.lead, from = after, shown = after)
                }
            }
            is WritingProgress.Failed -> {
                endWriting()
                aftermath = Aftermath.Failed(run.ask, progress.error, run.rest)
                render()
            }
        }
    }

    /** Taking back what a run kept returns the story to how it was before the request, its composer closed. */
    private suspend fun keptBy(run: Run, after: Story, change: Status.Change) =
        keep(before = run.from, after = after, change = change, undoTo = run.from.withComposer(null))

    private suspend fun endUnexpectedly(run: Run, cause: Exception) {
        if (writing !== run) return
        endWriting()
        render()
        report(PlayFailure.Unexpected(cause))
    }

    private fun stopWriting() {
        writing?.job?.cancel()
        endWriting()
    }

    /** Writing is over, so leaving no longer stops anything and needs no asking. */
    private fun endWriting() {
        writing = null
        confirmingLeave = false
    }

    /** Saves typed text that is not stored yet. On failure the text stays on screen and is saved with the next change. */
    private suspend fun saveTyping() {
        val current = story ?: return
        val saved = save(current)
        if (saved is Outcome.Failure) report(PlayFailure.Storage(saved.error))
    }

    private suspend fun save(story: Story): Outcome<Unit, StorageError> {
        settling?.cancel()
        // A story made before the cards last changed is saved with them as they now stand.
        val carded = story.withCards()
        if (carded == stored) return Outcome.Success(Unit)
        return repository.save(carded).also { if (it is Outcome.Success) stored = carded }
    }

    /** Nobody is listening once the scope has ended, so a failure here can only be dropped. */
    private suspend fun saveOnTheWayOut() {
        val current = story ?: return
        if (current != stored) repository.save(current)
    }

    /**
     * The loop is the session's boundary, so one verb that throws must not end every verb after it. A throw
     * here is a bug in a rule, never an expected failure (those come back typed), so it is reported as
     * [PlayFailure.Unexpected] with its cause, and the verb is taken back.
     */
    @Suppress("TooGenericExceptionCaught")
    private suspend fun runIsolated(action: suspend () -> Unit) {
        val storyBefore = story
        val stateBefore = mutableState.value
        val writingBefore = writing
        val aftermathBefore = aftermath
        try {
            action()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Writing the verb started is stopped with it, so the screen is never left waiting on nothing.
            if (writing != null && writing !== writingBefore) stopWriting()
            story = storyBefore
            aftermath = aftermathBefore
            mutableState.value = stateBefore
            report(PlayFailure.Unexpected(e))
        }
    }

    private suspend fun reportBug(cause: Exception) = report(PlayFailure.Unexpected(cause))

    private suspend fun report(failure: PlayFailure) {
        outcomeChannel.send(PlayOutcome.Failed(failure))
    }

    private suspend fun refuse(reason: Refusal) {
        outcomeChannel.send(PlayOutcome.Refused(reason))
    }

    /** Builds the state before taking the story, so a state that fails to build changes nothing. */
    private fun show(story: Story) {
        val carded = story.withCards()
        mutableState.value = Play.Playing(stateOf(carded))
        this.story = carded
    }

    /** Shows the story again, for a change around it: writing, a question, a failure put away. */
    private fun render() {
        story?.let(::show)
    }

    private fun stateOf(story: Story): PlayState {
        val run = writing
        val shown = run?.shown ?: story
        val open = shown.unsent.composer
        return PlayState(
            story = story.id,
            beats = beatsOf(shown, rewriting = run?.ask is BeatAsk.Again),
            scene = shown.sceneOf(),
            writing = run?.let { Writing(again = it.ask is BeatAsk.Again, text = it.preview) },
            turn = TurnField(
                text = shown.unsent.turn,
                enabled = run == null,
                maxLength = Story.MAX_TURN_LENGTH,
                mode = shown.unsent.mode,
                lineMayFollow = run == null && shown.lineMayFollow(),
            ),
            guide = shown.guide?.takeIf { open == null },
            composer = open?.let(shown::composerOf),
            retryOffered = run == null && open == null && story.endsOnNarration(),
            rewindOffered = run == null && story.canRewind(),
            versions = versionsOf(story, idle = run == null),
            history = historyOf(story, idle = run == null, undoable.lastOrNull(), redoable.lastOrNull()),
            status = statusOf(story, run, aftermath),
            secondary = if (open != null && run == null) {
                Secondary.Cancel
            } else {
                Secondary.Guide(replacing = shown.guide != null, enabled = run == null)
            },
            primary = story.primaryOf(writing = run != null),
            style = story.style,
            model = drafting?.let(::modelLineOf),
            cost = costOf(story),
            setup = SetupRevision.of(story.setup),
            confirmingLeave = confirmingLeave,
            cover = cover,
            sent = sent,
            chronicle = story.chronicle.current(story.beats).filter { it.lines.isNotEmpty() },
        )
    }

    companion object {
        /** Long enough to span a burst of keystrokes, short enough that little is lost if the app dies. */
        val TYPING_SETTLES: Duration = 400.milliseconds

        /** The least time from one move of a turn told by the cast to the next, so each is seen arrive. */
        val MOVE_GAP: Duration = 600.milliseconds

        /** How many changes can be taken back, one by one: a long evening's worth. */
        const val HISTORY: Int = 100
    }
}

/** The writer as the settings show it: its name parted from its maker's, and the samplers it takes. */
private fun modelLineOf(writer: StoryModel): ModelLine {
    val (model, tuning) = writer.drafting
    val maker = model.name.substringBefore(MAKER_SEPARATOR, missingDelimiterValue = "").takeIf(String::isNotBlank)
    return ModelLine(
        name = if (maker == null) model.name else model.name.substringAfter(MAKER_SEPARATOR),
        own = writer.own,
        maker = maker,
        samplers = samplersOf(model, tuning),
    )
}

/** How the catalog sets a maker before a model's name: "DeepSeek: DeepSeek V3". */
private const val MAKER_SEPARATOR = ": "

/** Tunings are only ever stored on the device, so any other failure is one no rule expects. */
private fun DataError.asPlayFailure(): PlayFailure = when (this) {
    is DataError.Storage -> PlayFailure.Storage(error)
    else -> PlayFailure.Unexpected(IllegalStateException("A tuning failed to keep: $this"))
}

/** The line above the bar: what is being written, else what the last change left, while it still holds. */
private fun statusOf(story: Story, run: Run?, aftermath: Aftermath?): Status? {
    if (run != null) return Status.Writing(again = run.ask is BeatAsk.Again)
    return when (val left = aftermath) {
        null -> null
        is Aftermath.Failed -> Status.Failed(
            again = left.ask is BeatAsk.Again,
            error = left.error,
            fix = fixFor(left.error),
        )
        // What changed shows while the story is as the change left it and no composer covers the line.
        is Aftermath.Changed -> Status.Changed(left.change).takeIf {
            story == left.after &&
                story.unsent.composer == null
        }
    }
}

/**
 * Undo and redo, each while the beats are as the change it would reverse, [undo] or [redo], left them, and nothing
 * writes or is open.
 */
private fun historyOf(story: Story, idle: Boolean, undo: Step?, redo: Step?): History {
    val free = idle && story.unsent.composer == null
    return History(undo = free && undo?.after?.beats == story.beats, redo = free && redo?.before?.beats == story.beats)
}

/**
 * One run of a model writing [ask], which started on [from] and shows [shown] while it writes; [rest] are the moves of
 * a turn told by the cast still to write after it.
 */
private class Run(val ask: BeatAsk, val from: Story, val shown: Story, val rest: List<Cue> = emptyList()) {
    lateinit var job: Job

    /** What it has written so far. */
    var preview: String? = null
}

/** The parts of a story's setup that play reads and never writes. */
private data class Cards(
    val protagonist: Character?,
    val cast: List<Character>,
    val lore: List<LoreCard>,
    val chronicle: Chronicle,
)

/** One change kept: the story [before] and [after] it. */
private class Step(val before: Story, val after: Story)

/** What the last change left for the line above the bar, until the story changes. */
private sealed interface Aftermath {
    /** [after] was kept by [change]. */
    data class Changed(val change: Status.Change, val after: Story) : Aftermath

    /** Writing [ask] failed with [error]; [rest] are the moves of its turn that were still to come after it. */
    data class Failed(val ask: BeatAsk, val error: DraftingError, val rest: List<Cue> = emptyList()) : Aftermath
}

/** The story with what a model wrote for [ask]: a new beat after the last, or the last beat written again. */
private fun Story.withBeat(ask: BeatAsk, text: String, cost: BigDecimal?, ids: IdGenerator): Story = when (ask) {
    is BeatAsk.Next -> copy(
        beats =
            beats + Beat(BeatId(ids.next()), Beat.Kind.Narration, text, cost = cost, cue = ask.cue),
    )
    is BeatAsk.Again -> copy(beats = beats.dropLast(1) + beats.last().rewritten(text, cost))
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultPlaySessionFactory(
    private val repository: StoryRepository,
    private val writeBeat: WriteBeat,
    private val ids: IdGenerator,
    private val models: ResolveStoryModels,
    private val covers: StoryCover,
    private val planTurn: PlanTurn,
    private val keepChronicle: KeepChronicle,
    private val tuneModel: TuneModel,
) : PlaySession.Factory {
    override fun create(scope: CoroutineScope): PlaySession =
        DefaultPlaySession(scope, repository, writeBeat, ids, models, covers, planTurn, keepChronicle, tuneModel)
}
