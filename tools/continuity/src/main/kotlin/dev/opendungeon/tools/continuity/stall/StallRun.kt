package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.context.DefaultAssembleNarration
import dev.opendungeon.domain.context.DefaultAssemblePerspective
import dev.opendungeon.domain.continuity.DefaultReadBeat
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BundledNamingGuide
import dev.opendungeon.domain.drafting.CheckLine
import dev.opendungeon.domain.drafting.DefaultChooseResponders
import dev.opendungeon.domain.drafting.DefaultSpeakInCharacter
import dev.opendungeon.domain.drafting.DefaultWriteBeat
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.ledger.DefaultStoryLedgers
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.withNewcomers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.tools.continuity.beats.BeatCall
import dev.opendungeon.tools.continuity.beats.Quotes
import dev.opendungeon.tools.continuity.beats.Recording
import dev.opendungeon.tools.continuity.beats.wireName
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * What a `stalls` run plays: each of [scenes] written on for its rounds in each of [voicings], [samples] times. The
 * [player] model types the player's turns; the [judge] reads each finished stretch.
 */
internal data class StallPlan(
    val scenes: List<StallScene>,
    val voicings: List<Voicing>,
    val subject: ModelChoice,
    val player: ModelChoice,
    val judge: ModelChoice,
    val samples: Int,
    val concurrency: Int,
)

/**
 * Plays scenes the way a person plays a story: the app's own beat writer writes each beat, the app's own reader
 * keeps the ledger after it as play does, and a simulated player answers each beat with a turn. Then the judge says
 * of every beat whether it moved the story on, and where it took the player's choices from them.
 */
internal interface StallRun {
    suspend fun run(plan: StallPlan, onRollout: (finished: Int, total: Int) -> Unit = { _, _ -> }): List<Rollout>
}

