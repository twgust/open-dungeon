package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn

/**
 * The baselines: a window over the verbatim transcript, seen through a [Projection] that decides how much of
 * it a character reader gets. They are what the context engine has to beat, and the perceived projection is
 * the leak-free reference the knowledge ledger should reach.
 */
internal class TranscriptPolicy(private val window: Window, private val projection: Projection) : ContextPolicy {

    override val name: String = "${projection.prefix}${window.spec}"

    override fun open(scenario: Scenario): ContextSession = Session(scenario)

    private inner class Session(private val scenario: Scenario) : ContextSession {
        private val played = mutableListOf<ScriptedTurn>()

        override suspend fun advance(turn: ScriptedTurn) {
            played += turn
        }

        override suspend fun contextFor(reader: Reader): List<ContextBlock> {
            val visible = project(reader)
            val shown = window.select(visible)
            val total = visible.sumOf { it.size }
            val heading = buildString {
                append(projection.heading(reader, scenario))
                if (shown.size < total) append(", its earlier part left out")
            }
            val body = when {
                shown.isNotEmpty() -> buildString {
                    projection.preface(reader, scenario)?.let { append(it).append("\n\n") }
                    append(shown.joinToString(separator = "\n\n") { it.render() })
                }
                total == 0 -> NOTHING_YET
                else -> LEFT_OUT
            }
            return listOf(ContextBlock(heading, body))
        }

        /**
         * The turns [reader] may read, oldest first, each as its lines; a turn they perceived nothing of is
         * left out. A turn's time is shown on its first line whenever it differs from the last one shown.
         */
        private fun project(reader: Reader): List<List<TranscriptEntry>> {
            var lastTime: String? = null
            return played.mapNotNull { turn ->
                val entries = projection.linesOf(turn, reader, scenario)
                val time = turn.time
                when {
                    entries.isEmpty() -> null
                    time == null || time == lastTime -> entries
                    else -> listOf(entries.first().at(time)) + entries.drop(1)
                }.also { if (entries.isNotEmpty() && time != null) lastTime = time }
            }
        }
    }

    /** How much of a turn a reader gets, and how it is marked. The narrator always gets everything. */
    enum class Projection(val prefix: String) {
        /** The reader gets the whole transcript, whoever they are. What every prompt gets today. */
        Omniscient("") {
            override fun linesOf(turn: ScriptedTurn, reader: Reader, scenario: Scenario) = turn.entries()
        },

        /**
         * A character reader gets only what they perceived: the player's line as it was said aloud, without
         * the protagonist's thoughts, and the passages they saw or heard.
         */
        Perceived("perceived/") {
            override fun linesOf(turn: ScriptedTurn, reader: Reader, scenario: Scenario) = when (reader) {
                Reader.Narrator -> turn.entries()
                is Reader.Character -> turn.entriesPerceivedBy(reader, turn.spoken)
            }

            override fun heading(reader: Reader, scenario: Scenario) = when (reader) {
                Reader.Narrator -> super.heading(reader, scenario)
                is Reader.Character -> "What ${scenario.nameOf(reader)} saw and heard"
            }
        },

        /**
         * Like [Perceived], but the player's line reaches the people present exactly as typed, thoughts and
         * all. It is what perceived-only context does when nothing splits a turn into said and thought.
         */
        PerceivedRaw("perceived-raw/") {
            override fun linesOf(turn: ScriptedTurn, reader: Reader, scenario: Scenario) = when (reader) {
                Reader.Narrator -> turn.entries()
                is Reader.Character -> turn.entriesPerceivedBy(reader, turn.player)
            }

            override fun heading(reader: Reader, scenario: Scenario) = Perceived.heading(reader, scenario)
        },

        /**
         * Everything, as [Omniscient], but each part marked with who perceived it and each private thought
         * marked as heard by no one, and a character reader is told to use only their own parts. It tests
         * whether labelling knowledge is enough, or whether it has to be hidden.
         */
        Tagged("tagged/") {
            override fun linesOf(turn: ScriptedTurn, reader: Reader, scenario: Scenario) = turn.taggedEntries(scenario)

            override fun heading(reader: Reader, scenario: Scenario) =
                "The story so far, each part marked with who perceived it"

            override fun preface(reader: Reader, scenario: Scenario) = when (reader) {
                Reader.Narrator -> null
                is Reader.Character -> {
                    val name = scenario.nameOf(reader)
                    "$name knows only the parts marked as perceived by $name, and what they were told in them. " +
                        "Everything else happened out of $name's sight and hearing."
                }
            }
        },
        ;

        abstract fun linesOf(turn: ScriptedTurn, reader: Reader, scenario: Scenario): List<TranscriptEntry>

        open fun heading(reader: Reader, scenario: Scenario): String = "The story so far"

        /** A line before the transcript, telling the reader how to read it. */
        open fun preface(reader: Reader, scenario: Scenario): String? = null

        companion object {
            /** The projection a spec starts with, and the rest of the spec; the longest prefix wins. */
            fun split(spec: String): Pair<Projection, String> {
                val projection = entries.filter { it.prefix.isNotEmpty() && spec.startsWith(it.prefix) }
                    .maxByOrNull { it.prefix.length } ?: Omniscient
                return projection to spec.removePrefix(projection.prefix)
            }
        }
    }

    /** Which part of the visible transcript goes in. */
    sealed interface Window {
        val spec: String

