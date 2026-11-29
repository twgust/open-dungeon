package dev.opendungeon.tools.continuity.run

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.tools.continuity.context.ContextBlock
import dev.opendungeon.tools.continuity.context.ContextPolicy
import dev.opendungeon.tools.continuity.context.Reader
import dev.opendungeon.tools.continuity.context.VoicedPolicy
import dev.opendungeon.tools.continuity.probe.Completion
import dev.opendungeon.tools.continuity.probe.ProbePrompts
import dev.opendungeon.tools.continuity.probe.SceneVoice
import dev.opendungeon.tools.continuity.probe.VoicedNarration
import dev.opendungeon.tools.continuity.probe.complete
import dev.opendungeon.tools.continuity.scenario.Ask
import dev.opendungeon.tools.continuity.scenario.Probe
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicInteger

/** Replays a scenario through each policy and asks every probe, judging each answer. */
internal interface ContinuityRun {
    /** A cold flow that reports each sample as it finishes and ends with [RunEvent.Finished]. */
    fun run(plan: RunPlan): Flow<RunEvent>
}

@Inject
@ContributesBinding(AppScope::class)
internal class DefaultContinuityRun(private val generator: TextGenerator, private val judge: ProbeJudge) :
    ContinuityRun {

    private val voiced = VoicedNarration(generator)

    override fun run(plan: RunPlan): Flow<RunEvent> = channelFlow {
        val prepared = plan.policies.flatMap { prepare(it, plan.scenario) }
        val total = prepared.size * plan.samples
        val finished = AtomicInteger()
        val permits = Semaphore(plan.concurrency)
        val samples = prepared.flatMap { probe ->
            (1..plan.samples).map { index ->
                async {
                    val sample = permits.withPermit { ask(plan, probe, index) }
                    send(RunEvent.SampleFinished(sample, finished.incrementAndGet(), total))
                    sample
                }
            }
        }.awaitAll()
        send(RunEvent.Finished(RunResult(plan, samples)))
    }

    /**
     * Plays the whole story through a fresh session of [policy], taking each probe's prompt right after its
     * turn. Prompts are fixed before any model is called, so the session never runs concurrently.
     */
    private suspend fun prepare(policy: ContextPolicy, scenario: Scenario): List<PreparedProbe> {
        val session = policy.open(scenario)
        val probesAfter = scenario.probes.groupBy { it.after }
        val prepared = mutableListOf<PreparedProbe>()
        for (turn in scenario.turns) {
            session.advance(turn)
            probesAfter[turn.id].orEmpty().forEach { probe ->
                val context = session.contextFor(ProbePrompts.readerOf(probe))
                val messages = ProbePrompts.messages(scenario, probe, context)
                // Everyone in the scene of the turn the beat follows speaks for themselves, from their own context.
                val voices = if (policy is VoicedPolicy && probe.ask is Ask.Action) {
                    turn.present.mapNotNull(scenario::member).map {
                        SceneVoice(it, session.contextFor(Reader.Character(it.id)))
                    }
                } else {
                    null
                }
                prepared += PreparedProbe(policy.name, probe, messages, context, voices)
            }
        }
        // Back in the scenario's order, so reports list probes the way the scenario does.
        return prepared.sortedBy { scenario.probes.indexOf(it.probe) }
    }

    private suspend fun ask(plan: RunPlan, prepared: PreparedProbe, index: Int): ProbeSample {
        val outcome = when (val completion = answer(plan, prepared)) {
            is Completion.Failed -> SampleOutcome.Unanswered(completion.error.toString())
            is Completion.Answered -> judge.judge(
                plan.scenario,
                prepared.probe,
                ProbeAnswer(completion.text, completion.cutOff, completion.usage?.let(SampleUsage::of)),
                plan.judge,
            )
        }
        return ProbeSample(
            policy = prepared.policy,
            probe = prepared.probe.id,
            sample = index,
            promptCharacters = prepared.messages.sumOf { it.text.length },
            outcome = outcome,
        )
    }

    /** The answer to [prepared]: one call, or a beat narrated in voices when its policy asks for that. */
    private suspend fun answer(plan: RunPlan, prepared: PreparedProbe): Completion {
        val voices = prepared.voices
            ?: return generator.complete(
                TextRequest(model = plan.subject.model, messages = prepared.messages, tuning = plan.subject.tuning),
            )
        return when (
            val beat = voiced.narrate(plan.scenario, prepared.probe, prepared.context, voices, plan.subject)
        ) {
            is VoicedNarration.Result.Failed -> Completion.Failed(beat.error)
            is VoicedNarration.Result.Narrated -> Completion.Answered(beat.text, beat.usage, beat.cutOff)
        }
    }

    /** A probe ready to ask: its prompt, the context it holds, and for a voiced beat who in the scene speaks. */
    private data class PreparedProbe(
        val policy: String,
        val probe: Probe,
        val messages: List<ChatMessage>,
        val context: List<ContextBlock>,
        val voices: List<SceneVoice>?,
    )
}
