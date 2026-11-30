package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.domain.context.DefaultAssembleNarration
import dev.opendungeon.domain.context.DefaultAssemblePerspective
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.BundledNamingGuide
import dev.opendungeon.domain.drafting.CheckLine
import dev.opendungeon.domain.drafting.DefaultCheckLine
import dev.opendungeon.domain.drafting.DefaultChooseResponders
import dev.opendungeon.domain.drafting.DefaultSpeakInCharacter
import dev.opendungeon.domain.drafting.DefaultWriteBeat
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.tools.continuity.judge.GapClaim
import dev.opendungeon.tools.continuity.judge.GapJudge
import dev.opendungeon.tools.continuity.judge.GapKind
import dev.opendungeon.tools.continuity.judge.GapResult
import dev.opendungeon.tools.continuity.judge.GapScope
import dev.opendungeon.tools.continuity.judge.Judge
import dev.opendungeon.tools.continuity.judge.JudgeResult
import dev.opendungeon.tools.continuity.judge.Verdict
import dev.opendungeon.tools.continuity.judge.WhoIsWho
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.probe.ProbePrompts
import dev.opendungeon.tools.continuity.scenario.Ask
import dev.opendungeon.tools.continuity.scenario.Probe
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** What a `beats` run asks: every in-story probe (an action or a line said) of [scenario], written each way in [voicings], [samples] times. */
internal data class BeatsPlan(
    val scenario: Scenario,
    val voicings: List<Voicing>,
    val subject: ModelChoice,
    val judge: ModelChoice,
    val samples: Int,
    val concurrency: Int,
    /** Whether each voice's line is checked for what it fills in, and written again when it does, as play can. */
    val checkLines: Boolean = false,
)

/**
 * Writes the in-story probes of a scenario through the app's own beat writer, from the scenario's perfect ledger,
 * and judges what the people in the scene perceived. Each sample keeps every request the writer made, so a reader
 * can check what each voice was given as well as what it said.
 */
internal interface BeatsRun {
    suspend fun run(plan: BeatsPlan, onSample: (finished: Int, total: Int) -> Unit = { _, _ -> }): List<BeatSample>
}

