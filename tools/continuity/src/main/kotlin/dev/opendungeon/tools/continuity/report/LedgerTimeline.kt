package dev.opendungeon.tools.continuity.report

import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Knowledge
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scrape.ScrapeStep
import dev.opendungeon.tools.continuity.scrape.ScrapeTrace
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/**
 * How a scraped ledger built up, turn by turn, for a person to read beside the story: what the scraper was
 * shown, what it read and changed, and what the scenario's author wrote down for the same turn.
 */
internal object LedgerTimeline {

    @Serializable
    data class Json(val scenario: String, val steps: List<ScrapeStep>, val ledger: List<LedgerEntry>)

    fun json(scenario: Scenario, trace: ScrapeTrace): Json = Json(scenario.id, trace.steps, trace.ledger.entries)

    fun markdown(scenario: Scenario, trace: ScrapeTrace): String = buildString {
        val names = Names(scenario)
        val prompts = trace.steps.map { it.promptCharacters }
        append("# How the ledger built up: ").append(scenario.title).append("\n\n")
        val requests = trace.steps.sumOf { it.requests }
        append(trace.steps.size).append(" turns scraped in ").append(requests).append(" requests. ")
        val costs = trace.steps.mapNotNull { it.costUsd?.toBigDecimalOrNull() }
        if (costs.size == trace.steps.size) {
            append("They cost $").append(costs.fold(BigDecimal.ZERO, BigDecimal::add).toPlainString()).append(". ")
        }
        append("The largest request per turn ran from ").append(prompts.min()).append(" to ").append(prompts.max())
        append(" characters; the ledger ended with ").append(trace.ledger.entries.size).append(" facts, ")
        append(trace.ledger.current.size).append(" of them still holding.\n")
        append("\nUnder each turn, **Scraped** is what the scraper did and **Written by hand** is the scenario's own ")
        append("record of the same turn, to read against it.\n")
        trace.steps.forEach { step ->
            append("\n## Turn ").append(step.index + 1).append(" (").append(step.turn).append(")")
            step.time?.let { append(": ").append(it) }
            append("\n\n")
            append("Prompt ").append(step.promptCharacters).append(" characters, ")
            append(step.shown).append(" of ").append(step.held).append(" holding facts shown")
            if (step.requests > 1) {
                append(
                    "; ",
                ).append(
                    step.requests,
                ).append(" requests, ").append(step.sentCharacters).append(" characters sent in all")
            }
            append(".\n\n")
            if (step.calls.isNotEmpty()) {
                append(
                    "Tool calls: ",
                ).append(step.calls.joinToString(separator = "; ")).append("\n\n")
            }
            step.error?.let { append("**The scraper failed:** ").append(it).append("\n\n") }
            append("**Scraped**\n\n")
            scraped(step, trace, names)
            append("\n**Written by hand**\n\n")
            byHand(scenario, step, names)
        }
        append("\n## The ledger at the end\n\n")
        trace.ledger.entries.forEach { entry ->
            append("- [").append(entry.id).append("] (since ").append(entry.since.label)
            trace.ledger.endFor(null, entry)?.let { append(", until ").append(it.label) }
            append("; ").append(names.knowers(entry))
            if (entry.toldTo.isNotEmpty()) {
                append("; told ").append(entry.toldTo.joinToString { "${names.of(setOf(it.who))} (${it.at.label})" })
            }
            append(") ").append(entry.text).append("\n")
        }
    }

    private fun StringBuilder.scraped(step: ScrapeStep, trace: ScrapeTrace, names: Names) {
        append("- Present: ").append(names.of(step.present)).append("\n")
        step.thoughts.forEach { append("- Thought: \"").append(it).append("\"\n") }
        step.asides.forEach {
            append(
                "- Aside, perceived by ",
            ).append(names.of(it.perceivedBy)).append(": \"").append(it.text).append("\"\n")
        }
        step.recorded.mapNotNull(trace.ledger::entry).forEach { entry ->
            append("- Recorded [").append(entry.id).append("] ").append(entry.text)
            append(" (").append(names.knowers(entry)).append(")\n")
        }
        step.replaced.forEach {
            append("- [").append(it.new).append("] replaces [").append(it.old).append("]: ")
            append(trace.ledger.entry(it.old)?.text.orEmpty()).append("\n")
        }
        step.told.forEach { told ->
            append("- Told [").append(told.entry).append("] to ").append(names.of(told.who)).append(": ")
            append(trace.ledger.entry(told.entry)?.text.orEmpty()).append("\n")
        }
        step.rejected.forEach { append("- Not applied: ").append(it).append("\n") }
    }

    private fun StringBuilder.byHand(scenario: Scenario, step: ScrapeStep, names: Names) {
        val turn = scenario.turns[step.index]
        val knowledge = Knowledge(scenario)
        append("- Present: ").append(names.of(turn.present)).append("\n")
        turn.thoughts.forEach { append("- Thought: \"").append(it).append("\"\n") }
        turn.narration.filter { it.perceivedBy != null && it.perceivedBy != turn.present }.forEach {
            append("- Aside, perceived by ").append(names.of(it.perceivers(turn.present)))
            append(": \"").append(it.text).append("\"\n")
        }
        scenario.facts.filter { it.establishedIn == turn.id && !it.check }.forEach { fact ->
            val first = knowledge.firstKnowers(fact)
            val who = when {
                fact.public -> "public"
                first.isEmpty() -> "known by you alone"
                else -> "known by you, " + names.of(first)
            }
            append("- Fact [").append(fact.id).append("] ").append(fact.text).append(" (").append(who).append(")")
            fact.supersededBy?.let { append(", later replaced by [").append(it).append("]") }
            append("\n")
        }
        scenario.facts.forEach { fact ->
            fact.toldTo.filter { it.at == turn.id }.forEach {
                append("- Told [").append(fact.id).append("] to ").append(names.of(setOf(it.who))).append("\n")
            }
        }
    }

    private class Names(private val scenario: Scenario) {
        fun of(ids: Set<CastId>): String =
            scenario.cast.filter { it.id in ids }.joinToString { it.name }.ifEmpty { "no one else" }

        fun knowers(entry: LedgerEntry): String = when {
            entry.public -> "public"
            entry.knownBy.isEmpty() -> "known by you alone"
            else -> "known by you, " + of(entry.knownBy)
        }
    }
}
