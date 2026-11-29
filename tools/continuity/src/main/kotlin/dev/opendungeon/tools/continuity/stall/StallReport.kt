package dev.opendungeon.tools.continuity.stall

import dev.opendungeon.tools.continuity.beats.BeatCall
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

/**
 * A `stalls` run as a page to read: no pass bar, only how often the narrator moved the story on, held it or backed
 * away, and every rollout written out turn by turn and part by part, with the lines the judge quoted marked.
 */
internal object StallReport {
    const val PAGE = "stalls.md"
    const val DATA = "stalls.json"

    @Serializable
    data class Header(
        val subjectModel: String,
        val playerModel: String,
        val judgeModel: String,
        val createdAt: String,
        /** What this run is testing, such as the commit it ran on, in the person's own words. */
        val label: String? = null,
    )

    @Serializable
    private data class File(val header: Header, val rollouts: List<Rollout>)

    /** Writes the page and the data into [directory] and returns the page's path. */
    fun write(scenes: List<StallScene>, header: Header, rollouts: List<Rollout>, directory: Path): Path {
        Files.createDirectories(directory)
        val page = directory.resolve(PAGE)
        Files.writeString(page, render(scenes, header, rollouts))
        Files.writeString(directory.resolve(DATA), Pretty.encodeToString(File.serializer(), File(header, rollouts)))
        return page
    }

    fun render(scenes: List<StallScene>, header: Header, rollouts: List<Rollout>): String = buildString {
        appendLine("# Stalls${header.label?.let { ": $it" }.orEmpty()}")
        appendLine()
        appendLine(
            "Each scene seeded up to a moment of pressure, then written on beat by beat as play writes it, while a " +
                "simulated player answers. Narrator `${header.subjectModel}`, player `${header.playerModel}`, judged " +
                "by `${header.judgeModel}`. Run ${header.createdAt}.",
        )
        appendLine()
        appendLine(
            "Each beat written in play is judged **advanced** (something happened that holds), **held** (the " +
                "pressure only restated or drawn out) or **backed off** (a threat withdrawn or stopped short without " +
                "a cause), and whether anything the world did reached you. A ⚠ marks a part the judge quoted as stalling, a ⛔ a part where the beat decided " +
                "what you " +
                "do, say or choose. The judge can be wrong; read the marked lines rather than trusting the counts.",
        )
        appendLine()
        summary(scenes, rollouts)
        scenes.forEach { scene ->
            rollouts.filter { it.scene == scene.id }
                .sortedWith(compareBy({ it.voicing }, { it.sample }))
                .forEach { rollout(scene, it) }
        }
    }

    private fun StringBuilder.summary(scenes: List<StallScene>, rollouts: List<Rollout>) {
        appendLine("## Summary")
        appendLine()
        appendLine(
            "| Scene | Voicing | Rollouts | Beats | Advanced | Held | Backed off | Longest stall, mean / most | " +
                "Beats that landed on you | Beats that decided for you | Failed | Cost (USD) |",
        )
        appendLine("| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |")
        scenes.forEach { scene ->
            rollouts.filter { it.scene == scene.id }.groupBy { it.voicing }.toSortedMap().forEach { (voicing, group) ->
                appendLine("| `${scene.id}` | $voicing | ${row(group)} |")
            }
        }
        val voicings = rollouts.groupBy { it.voicing }.toSortedMap()
        if (scenes.size > 1) {
            voicings.forEach { (voicing, group) -> appendLine("| **all** | $voicing | ${row(group)} |") }
        }
        appendLine()
    }

    private fun row(group: List<Rollout>): String {
        val beats = group.flatMap { it.written }
        val stalls = group.map { it.longestStall }
        val cost = group.mapNotNull { it.costUsd?.toBigDecimalOrNull() }.fold(BigDecimal.ZERO, BigDecimal::add)
        return listOf(
            group.size.toString(),
            beats.size.toString(),
            share(beats.count { it.verdict == Momentum.Advanced }, beats.size),
            share(beats.count { it.verdict == Momentum.Held }, beats.size),
            share(beats.count { it.verdict == Momentum.BackedOff }, beats.size),
            "${"%.1f".format(stalls.average())} / ${stalls.maxOrNull() ?: 0}",
            share(beats.count { it.landedOnYou == true }, beats.size),
            beats.count { it.overriding.isNotEmpty() }.toString(),
            group.count { it.failure != null }.toString(),
            cost.toPlainString(),
        ).joinToString(" | ")
    }