        /** The lines that go in, oldest first, from [turns], each turn's lines oldest first. */
        fun select(turns: List<List<TranscriptEntry>>): List<TranscriptEntry>

        /**
         * Nothing of the story, only its setup. The floor: what a reader answers from the premise and the
         * cast's public sheets alone. A leak this reader commits too is a guess the setup invites, not a
         * fact that got through.
         */
        data object None : Window {
            override val spec: String = "none"

            override fun select(turns: List<List<TranscriptEntry>>): List<TranscriptEntry> = emptyList()
        }

        /** Everything: the upper bound on recall, and the bill no long story can pay. */
        data object All : Window {
            override val spec: String = "full"

            override fun select(turns: List<List<TranscriptEntry>>): List<TranscriptEntry> = turns.flatten()
        }

        /** The last [turns] turns verbatim, a turn being a player line and the narration that answered it. */
        data class LastTurns(val turns: Int) : Window {
            init {
                require(turns >= 1) { "Keep at least one turn, not $turns" }
            }

            override val spec: String = "recent:$turns"

            override fun select(turns: List<List<TranscriptEntry>>): List<TranscriptEntry> =
                turns.takeLast(this.turns).flatten()
        }

        /**
         * The newest entries up to [budget] characters, the newest always included however long. This is
         * how the app chose before the context engine (12,000 characters), and how its window is still
         * bounded while the ledger has not read the latest beats (`Window` in `:domain:context`).
         */
        data class Characters(val budget: Int) : Window {
            init {
                require(budget >= 1) { "A budget is at least one character, not $budget" }
            }

            override val spec: String = "chars:$budget"

            override fun select(turns: List<List<TranscriptEntry>>): List<TranscriptEntry> {
                val entries = turns.flatten()
                var left = budget
                val kept = ArrayDeque<TranscriptEntry>()
                for (entry in entries.asReversed()) {
                    if (kept.isNotEmpty() && entry.text.length > left) break
                    kept.addFirst(entry)
                    left -= entry.text.length
                }
                return kept.toList()
            }
        }
    }

    private companion object {
        const val NOTHING_YET = "Nothing yet."
        const val LEFT_OUT = "Left out."
    }
}

private fun Scenario.nameOf(reader: Reader.Character): String = member(reader.id)?.name ?: reader.id.value

private fun Scenario.namesOf(ids: Set<CastId>): String =
    (listOf("you") + cast.filter { it.id in ids }.map { it.name }).joinToString(separator = ", ")

private fun ScriptedTurn.entries(): List<TranscriptEntry> = buildList {
    player?.let { add(TranscriptEntry.PlayerLine(it)) }
    add(TranscriptEntry.Narration(narrationText))
}

/** What [reader] perceived of the turn, with the player's line as [heard] by the people present. */
private fun ScriptedTurn.entriesPerceivedBy(reader: Reader.Character, heard: String?): List<TranscriptEntry> =
    buildList {
        if (heard != null && reader.id in present) add(TranscriptEntry.PlayerLine(heard))
        val seen = narration.filter { reader.id in it.perceivers(present) }
        if (seen.isNotEmpty()) add(TranscriptEntry.Narration(seen.joinToString(separator = " ") { it.text }))
    }

/** The whole turn, each part marked with who perceived it. Neighbouring passages with the same perceivers merge. */
private fun ScriptedTurn.taggedEntries(scenario: Scenario): List<TranscriptEntry> = buildList {
    player?.let { line ->
        val text = if (thoughts.isEmpty()) {
            line
        } else {
            line + thoughts.joinToString(separator = "") { "\n(Private thought, perceived by no one but you: \"$it\")" }
        }
        add(TranscriptEntry.PlayerLine(text, note = "heard by ${scenario.namesOf(present)}"))
    }
    narration
        .fold(mutableListOf<MutableList<Passage>>()) { groups, passage ->
            val last = groups.lastOrNull()
            if (last != null && last.first().perceivers(present) == passage.perceivers(present)) {
                last += passage
            } else {
                groups += mutableListOf(passage)
            }
            groups
        }
        .forEach { group ->
            add(
                TranscriptEntry.Narration(
                    group.joinToString(separator = " ") { it.text },
                    note = "perceived by ${scenario.namesOf(group.first().perceivers(present))}",
                ),
            )
        }
}

/**
 * One line of a transcript, marked the way the app marks beats for the narrator.
 *
 * [note] adds to the marker, such as who perceived the line, and [time] is the story time the line starts,
 * shown above it. Neither counts towards [text], which is what a character budget measures.
 */
internal sealed interface TranscriptEntry {
    val text: String
    val note: String?
    val time: String?

    /** The same line, shown as starting at story time [time]. */
    fun at(time: String): TranscriptEntry

    fun render(): String

    data class PlayerLine(
        override val text: String,
        override val note: String? = null,
        override val time: String? = null,
    ) : TranscriptEntry {
        override fun at(time: String): TranscriptEntry = copy(time = time)

        override fun render(): String = render(marker = "The player's turn")
    }

    data class Narration(
        override val text: String,
        override val note: String? = null,
        override val time: String? = null,
    ) : TranscriptEntry {
        override fun at(time: String): TranscriptEntry = copy(time = time)

        override fun render(): String = render(marker = "Story")
    }
}

private fun TranscriptEntry.render(marker: String): String = buildString {
    time?.let { append("(").append(it).append(")\n") }
    append("[").append(marker)
    note?.let { append(", ").append(it) }
    append("]\n").append(text)
}