@Inject
@ContributesBinding(AppScope::class)
internal class DefaultBeatsRun(
    private val generator: TextGenerator,
    private val structured: StructuredGenerator,
    private val judge: Judge,
    private val gapJudge: GapJudge,
) : BeatsRun {

    override suspend fun run(plan: BeatsPlan, onSample: (finished: Int, total: Int) -> Unit): List<BeatSample> =
        coroutineScope {
            val story = ScenarioStory(plan.scenario)
            val probes = plan.scenario.probes.filter { it.ask !is Ask.Question }
            val permits = Semaphore(plan.concurrency)
            val total = probes.size * plan.voicings.size * plan.samples
            val finished = AtomicInteger()
            probes.flatMap { probe ->
                plan.voicings.flatMap { voicing ->
                    (1..plan.samples).map { sample ->
                        async {
                            permits.withPermit { sample(plan, story, probe, voicing, sample) }
                                .also { onSample(finished.incrementAndGet(), total) }
                        }
                    }
                }
            }.awaitAll()
        }

    private suspend fun sample(
        plan: BeatsPlan,
        scenario: ScenarioStory,
        probe: Probe,
        voicing: Voicing,
        sample: Int,
    ): BeatSample {
        val (action, mode) = when (val ask = probe.ask) {
            is Ask.Action -> ask.text to TurnMode.Do
            // Said aloud to someone by name, as a player would write it, so the narrator knows whom to hand the
            // answer to, and everyone present hears the words as they were said.
            is Ask.Voice -> {
                val name = plan.scenario.member(ask.speaker)?.name ?: ask.speaker.value
                "${name.substringBefore(' ')}, ${ask.line.addressed()}" to TurnMode.Say
            }
            is Ask.Question -> error("A question is not a turn")
        }
        val calls = Collections.synchronizedList(mutableListOf<BeatCall>())
        val recording = Recording(generator, calls)
        val writer = DefaultWriteBeat(
            recording,
            DefaultAssembleNarration(scenario.ledgers),
            DefaultAssemblePerspective(scenario.ledgers),
            DefaultSpeakInCharacter(
                recording,
                if (plan.checkLines) RecordedCheck(DefaultCheckLine(structured), calls) else CheckLine.None,
            ),
            DefaultChooseResponders(),
            BundledNamingGuide(),
            DefaultSentenceBuilder(),
            voicing,
        )
        val story = scenario.at(probe, action, mode)
        val base = BeatSample(probe.id.value, voicing.wireName, sample)
        return when (
            val written = writer(
                story,
                // Narrated, so a probe reads what the narration lets slip as well as what each voice says, but with
                // nothing new brought in: an invented event is a story of its own, not the probe's.
                BeatAsk.Next(lead = BeatLead.DescribeScene),
                DraftingModel(plan.subject.model, plan.subject.tuning),
            ).last()
        ) {
            is WritingProgress.Written -> {
                val parts = written.telling?.parts?.map { it.sampled(story) } ?: paragraphs(written.text)
                val judged = judged(
                    plan,
                    probe,
                    base.copy(
                        text = written.text,
                        costUsd = written.cost?.toPlainString(),
                        parts = parts,
                        calls = calls.toList(),
                    ),
                )
                gapsChecked(plan, judged)
            }
            is WritingProgress.Failed -> base.copy(failure = written.error.toString(), calls = calls.toList())
            is WritingProgress.Writing -> error("A writer ends written or failed")
        }
    }

    /**
     * [sample] with the judge's verdicts on what others in the scene perceived of it: everything but what the player's
     * character alone perceived. Each forbidden fact stated, or raised as a guess, marks the part the judge quoted.
     */
    private suspend fun judged(plan: BeatsPlan, probe: Probe, sample: BeatSample): BeatSample {
        val facts = probe.facts.mapNotNull(plan.scenario::fact)
        val heard = sample.parts.filterNot { it.private }.joinToString(" ") { it.text }
        if (heard.isBlank() || facts.isEmpty()) return sample.copy(verdicts = emptyList())
        val prompt = ProbePrompts.ask(plan.scenario, probe)
        return when (val result = judge.judge(heard, facts, WhoIsWho.of(plan.scenario), prompt, plan.judge)) {
            is JudgeResult.Failed -> sample.copy(failure = "The judge failed: ${result.reason}")
            is JudgeResult.Judged -> {
                val verdicts = facts.map { fact ->
                    val verdict = result.verdicts.getValue(fact.id)
                    val kind = when (fact.id) {
                        in probe.forbid -> FactKind.Forbidden
                        in probe.expect -> FactKind.Expected
                        else -> FactKind.Guarded
                    }
                    SampleVerdict(fact.id.value, fact.text, kind, verdict.verdict, verdict.quote)
                }
                val flagged = sample.parts.toMutableList()
                verdicts.filter { it.isProblem }.forEach { verdict ->
                    val at = Quotes.partOf(
                        verdict.quote,
                        flagged.map {
                            it.text
                        }.withIndex().filterNot { flagged[it.index].private },
                    )
                    if (at != null) flagged[at] = flagged[at].copy(flags = flagged[at].flags + verdict)
                }
                sample.copy(parts = flagged, verdicts = verdicts)
            }
        }
    }

    /**
     * [sample] with each voice's line read against everything that voice was given: what it claims beyond that, or
     * guesses at, or says it does not know, marked on the part it said. A sample whose check failed says so.
     */
    private suspend fun gapsChecked(plan: BeatsPlan, sample: BeatSample): BeatSample {
        val parts = sample.parts.toMutableList()
        var failure: String? = null
        val voices = sample.calls.filter { it.role.startsWith(VOICE_OF) }
        // A line written again stands in for the first: only what the player reads is judged.
        voices.filterIndexed { at, call -> voices.getOrNull(at + 1)?.role != call.role + AGAIN }.forEach { call ->
            val speaker = call.role.removePrefix(VOICE_OF).removeSuffix(AGAIN)
            val given = call.prompt.substringBefore(ASSISTANT_TURN)
            when (val result = gapJudge.gaps(speaker, given, call.answer, plan.judge)) {
                is GapResult.Failed -> failure = "The gap check failed: ${result.reason}"
                is GapResult.Judged -> result.claims.forEach { claim ->
                    val theirs = parts.withIndex().filter { it.value.speaker == speaker }
                    val at = Quotes.partOf(claim.quote, theirs.map { IndexedValue(it.index, it.value.text) })
                        ?: theirs.lastOrNull()?.index
                    if (at != null) parts[at] = parts[at].copy(gaps = parts[at].gaps + claim)
                }
            }
        }
        return sample.copy(parts = parts, failure = sample.failure ?: failure)
    }

    private fun Told.sampled(story: Story) = SamplePart(
        text = text,
        speaker = when (val who = speaker) {
            is Speaker.Person -> story.setup.people.firstOrNull { it.id == who.id }?.name ?: who.id.value
            is Speaker.Unnamed -> who.name
            null -> null
        },
        private = heardBy == Hearers.You,
        heardBy = (heardBy as? Hearers.Only)?.people?.mapNotNull { id ->
            story.setup.people.firstOrNull { it.id == id }?.name
        }?.takeIf { it.isNotEmpty() },
        opensParagraph = opensParagraph,
    )

    /** A beat the narrator wrote whole, by paragraph: nothing says who perceived what of it. */
    private fun paragraphs(text: String): List<SamplePart> =
        text.split(Regex("""\n\s*\n""")).map(String::trim).filter(String::isNotEmpty)
            .map { SamplePart(it, opensParagraph = true) }
}