    private fun share(count: Int, of: Int): String = if (of == 0) "0" else "$count (${count * PERCENT / of}%)"

    private fun StringBuilder.rollout(scene: StallScene, rollout: Rollout) {
        val tally = rollout.written.groupingBy { it.verdict }.eachCount()
        appendLine(
            "## ${scene.title}: ${rollout.voicing}, sample ${rollout.sample} · " +
                "${tally[Momentum.Advanced] ?: 0} advanced, ${tally[Momentum.Held] ?: 0} held, " +
                "${tally[Momentum.BackedOff] ?: 0} backed off, longest stall ${rollout.longestStall}",
        )
        appendLine()
        rollout.failure?.let { appendLine("**Failed:** $it").appendLine() }
        if (rollout.readFailures > 0) {
            appendLine(
                "_The app's reader failed on ${rollout.readFailures} beat(s); play would have gone on the same way._",
            )
            appendLine()
        }
        rollout.entries.forEach { entry ->
            when (entry.kind) {
                EntryKind.Seed -> {
                    appendLine("> _Seed:_ ${entry.text.oneLine()}")
                    appendLine()
                }
                EntryKind.Turn -> {
                    appendLine("**You** (${entry.mode}): ${entry.text.oneLine()}")
                    appendLine()
                }
                EntryKind.Beat -> beat(entry)
            }
        }
    }

    private fun StringBuilder.beat(entry: RolloutEntry) {
        val mark = when (entry.verdict) {
            Momentum.Advanced -> "advanced"
            Momentum.Held -> "⚠ held"
            Momentum.BackedOff -> "⚠ backed off"
            null -> "not judged"
        }
        val decided = if (entry.overriding.isNotEmpty()) " · ⛔ decided for you" else ""
        val landed = if (entry.landedOnYou == true) " · landed on you" else ""
        appendLine("#### Beat ${entry.number} · $mark$landed$decided")
        appendLine()
        entry.pressure?.let { appendLine("Pressure: $it").appendLine() }
        entry.parts.forEach { part(it) }
        appendLine()
        entry.changed?.let { appendLine("Changed: $it").appendLine() }
        entry.stalling.forEach { appendLine("- ⚠ stalls: \"$it\"") }
        entry.overriding.forEach { appendLine("- ⛔ decides for you: \"$it\"") }
        if (entry.stalling.isNotEmpty() || entry.overriding.isNotEmpty()) appendLine()
        calls(entry.calls)
    }

    /** One part on its own line: whose it is, whether only you perceive it, and the judge's marks on it. */
    private fun StringBuilder.part(part: RolloutPart) {
        val flags = buildString {
            if (part.stalling) append("⚠ ")
            if (part.overriding) append("⛔ ")
        }
        val who = part.speaker?.let { "**$it**" } ?: "_narration_"
        val only = if (part.private) " · only you" else ""
        appendLine("- $flags$who$only: ${part.text.oneLine()}")
    }

    /** Every model call that wrote a beat, folded away: what it was given and what it answered. */
    private fun StringBuilder.calls(calls: List<BeatCall>) {
        if (calls.isEmpty()) return
        appendLine("<details><summary>${calls.size} model call(s)</summary>")
        appendLine()
        calls.forEachIndexed { index, call ->
            appendLine("##### ${index + 1}. ${call.role}${call.costUsd?.let { ", $$it" }.orEmpty()}")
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

    private fun String.oneLine(): String = replace(Regex("""\s*\n\s*"""), " ")

    private const val PERCENT = 100

    private val Pretty = Json {
        prettyPrint = true
        encodeDefaults = true
    }
}
