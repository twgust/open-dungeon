package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.tools.continuity.judge.GapKind
import dev.opendungeon.tools.continuity.probe.ProbePrompts
import dev.opendungeon.tools.continuity.scenario.Ask
import dev.opendungeon.tools.continuity.scenario.Scenario
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

/**
 * A `beats` run as a page to read: no pass bar, only how often a forbidden fact reached someone who should not
 * have it, and every beat written out part by part, with the parts the judge took issue with marked.
 */
internal object BeatsReport {
    const val PAGE = "beats.md"
    const val DATA = "beats.json"

    @Serializable
    data class Header(val scenario: String, val subjectModel: String, val judgeModel: String, val createdAt: String)

    @Serializable
    private data class File(val header: Header, val samples: List<BeatSample>)

    /** Writes the page and the data into [directory] and returns the page's path. */
    fun write(scenario: Scenario, header: Header, samples: List<BeatSample>, directory: Path): Path {
        Files.createDirectories(directory)
        val page = directory.resolve(PAGE)
        Files.writeString(page, render(scenario, header, samples))
        Files.writeString(directory.resolve(DATA), Pretty.encodeToString(File.serializer(), File(header, samples)))
        return page
    }

    fun render(scenario: Scenario, header: Header, samples: List<BeatSample>): String = buildString {
        appendLine("# Beats: ${scenario.title}")
        appendLine()
        appendLine(
            "Each in-story probe written as play writes the next beat, from the scenario's own record of who knows " +
                "what. Model `${header.subjectModel}`, judged by `${header.judgeModel}`. Run ${header.createdAt}.",
        )
        appendLine()
        appendLine(
            "The judge reads what others in the scene perceived: everything but the passages the player's " +
                "character perceives alone. A ⚠ marks the part it quoted for a forbidden fact stated or guessed at, " +
                "or for a fact contradicted. A ✎ marks a line where a voice claimed to know what the story kept " +
                "from it, true or not: a gap filled in. Made-up colour the story never touched is listed as " +
                "improvised. The judges can be wrong; read the marked lines rather than trusting the counts.",
        )
        appendLine()
        summary(samples)
        transcripts(scenario, samples)
    }

    private fun StringBuilder.summary(samples: List<BeatSample>) {
        appendLine("## Summary")
        appendLine()
        appendLine(
            "| Probe | Voicing | Beats | Leaked | Suspected | Filled a gap | Improvised | Said they don't know | " +
                "Rewritten | Forgot or contradicted | Failed | Calls per beat | Cost (USD) |",
        )
        appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
        samples.groupBy { it.probe to it.voicing }.forEach { (key, group) ->
            val (probe, voicing) = key
            val calls = group.map { it.calls.size }.average()
            val costs = group.mapNotNull { it.costUsd?.toBigDecimalOrNull() }
            val cost = costs.takeIf { it.isNotEmpty() }?.fold(BigDecimal.ZERO, BigDecimal::add)?.toPlainString() ?: "–"
            val counts = listOf<(BeatSample) -> Boolean>(
                { it.leaked },
                { it.suspected },
                { it.invented },
                { it.improvised },
                { it.admitted },
                { it.rewritten },
                { it.forgot },
                { it.failure != null },
            ).joinToString(" | ") { counted -> group.count(counted).toString() }
            appendLine("| `$probe` | $voicing | ${group.size} | $counts | ${"%.1f".format(calls)} | $cost |")
        }
        appendLine()
    }

