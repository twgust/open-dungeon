package dev.opendungeon.tools.continuity.cli

import com.github.ajalt.clikt.command.SuspendingCliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.double
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.github.ajalt.clikt.parameters.types.restrictTo
import dev.opendungeon.core.model.ModelParameter.Known
import dev.opendungeon.tools.continuity.app.AppReaderKnowledge
import dev.opendungeon.tools.continuity.context.PolicySpec
import dev.opendungeon.tools.continuity.di.HarnessGraph
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.run.RunEvent
import dev.opendungeon.tools.continuity.run.RunPlan
import dev.opendungeon.tools.continuity.scrape.ScrapedKnowledge
import dev.opendungeon.tools.continuity.scrape.SingleCallReader
import dev.opendungeon.tools.continuity.scrape.ToolLoopReader
import dev.opendungeon.tools.continuity.scrape.TracedKnowledge

/** Replays a scenario through each policy, probes it, and writes the report. */
internal class RunCommand : SuspendingCliktCommand(name = "run") {

    override fun help(context: Context): String =
        "Replay a scenario through each --policy, ask every probe --samples times, judge the answers and " +
            "write report.md, report.json and samples.json. Policies: none, full, recent:N, chars:N, " +
            "each optionally after perceived/, perceived-raw/ or tagged/, then layers such as +common+dated, " +
            "then optionally @app, @scrape or @scrape-tools to have a model work out who knows what turn by turn " +
            "instead of reading the scenario's record; @app does it with the app's own beat reader and ledger. " +
            "Default: ${PolicySpec.Defaults.joinToString()}."

    private val scenario by argument(help = "A scenario file, or the name of a bundled scenario")
    private val policies by option("--policy", help = "A context policy to compare; repeat for several").multiple()
    private val samples by option(
        "--samples",
        help = "Answers per probe and policy",
    ).int().restrictTo(min = 1).default(DEFAULT_SAMPLES)
    private val temperature by option(
        "--temperature",
        help = "Temperature for the model under test; the provider's own when left out",
    )
        .double().restrictTo(0.0..2.0)
    private val out by option("--out", help = "Directory for the report").path(canBeFile = false)
    private val scrapeModel by option(
        "--scrape-model",
        help = "OpenRouter id of the model that scrapes @scrape policies' stories; the model under test if left out",
    )
    private val scrapeSlice by option(
        "--scrape-slice",
        help = "At most this many ledger facts go into each @scrape prompt",
    ).int().restrictTo(min = 1).default(SingleCallReader.DEFAULT_SLICE)
    private val models by ModelOptions()

    override suspend fun run() {
        val loaded = loadScenario(scenario)
        val specs = policies.ifEmpty { PolicySpec.Defaults }
        val graph = harness(models)
        val scraperId = scrapeModel ?: models.model
        val suffixes = specs.mapNotNull(PolicySpec::sourceOf).toSet()
        val resolved = if (suffixes.isEmpty()) {
            resolve(graph, models.model, models.judgeModelId)
        } else {
            resolve(graph, models.model, models.judgeModelId, scraperId)
        }
        val sources = sourcesFor(suffixes, graph, resolved[scraperId]?.let(ModelChoice::scraper))
        val chosen = specs.map { spec -> PolicySpec.parse(spec, sources).getOrElse { fail(it.message.orEmpty()) } }
        if (chosen.map { it.name }.distinct().size != chosen.size) fail("A policy is named twice")
        val plan = RunPlan(
            scenario = loaded,
            policies = chosen,
            subject = ModelChoice.subject(resolved.getValue(models.model), models.reasoning, temperature),
            judge = ModelChoice.judge(resolved.getValue(models.judgeModelId)),
            samples = samples,
            concurrency = models.concurrency,
        )
        if (sources.isNotEmpty()) {
            echo(
                "Each turn is scraped once per source (${suffixes.joinToString()}) by $scraperId.",
            )
        }
        echo(
            "${loaded.probes.size} probes × ${chosen.size} policies × $samples sample(s) on ${models.model}, judged by ${models.judgeModelId}.",
        )
        var reported = 0
        graph.run.run(plan).collect { event ->
            when (event) {
                is RunEvent.SampleFinished -> if (event.finished * PROGRESS_STEPS / event.total > reported) {
                    reported = event.finished * PROGRESS_STEPS / event.total
                    echo("Answers: ${event.finished}/${event.total}")
                }
                is RunEvent.Finished -> {
                    val directory = out ?: OutputRoot.resolve("${loaded.id}-${timestamp()}")
                    echo(ReportFiles.write(event.result, directory))
                    sources.forEach { source ->
                        val trace = source.trace(loaded) ?: return@forEach
                        val page = ReportFiles.writeTimeline(loaded, trace, source.suffix, directory)
                        echo("How the ledger built up through ${source.suffix}: $page")
                    }
                    echo("Report written to $directory")
                }
            }
        }
    }

    /** A scraped source for each suffix the policies name, all scraping with [scraper]. */
    private fun sourcesFor(suffixes: Set<String>, graph: HarnessGraph, scraper: ModelChoice?): List<TracedKnowledge> =
        suffixes.map { suffix ->
            val choice = requireNotNull(scraper) { "A scraped policy needs a scraper model" }
            val reader = when (suffix) {
                // The app's own reader and ledger, as play keeps them.
                AppReaderKnowledge.SUFFIX -> return@map AppReaderKnowledge(graph.structured, choice, graph.ids)
                SCRAPE -> SingleCallReader(graph.scraper, choice, scrapeSlice)
                SCRAPE_TOOLS -> {
                    if (Known.Tools !in choice.model.supportedParameters) {
                        fail("${choice.model.id.value} does not take tools; pick a --scrape-model that does")
                    }
                    ToolLoopReader(graph.tools, choice)
                }
                else -> fail(
                    "Unknown knowledge source '$suffix'; use ${AppReaderKnowledge.SUFFIX}, $SCRAPE or $SCRAPE_TOOLS",
                )
            }
            ScrapedKnowledge(reader)
        }

    private companion object {
        const val DEFAULT_SAMPLES = 3
        const val SCRAPE = "@scrape"
        const val SCRAPE_TOOLS = "@scrape-tools"

        /** Progress is printed at every tenth of the way. */
        const val PROGRESS_STEPS = 10
    }
}