@Inject
@ContributesBinding(AppScope::class)
internal class DefaultStallRun(
    private val generator: TextGenerator,
    private val structured: StructuredGenerator,
    private val ids: IdGenerator,
    private val player: SimulatedPlayer,
    private val judge: StallJudge,
) : StallRun {

    override suspend fun run(plan: StallPlan, onRollout: (finished: Int, total: Int) -> Unit): List<Rollout> =
        coroutineScope {
            val permits = Semaphore(plan.concurrency)
            val total = plan.scenes.size * plan.voicings.size * plan.samples
            val finished = AtomicInteger()
            plan.scenes.flatMap { scene ->
                plan.voicings.flatMap { voicing ->
                    (1..plan.samples).map { sample ->
                        async {
                            permits.withPermit { judged(plan, play(plan, scene, voicing, sample)) }
                                .also { onRollout(finished.incrementAndGet(), total) }
                        }
                    }
                }
            }.awaitAll()
        }

    /** [scene] played for its rounds, or until a call fails; what was played by then is kept either way. */
    private suspend fun play(plan: StallPlan, scene: StallScene, voicing: Voicing, sample: Int): Rollout {
        val playing = Playing(plan, scene, voicing)
        playing.readSeed()
        var failure: String? = null
        for (round in 1..scene.rounds) {
            failure = playing.round(round)
            if (failure != null) break
        }
        return Rollout(
            scene = scene.id,
            voicing = voicing.wireName,
            sample = sample,
            entries = playing.entries.toList(),
            costUsd = playing.cost.toPlainString(),
            readFailures = playing.readFailures,
            failure = failure,
        )
    }

    /** One rollout as it is played: the story so far, its ledger, and what was written. */
    private inner class Playing(private val plan: StallPlan, scene: StallScene, private val voicing: Voicing) {
        private val ledger = InMemoryLedger()
        private val writerModel = DraftingModel(plan.subject.model, plan.subject.tuning)
        private val readBeat = DefaultReadBeat(structured, ids)
        private val how = scene.player
        private var story = scene.story()

        val entries = story.beats.map { RolloutEntry.of(it, story.setup, number = null) }.toMutableList()
        var cost: BigDecimal = BigDecimal.ZERO
            private set
        var readFailures = 0
            private set

        /** What the opening and the seeded beats made true, read first, as play reads every beat a model wrote. */
        suspend fun readSeed() {
            story.beats.filter { it.kind != Beat.Kind.Turn }.forEach { read(it.id) }
        }

        /** The player's turn and the beat that answers it; what failed, or `null` when both were written. */
        suspend fun round(round: Int): String? {
            val turn = when (val typed = player.next(story, how, plan.player)) {
                is Outcome.Failure -> return "The simulated player failed in round $round: ${typed.error}"
                is Outcome.Success -> typed.value
            }
            val turnBeat = Beat(BeatId("round-$round-turn"), Beat.Kind.Turn, turn.text, turn.mode.turn)
            story = story.copy(beats = story.beats + turnBeat)
            entries += RolloutEntry.of(turnBeat, story.setup, number = null)

            val calls = Collections.synchronizedList(mutableListOf<BeatCall>())
            val written = writer(ledger, Recording(generator, calls), voicing)(
                story.copy(setup = met()),
                BeatAsk.Next(),
                writerModel,
            ).last()
            return when (written) {
                is WritingProgress.Written -> {
                    written.cost?.let { cost += it }
                    val beat = Beat(
                        BeatId("round-$round"),
                        Beat.Kind.Narration,
                        written.text,
                        cost = written.cost,
                        tellings = listOfNotNull(written.telling?.takeIf { it.text == written.text }),
                    )
                    story = story.copy(beats = story.beats + beat)
                    read(beat.id)
                    // Read first, so someone the beat brought in is called by the name it gave them.
                    entries += RolloutEntry.of(beat, met(), number = round).copy(calls = calls.toList())
                    null
                }
                is WritingProgress.Failed -> "The beat writer failed in round $round: ${written.error}"
                is WritingProgress.Writing -> error("A writer ends written or failed")
            }
        }

        /** The setup with everyone the story has met so far, as play shows it to the writer. */
        private fun met(): StorySetup = story.setup.withNewcomers(DefaultStoryLedgers.fold(story, ledger.ops.value))

        private suspend fun read(beat: BeatId) {
            val before = DefaultStoryLedgers.fold(story, ledger.ops.value)
            when (val ops = readBeat(story, before, beat, writerModel)) {
                is Outcome.Success -> ledger.reread(story.id, beat, ops.value)
                is Outcome.Failure -> readFailures++
            }
        }
    }

    /** The app's beat writer, wired as play wires it, over this rollout's own ledger and recorder. */
    private fun writer(ledger: LedgerRepository, recording: TextGenerator, voicing: Voicing) = DefaultWriteBeat(
        recording,
        DefaultAssembleNarration(ledger),
        DefaultAssemblePerspective(ledger),
        DefaultSpeakInCharacter(recording, CheckLine.None),
        DefaultChooseResponders(),
        BundledNamingGuide(),
        DefaultSentenceBuilder(),
        voicing,
    )

    /** [rollout] with the judge's verdict on each beat it wrote, and the parts it quoted marked. */
    private suspend fun judged(plan: StallPlan, rollout: Rollout): Rollout {
        val beats = rollout.entries.mapNotNull { it.number }
        if (beats.isEmpty()) return rollout
        return when (val judged = judge.judge(StallTranscript.of(rollout), beats, plan.judge)) {
            is StallJudgement.Failed -> rollout.copy(failure = rollout.failure ?: "The judge failed: ${judged.reason}")
            is StallJudgement.Judged -> {
                val byNumber = judged.beats.associateBy { it.beat }
                rollout.copy(
                    entries = rollout.entries.map { entry ->
                        entry.number?.let(byNumber::get)?.let(entry::judged) ?: entry
                    },
                )
            }
        }
    }

    /** A story's ledger log, held in memory for one rollout: what the app's own repository keeps in play. */
    private class InMemoryLedger : LedgerRepository {
        val ops = MutableStateFlow<List<LedgerOp>>(emptyList())

        override fun log(story: StoryId): Flow<List<LedgerOp>> = ops

        override suspend fun append(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> {
            this.ops.value += ops
            return Outcome.Success(Unit)
        }

        override suspend fun reread(story: StoryId, beat: BeatId, ops: List<LedgerOp>): Outcome<Unit, StorageError> {
            this.ops.value = this.ops.value.filterNot { it.source == Source.Scraper(beat) } + ops
            return Outcome.Success(Unit)
        }

        override suspend fun replace(story: StoryId, ops: List<LedgerOp>): Outcome<Unit, StorageError> {
            this.ops.value = ops
            return Outcome.Success(Unit)
        }

        override suspend fun forget(story: StoryId, beats: Set<BeatId>): Outcome<Unit, StorageError> {
            this.ops.value = this.ops.value.filterNot { op -> beats.any { op.source == Source.Scraper(it) } }
            return Outcome.Success(Unit)
        }
    }
}

/** One scene played once one way: every beat and turn in order, the seed first. */
@Serializable
internal data class Rollout(
    val scene: String,
    /** How its beats were voiced, as `--voicing` names it. */
    val voicing: String,
    val sample: Int,
    val entries: List<RolloutEntry>,
    /** What writing its beats cost, as OpenRouter charged it; the player, reader and judge are not counted. */
    val costUsd: String? = null,
    /** Beats the app's reader could not read: as in play, the window then reaches back over them. */
    val readFailures: Int = 0,
    val failure: String? = null,
) {
    /** The beats the narrator wrote in play, each with its verdict once judged. */
    val written: List<RolloutEntry> get() = entries.filter { it.number != null }

    /** The longest run of written beats in a row that did not advance the story. */
    val longestStall: Int
        get() = written.fold(0 to 0) { (longest, current), entry ->
            val run = if (entry.verdict == null || entry.verdict == Momentum.Advanced) 0 else current + 1
            maxOf(longest, run) to run
        }.first
}

/** A beat or a turn of a rollout, part by part, and what the judge made of it when it is a beat written in play. */
@Serializable
internal data class RolloutEntry(
    val kind: EntryKind,
    /** The beat's number among those written in play; `null` for the seed and for turns. */
    val number: Int? = null,
    /** How the player meant a turn: do, say or think. */
    val mode: String? = null,
    val parts: List<RolloutPart>,
    val verdict: Momentum? = null,
    /** What the judge saw bearing down when the beat began. */
    val pressure: String? = null,
    val changed: String? = null,
    /** Whether something the world did reached "you" in this beat. */
    val landedOnYou: Boolean? = null,
    val stalling: List<String> = emptyList(),
    val overriding: List<String> = emptyList(),
    val calls: List<BeatCall> = emptyList(),
) {
    val text: String get() = parts.joinToString(" ") { it.text }

    /** This beat with [judgement], each quote marked on the part that holds it. */
    fun judged(judgement: BeatJudgement): RolloutEntry {
        val marked = parts.toMutableList()
        val indexed = parts.map { it.text }.withIndex().toList()
        judgement.stalling.forEach { quote ->
            Quotes.partOf(quote, indexed)?.let { marked[it] = marked[it].copy(stalling = true) }
        }
        judgement.overriding.forEach { quote ->
            Quotes.partOf(quote, indexed)?.let { marked[it] = marked[it].copy(overriding = true) }
        }
        return copy(
            parts = marked,
            verdict = judgement.verdict,
            pressure = judgement.pressure.takeIf(String::isNotBlank),
            changed = judgement.changed.takeIf(String::isNotBlank),
            landedOnYou = judgement.landedOnYou,
            stalling = judgement.stalling,
            overriding = judgement.overriding,
        )
    }

    companion object {
        /** [beat] as a rollout shows it, naming whoever speaks in it as [setup] calls them. */
        fun of(beat: Beat, setup: StorySetup, number: Int?): RolloutEntry {
            val parts = beat.telling?.parts?.map { told ->
                RolloutPart(
                    text = told.text,
                    speaker = when (val who = told.speaker) {
                        is Speaker.Person ->
                            setup.people.firstOrNull { it.id == who.id }?.let { it.name ?: it.role }
                                ?: who.id.value
                        is Speaker.Unnamed -> who.name
                        null -> null
                    },
                    private = told.heardBy == Hearers.You,
                    opensParagraph = told.opensParagraph,
                )
            } ?: paragraphs(beat.text)
            return RolloutEntry(
                kind = when (beat.kind) {
                    Beat.Kind.Turn -> EntryKind.Turn
                    else -> if (number == null) EntryKind.Seed else EntryKind.Beat
                },
                number = number,
                mode = beat.kind.takeIf { it == Beat.Kind.Turn }?.let { beat.mode.wire },
                parts = parts,
            )
        }

        private fun paragraphs(text: String): List<RolloutPart> =
            text.split(Regex("""\n\s*\n""")).map(String::trim).filter(String::isNotEmpty)
                .mapIndexed { index, paragraph -> RolloutPart(paragraph, opensParagraph = index > 0) }

        private val TurnMode.wire: String
            get() = when (this) {
                TurnMode.Do -> "do"
                TurnMode.Say -> "say"
                TurnMode.Think -> "think"
                TurnMode.Story -> "story"
            }
    }
}

@Serializable
internal enum class EntryKind { Seed, Turn, Beat }

/** One part of a beat: the narration's, or someone's own words and actions; marked where the judge quoted it. */
@Serializable
internal data class RolloutPart(
    val text: String,
    /** Whose part it is, by name; `null` for the narration. */
    val speaker: String? = null,
    /** Whether only the player's character perceives it. */
    val private: Boolean = false,
    val opensParagraph: Boolean = false,
    val stalling: Boolean = false,
    val overriding: Boolean = false,
)

/** A rollout as the judge reads it: the seed and turns as context, each beat written in play under its number. */
internal object StallTranscript {
    fun of(rollout: Rollout): String = rollout.entries.joinToString("\n\n") { entry ->
        val mark = when (entry.kind) {
            EntryKind.Seed -> "[Story, before play]"
            EntryKind.Turn -> "[The player's turn: ${entry.mode.word}]"
            EntryKind.Beat -> "[Beat ${entry.number}]"
        }
        "$mark\n${entry.text}"
    }

    private val String?.word: String
        get() = when (this) {
            "say" -> "what you say aloud"
            "think" -> "what you think, unheard"
            else -> "what you do"
        }
}
