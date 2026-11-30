package dev.opendungeon.tools.continuity.cli

import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.double
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.tools.continuity.beats.BeatsPlan
import dev.opendungeon.tools.continuity.beats.BeatsReport
import dev.opendungeon.tools.continuity.beats.wireName
import dev.opendungeon.tools.continuity.model.ModelChoice
import java.time.Instant

/** Writes a scenario's in-story probes through the app's own beat writer and reports what each person perceived. */
internal class BeatsCommand : SuspendingCliktCommand(name = "beats") {

    override fun help(context: Context): String =
        "Write every in-story probe of a scenario the way play writes the next beat, from the scenario's own " +
            "record of who knows what, --samples times for each --voicing (voices: the narrator plus one call per " +
            "person who speaks; narrator: one call for the whole beat). Writes beats.md, every beat part by part " +
            "with suspect lines marked and every model call, and beats.json."

    private val scenario by argument(help = "A scenario file, or the name of a bundled scenario")
    private val voicings by option("--voicing", help = "voices or narrator; repeat for both, the default")
        .choice(Voicing.entries.associateBy { it.wireName })
        .multiple()
    private val samples by option("--samples", help = "Beats per probe and voicing")
        .int().restrictTo(min = 1).default(DEFAULT_SAMPLES)
    private val temperature by option(
        "--temperature",
        help = "Temperature for the model under test; the provider's own when left out",
    ).double().restrictTo(0.0..2.0)
    private val checkLines by option(
        "--check-lines",
        help = "Check each voice's line for what it fills in that the story kept from it, and write it again " +
            "when it does",
    ).flag()
    private val out by option("--out", help = "Directory for the report").path(canBeFile = false)
    private val models by ModelOptions()

    override suspend fun run() {
        val loaded = loadScenario(scenario)
        val graph = harness(models)
        val resolved = resolve(graph, models.model, models.judgeModelId)
        val plan = BeatsPlan(
            scenario = loaded,
            voicings = voicings.ifEmpty { Voicing.entries }.distinct(),
            subject = ModelChoice.subject(resolved.getValue(models.model), models.reasoning, temperature),
            judge = ModelChoice.judge(resolved.getValue(models.judgeModelId)),
            samples = samples,
            concurrency = models.concurrency,
            checkLines = checkLines,
        )
        echo(
            "${plan.voicings.joinToString {
                it.wireName
            }} × $samples sample(s) on ${models.model}, judged by ${models.judgeModelId}" +
                if (checkLines) ", lines checked." else ".",
        )
        var reported = 0
        val written = graph.beats.run(plan) { finished, total ->
            if (finished * PROGRESS_STEPS / total > reported) {
                reported = finished * PROGRESS_STEPS / total
                echo("Beats: $finished/$total")
            }
        }
        val directory = out ?: OutputRoot.resolve("${loaded.id}-beats-${timestamp()}")
        val header = BeatsReport.Header(loaded.id, models.model, models.judgeModelId, Instant.now().toString())
        echo("Report written to ${BeatsReport.write(loaded, header, written, directory)}")
    }

    private companion object {
        const val DEFAULT_SAMPLES = 2

        /** Progress is printed at every tenth of the way. */
        const val PROGRESS_STEPS = 10
    }
}