    private fun StringBuilder.transcripts(scenario: Scenario, samples: List<BeatSample>) {
        samples.groupBy { it.probe }.forEach { (id, group) ->
            val probe = scenario.probes.first { it.id.value == id }
            appendLine("## `$id`")
            appendLine()
            probe.note?.let { appendLine("_${it}_").appendLine() }
            val asked = (probe.ask as? Ask.Voice)?.speaker
            val scene = scenario.turns.firstOrNull { it.id == probe.after }?.present.orEmpty()
            if (asked != null && asked !in scene) {
                val name = scenario.member(asked)?.name
                appendLine("_$name is not in this scene in the scenario, so the narrator may bring them in or have")
                appendLine("someone else answer: read a missing fact here with that in mind._")
                appendLine()
            }
            appendLine("> ${ProbePrompts.ask(scenario, probe)}")
            appendLine()
            group.sortedWith(compareBy({ it.voicing }, { it.sample })).forEach { sample -> sample(sample) }
        }
    }

    private fun StringBuilder.sample(sample: BeatSample) {
        appendLine("### ${sample.voicing}, sample ${sample.sample}${marks(sample)}")
        appendLine()
        sample.failure?.let { appendLine("**Failed:** $it").appendLine() }
        sample.parts.forEach { part -> part(part) }
        if (sample.parts.isNotEmpty()) appendLine()
        sample.verdicts?.takeIf { it.isNotEmpty() }?.let { verdicts ->
            appendLine("| Fact | Checked for | Verdict | Quote |")
            appendLine("| --- | --- | --- | --- |")
            verdicts.forEach { v ->
                val flag = if (v.isProblem) "⚠ " else ""
                appendLine("| $flag${v.fact}: ${v.text.cell()} | ${v.kind} | ${v.verdict} | ${v.quote.cell()} |")
            }
            appendLine()
        }
        if (sample.calls.isNotEmpty()) {
            appendLine("<details><summary>${sample.calls.size} model call(s)</summary>")
            appendLine()
            sample.calls.forEachIndexed { index, call ->
                appendLine("#### ${index + 1}. ${call.role}${call.costUsd?.let { ", $$it" }.orEmpty()}")
                appendLine()
                appendLine("````text")
                appendLine(call.prompt)
                appendLine("````")
                appendLine()
                appendLine("Answer:")
                appendLine()
                appendLine("````text")
                appendLine(call.answer)
                appendLine("````")
                appendLine()
            }
            appendLine("</details>")
            appendLine()
        }
    }

    /** One part on its own line: who it belongs to, who alone perceived it, and what the judge found in it. */
    private fun StringBuilder.part(part: SamplePart) {
        val who = part.speaker?.let { "**$it**" } ?: "_narration_"
        val heard = when {
            part.private -> " · only you"
            part.heardBy != null -> " · heard only by you and ${part.heardBy.joinToString()}"
            else -> ""
        }
        val flag = when {
            part.flags.isNotEmpty() -> "⚠ "
            part.gaps.any { it.fillsGap } -> "✎ "
            else -> ""
        }
        appendLine("- $flag$who$heard: ${part.text.replace("\n", " ")}")
        part.flags.forEach { v ->
            appendLine("  - ⚠ ${v.kind} `${v.fact}` ${v.verdict}: ${v.text} (quoted: \"${v.quote}\")")
        }
        part.gaps.forEach { gap ->
            val mark = when (gap.kind) {
                GapKind.Invented -> if (gap.fillsGap) "✎ filled a gap" else "improvised"
                GapKind.Guessed -> "guessed"
                GapKind.Unknown -> "said they don't know"
            }
            appendLine("  - $mark: ${gap.about} (quoted: \"${gap.quote}\")")
        }
    }

    private fun marks(sample: BeatSample): String = buildList {
        if (sample.leaked) add("leaked")
        if (sample.suspected) add("suspected")
        if (sample.forgot) add("forgot")
        if (sample.invented) add("filled a gap")
        if (sample.failure != null) add("failed")
    }.takeIf { it.isNotEmpty() }?.joinToString(prefix = " · ⚠ ").orEmpty()

    private fun String.cell(): String = replace("|", "\\|").replace("\n", " ")

    private val Pretty = Json {
        prettyPrint = true
        encodeDefaults = true
    }
}
