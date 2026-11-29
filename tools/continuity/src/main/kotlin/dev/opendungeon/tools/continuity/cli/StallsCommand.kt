package dev.opendungeon.tools.continuity.cli

import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.double
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import dev.opendungeon.domain.drafting.Voicing
import dev.opendungeon.tools.continuity.beats.wireName
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.stall.StallPlan
import dev.opendungeon.tools.continuity.stall.StallReport
import dev.opendungeon.tools.continuity.stall.StallScene
import kotlinx.serialization.SerializationException
import java.nio.file.Files
import java.time.Instant
import kotlin.io.path.Path
import kotlin.io.path.exists

/** Plays scenes built to stall through the app's writer, with a simulated player, and reports each beat's momentum. */
internal class StallsCommand : SuspendingCliktCommand(name = "stalls") {

    override fun help(context: Context): String =
        "Play scenes seeded up to a moment of pressure the way play writes them, beat by beat, while a simulated " +
            "player types the turns, --samples times for each --voicing. A judge says of each beat whether it " +
            "moved the story on, held the pressure or backed off, and where it decided what you do. Writes " +
            "stalls.md, every rollout part by part with suspect lines marked, and stalls.json. With no scene " +
            "given, plays every bundled one: ${StallScene.BUNDLED.joinToString()}."

    private val scenes by argument(help = "Scene files, or names of bundled scenes").multiple()
    private val voicings by option("--voicing", help = "voices or narrator; repeat for both, the default")
        .choice(Voicing.entries.associateBy { it.wireName })
        .multiple()
    private val samples by option("--samples", help = "Rollouts per scene and voicing")
        .int().restrictTo(min = 1).default(DEFAULT_SAMPLES)
    private val rounds by option("--rounds", help = "Turns per rollout; each scene's own when left out")
        .int().restrictTo(min = 1)
    private val playerModel by option(
        "--player-model",
        help = "OpenRouter id of the simulated player; the model under test when left out",
    )
    private val temperature by option(
        "--temperature",
        help = "Temperature for the model under test; the provider's own when left out",
    ).double().restrictTo(0.0..2.0)
    private val label by option("--label", help = "What this run tests, shown at the top of the report")
    private val out by option("--out", help = "Directory for the report").path(canBeFile = false)
    private val models by ModelOptions()

    override suspend fun run() {
        val loaded = scenes.ifEmpty { StallScene.BUNDLED }.map(::scene).map { scene ->
            rounds?.let { scene.copy(rounds = it) } ?: scene
        }
        val graph = harness(models)
        val player = playerModel ?: models.model
        val resolved = resolve(graph, models.model, models.judgeModelId, player)
        val plan = StallPlan(
            scenes = loaded,
            voicings = voicings.ifEmpty { Voicing.entries }.distinct(),
            subject = ModelChoice.subject(resolved.getValue(models.model), models.reasoning, temperature),
            player = ModelChoice.subject(resolved.getValue(player), models.reasoning, temperature = null),
            judge = ModelChoice.judge(resolved.getValue(models.judgeModelId)),
            samples = samples,
            concurrency = models.concurrency,
        )
        echo(
            "${loaded.joinToString { it.id }}: ${plan.voicings.joinToString { it.wireName }} × $samples " +
                "sample(s) on " +
                "${models.model}, played by $player, judged by ${models.judgeModelId}.",
        )
        var reported = 0
        val rollouts = graph.stalls.run(plan) { finished, total ->
            if (finished * PROGRESS_STEPS / total > reported) {
                reported = finished * PROGRESS_STEPS / total
                echo("Rollouts: $finished/$total")
            }
        }
        rollouts.filter { it.failure != null }.forEach {
            echo("${it.scene}, ${it.voicing}, sample ${it.sample}: ${it.failure}")
        }
        val directory = out ?: OutputRoot.resolve("stalls-${timestamp()}")
        val header = StallReport.Header(models.model, player, models.judgeModelId, Instant.now().toString(), label)
        echo("Report written to ${StallReport.write(loaded, header, rollouts, directory)}")
    }

    /** The scene at [source]: a path to a JSON file, or the name of one bundled with the harness. */
    private fun scene(source: String): StallScene {
        val path = Path(source)
        return try {
            if (path.exists()) {
                StallScene.decode(Files.readString(path))
            } else {
                StallScene.bundled(source)
                    ?: fail(
                        "No file '$source', and no bundled scene of that name. " +
                            "Bundled: ${StallScene.BUNDLED.joinToString()}",
                    )
            }
        } catch (e: SerializationException) {
            fail("'$source' is not a scene: ${e.message}")
        } catch (e: IllegalArgumentException) {
            fail("'$source' breaks a rule: ${e.message}")
        }
    }

    private companion object {
        const val DEFAULT_SAMPLES = 2

        /** Progress is printed at every tenth of the way. */
        const val PROGRESS_STEPS = 10
    }
}