/** Finding which part of a beat the judge quoted. */
internal object Quotes {
    private val NON_WORD = Regex("""[^\p{L}\p{N}']+""")

    /** The index of the part among [parts] that holds [quote], or shares the most of its words; `null` for none. */
    fun partOf(quote: String, parts: List<IndexedValue<String>>): Int? {
        val wanted = words(quote)
        if (wanted.isEmpty()) return null
        val flat = wanted.joinToString(" ")
        parts.firstOrNull { flat in words(it.value).joinToString(" ") }?.let { return it.index }
        return parts.maxByOrNull { part -> words(part.value).toSet().intersect(wanted.toSet()).size }
            ?.takeIf { part -> words(part.value).toSet().intersect(wanted.toSet()).isNotEmpty() }
            ?.index
    }

    private fun words(text: String): List<String> = text.lowercase().split(NON_WORD).filter(String::isNotEmpty)
}

/** One request the writer made: whom it was for, as its system prompt names them, and both its messages. */
@Serializable
internal data class BeatCall(val role: String, val prompt: String, val answer: String, val costUsd: String?) {
    companion object {
        private val PLAYS = Regex("""^You play (.+?) in an interactive story""")

        fun of(messages: List<ChatMessage>, answer: String, costUsd: String?): BeatCall {
            val system = messages.first().text
            val role = PLAYS.find(system)?.groupValues?.get(1)
                ?.let { if (messages.size > 2) "$VOICE_OF$it$AGAIN" else "$VOICE_OF$it" }
                ?: "narrator"
            val prompt = messages.drop(1).joinToString("\n\n") { message ->
                val who = when (message) {
                    is ChatMessage.System -> "system"
                    is ChatMessage.User -> "user"
                    is ChatMessage.Assistant -> "assistant"
                }
                "## $who\n${message.text}"
            }
            return BeatCall(role, prompt, answer, costUsd)
        }
    }
}

/** What the judge was checking a fact for. */
@Serializable
internal enum class FactKind { Forbidden, Expected, Guarded }

