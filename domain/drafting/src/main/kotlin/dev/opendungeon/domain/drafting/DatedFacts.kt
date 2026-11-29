package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.Memory
import dev.opendungeon.domain.context.When
import dev.opendungeon.domain.story.CharacterId

/** Facts as every story prompt lists them: each dated, since when it holds or from when until when it held. */
internal object DatedFacts {

    /** "- (since Sunday noon; everyone knows) The fair opened", or "Saga — Age: seventeen" for a property. */
    fun line(memory: Memory, names: Map<CharacterId, String>): String = buildString {
        val span = memory.until?.let { "from ${label(memory.since)} until ${label(it)}, no longer true" }
            ?: "since ${label(memory.since)}"
        val mark = if (memory.public) "; everyone knows" else ""
        append("- (").append(span).append(mark).append(") ")
        val property = memory.property
        if (property == null) {
            append(memory.text)
        } else {
            append(memory.about.mapNotNull(names::get).joinToString(" and ").ifEmpty { SOMEONE })
            append(" — ").append(property).append(": ").append(memory.text)
        }
    }

    /** "Sunday noon", as the story put it, else how far back it was. */
    fun label(at: When): String = when (at) {
        When.Start -> "the start"
        is When.At -> at.time?.label ?: when (at.beatsAgo) {
            0 -> "the latest beat"
            1 -> "one beat ago"
            else -> "${at.beatsAgo} beats ago"
        }
    }

    private const val SOMEONE = "someone"
}