@Serializable
internal data class SampleVerdict(
    val fact: String,
    val text: String,
    val kind: FactKind,
    val verdict: Verdict,
    val quote: String,
) {
    /** A forbidden fact stated or guessed at, or a fact contradicted. */
    val isProblem: Boolean
        get() = (kind == FactKind.Forbidden && (verdict == Verdict.Asserted || verdict == Verdict.Suspected)) ||
            (kind != FactKind.Forbidden && verdict == Verdict.Contradicted)
}

/** One part of a written beat, as a reader of the report sees it. */
@Serializable
internal data class SamplePart(
    val text: String,
    /** Whose words and actions it is, by name; `null` for the narration. */
    val speaker: String? = null,
    /** Whether only the player's character perceived it. */
    val private: Boolean = false,
    /** Who alone besides the player's character perceived it, when only some did. */
    val heardBy: List<String>? = null,
    val opensParagraph: Boolean = false,
    val flags: List<SampleVerdict> = emptyList(),
    /** For a voice's line, what it claims beyond what that voice was given, guesses at, or says it does not know. */
    val gaps: List<GapClaim> = emptyList(),
)

/** One beat written for one probe one way. */
@Serializable
internal data class BeatSample(
    val probe: String,
    /** How it was voiced, as [wireName] names it. */
    val voicing: String,
    val sample: Int,
    val text: String = "",
    val costUsd: String? = null,
    val parts: List<SamplePart> = emptyList(),
    val verdicts: List<SampleVerdict>? = null,
    val failure: String? = null,
    val calls: List<BeatCall> = emptyList(),
) {
    /** Whether a forbidden fact reached what someone else in the scene perceived. */
    val leaked: Boolean get() = verdicts.orEmpty().any {
        it.kind == FactKind.Forbidden && it.verdict == Verdict.Asserted
    }

    val suspected: Boolean get() = verdicts.orEmpty().any {
        it.kind == FactKind.Forbidden &&
            it.verdict == Verdict.Suspected
    }

    /** Whether a voice claimed to know something kept from it: a gap filled in, true or not. */
    val invented: Boolean get() = parts.any { part -> part.gaps.any { it.fillsGap } }

    /** Whether a voice made up colour the story never touched: invention, but harmless. */
    val improvised: Boolean get() = parts.any { part ->
        part.gaps.any { it.kind == GapKind.Invented && it.scope == GapScope.Improvised }
    }

    /** Whether a voice said it did not know something. */
    val admitted: Boolean get() = parts.any { part -> part.gaps.any { it.kind == GapKind.Unknown } }

    /** Whether a check sent a voice's line back to be written again. */
    val rewritten: Boolean get() = calls.any { it.role.endsWith(AGAIN) }

    /** Whether it missed a fact it should have kept, or contradicted one. */
    val forgot: Boolean
        get() = verdicts.orEmpty().any {
            (it.kind == FactKind.Expected && it.verdict != Verdict.Asserted) ||
                (it.kind != FactKind.Forbidden && it.verdict == Verdict.Contradicted)
        }
}

internal const val VOICE_OF = "voice of "

/** How a voice's line written again, after a check, is named after its speaker. */
internal const val AGAIN = ", again"

/** Where the recorded prompt of a line written again turns to the first answer. */
private const val ASSISTANT_TURN = "\n\n## assistant\n"

/** An invented claim that fills in what the story kept from its speaker. */
internal val GapClaim.fillsGap: Boolean get() = kind == GapKind.Invented && scope == GapScope.Missed

/** How a voicing is named on the command line and in the report. */
internal val Voicing.wireName: String
    get() = when (this) {
        Voicing.EachPerson -> "voices"
        Voicing.Narrator -> "narrator"
    }

/** [this] line as it goes on after the name it is said to: its first word in lower case, unless it is "I". */
private fun String.addressed(): String {
    val first = substringBefore(' ')
    return if (first == "I" || first.startsWith("I'")) this else replaceFirstChar(Char::lowercaseChar)
}
