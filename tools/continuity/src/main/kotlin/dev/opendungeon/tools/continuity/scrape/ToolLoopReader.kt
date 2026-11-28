package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.ToolCall
import dev.opendungeon.domain.generation.ToolGenerator
import dev.opendungeon.domain.generation.ToolMessage
import dev.opendungeon.domain.generation.ToolParameter
import dev.opendungeon.domain.generation.ToolParameterType
import dev.opendungeon.domain.generation.ToolReply
import dev.opendungeon.domain.generation.ToolRequest
import dev.opendungeon.domain.generation.ToolSpec
import dev.opendungeon.domain.generation.Usage
import dev.opendungeon.tools.continuity.model.ModelChoice
import dev.opendungeon.tools.continuity.scenario.CastId
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * A scraper that reports a turn by calling tools, the way an agent keeps the game's ledger: it is shown only
 * the few facts bearing most on the turn, looks up the rest with `find_facts`, and is told at once when a call
 * does not hold up, so it can correct it in the next round. Each round resends the conversation, so the turn
 * costs more than one call, but no request carries more than [shown] facts plus what the scraper looked up.
 */
internal class ToolLoopReader(
    private val generator: ToolGenerator,
    private val model: ModelChoice,
    private val shown: Int = DEFAULT_SHOWN,
    private val rounds: Int = DEFAULT_ROUNDS,
) : TurnReader {

    init {
        require(shown >= 0) { "Show at least no facts, not $shown" }
        require(rounds >= 1) { "Allow at least one round, not $rounds" }
    }

    override val suffix: String = "@scrape-tools"

    override suspend fun read(input: ReadInput): ReadOutput {
        val facts = LedgerSlice.bearingOn(input, shown)
        val conversation = mutableListOf<ToolMessage>(
            ToolMessage.Chat(ChatMessage.System(SYSTEM)),
            ToolMessage.Chat(ChatMessage.User(ScrapePrompts.turn(input, facts, lookUp = LOOK_UP))),
        )
        val session = Session(input)
        val meter = Meter()
        var failure: GenerationError? = null
        while (meter.requests < rounds && !session.finished && failure == null) {
            meter.send(conversation.sumOf { it.size() })
            when (val next = generator.next(ToolRequest(model.model, conversation.toList(), TOOLS, model.tuning))) {
                is Outcome.Failure -> failure = next.error
                is Outcome.Success -> {
                    val reply = next.value
                    meter.use(reply.usage)
                    conversation += session.answer(reply)
                }
            }
        }
        if (!session.finished && failure == null) session.calls += "(stopped after $rounds rounds)"
        val reading: Outcome<TurnReading, GenerationError> =
            failure?.let { Outcome.Failure(it) } ?: Outcome.Success(session.reading())
        return ReadOutput(
            reading,
            meter.requests,
            meter.largest,
            meter.sent,
            facts.size,
            meter.usage,
            session.calls.toList(),
        )
    }

    /** What a loop sent and what it cost. */
    private class Meter {
        var requests = 0
            private set
        var largest = 0
            private set
        var sent = 0
            private set
        var usage: Usage? = null
            private set

        fun send(characters: Int) {
            requests++
            largest = maxOf(largest, characters)
            sent += characters
        }

        fun use(reported: Usage?) {
            usage = usage plus reported
        }
    }

    /** One turn's tool calls, gathered into the [TurnReading] they add up to. */
    private class Session(private val input: ReadInput) {
        private val cast = input.scenario.cast.mapTo(HashSet()) { it.id.value }
        private var time: String? = null
        private var present: List<String>? = null
        private val thoughts = mutableListOf<String>()
        private val asides = mutableListOf<AsideReading>()
        private val records = mutableListOf<RecordReading>()
        private val tells = mutableListOf<TellReading>()
        val calls = mutableListOf<String>()
        var finished = false
            private set

        /**
         * Runs the calls [reply] asks for and returns what goes into the conversation: the reply and the calls'
         * results. A reply that calls nothing, or was cut off, ends the turn.
         */
        fun answer(reply: ToolReply): List<ToolMessage> {
            if (reply.calls.isEmpty()) {
                finished = true
                return emptyList()
            }
            val results = reply.calls.map { call -> ToolMessage.Result(call.id, call.tool, run(call)) }
            if (reply.cutOff) finished = true
            return listOf(ToolMessage.Calls(reply.text, reply.calls)) + results
        }

        /** Runs [call] and answers what the model reads back: what it did, or why it did not. */
        fun run(call: ToolCall): String {
            calls += "${call.tool}(${call.arguments})"
            val args = try {
                Json.parseToJsonElement(call.arguments.ifBlank { "{}" }).jsonObject
            } catch (e: SerializationException) {
                return "Error: the arguments are not a JSON object (${e.message})."
            } catch (e: IllegalArgumentException) {
                return "Error: the arguments are not a JSON object (${e.message})."
            }
            return when (call.tool) {
                FIND -> find(args)
                SCENE -> scene(args)
                THOUGHT -> thought(args)
                ASIDE -> aside(args)
                RECORD -> record(args)
                TELL -> tell(args)
                DONE -> "Done.".also { finished = true }
                else -> "Error: there is no tool called ${call.tool}."
            }
        }

        fun reading(): TurnReading = TurnReading(
            time = time.orEmpty(),
            // A scraper that never set the scene leaves it as the last turn left it.
            present = present ?: input.scene?.present.orEmpty().map { it.value },
            thoughts = thoughts,
            asides = asides,
            record = records,
            tell = tells,
        )

        private fun find(args: JsonObject): String {
            val about = args.strings("about").mapTo(HashSet(), ::CastId)
            val words = args.strings("words").flatMap { it.split(' ') }
            val found = LedgerSlice.search(input.ledger, input.scenario, about, words, FOUND)
            if (found.isEmpty()) return "No fact that still holds matches."
            return found.joinToString(separator = "\n") { ScrapePrompts.line(it, input.scenario) }
        }

        private fun scene(args: JsonObject): String {
            val ids = args.strings("present")
            unknown(ids)?.let { return it }
            time = args.text("time")?.trim()?.ifEmpty { null }
            present = ids
            return "Scene set."
        }

        private fun thought(args: JsonObject): String {
            val text = args.text("text").orEmpty()
            if (TextMatch.locate(input.player.orEmpty(), text) == null) {
                return "Error: those words are not in the player's line. Copy them character for character."
            }
            thoughts += text
            return "Marked as a thought."
        }

        private fun aside(args: JsonObject): String {
            val numbers = args.integers("sentences")
            val who = args.strings("perceived_by")
            val count = Sentences(input.narration).count
            val outside = numbers.filterNot { it in 1..count }
            val problem = when {
                numbers.isEmpty() -> "Error: name the aside's sentences by number."
                outside.isNotEmpty() -> "Error: the story has sentences 1 to $count, not ${outside.joinToString()}."
                else -> unknown(who)
            }
            if (problem != null) return problem
            asides += AsideReading(numbers, who)
            return "Marked as an aside."
        }

        private fun record(args: JsonObject): String {
            val text = args.text("text")?.trim().orEmpty()
            val who = args.strings("known_by")
            val replaces = args.text("replaces")?.trim()?.removeSurrounding("[", "]").orEmpty()
            val problem = when {
                text.isEmpty() -> "Error: a fact needs its text."
                else -> unknown(who) ?: replacementProblem(replaces)
            }
            if (problem != null) return problem
            val key = "n${records.size + 1}"
            records += RecordReading(key, text, args.flag("public") == true, who, replaces)
            return "Recorded as $key."
        }

        /** Why [replaces] cannot be replaced, or `null` when it can, or names nothing. */
        private fun replacementProblem(replaces: String): String? = when {
            replaces.isEmpty() -> null
            input.ledger.current.none { it.id.value == replaces } ->
                "Error: no fact that still holds has the id $replaces. Look it up with $FIND, or leave replaces empty."
            records.any { it.replaces == replaces } -> "Error: $replaces is already replaced this turn."
            else -> null
        }

        private fun tell(args: JsonObject): String {
            val fact = args.text("fact")?.trim()?.removeSurrounding("[", "]").orEmpty()
            val who = args.strings("to")
            unknown(who)?.let { return it }
            val known = records.any { it.key == fact } || input.ledger.entries.any { it.id.value == fact }
            if (!known) return "Error: there is no fact $fact. Look it up with $FIND."
            tells += TellReading(fact, who)
            return "Noted."
        }

        /** An error naming the ids in [ids] that are not cast ids, or `null` when all are. */
        private fun unknown(ids: List<String>): String? {
            val wrong = ids.filterNot { it in cast || it == input.scenario.protagonist.id.value }
            return wrong.takeIf { it.isNotEmpty() }
                ?.let {
                    "Error: no one has the id ${it.joinToString()}. The cast's ids are ${cast.sorted().joinToString()}."
                }
        }
    }

    private companion object {
        const val DEFAULT_SHOWN = 12
        const val DEFAULT_ROUNDS = 8
        const val FOUND = 12

        const val FIND = "find_facts"
        const val SCENE = "set_scene"
        const val THOUGHT = "mark_thought"
        const val ASIDE = "mark_aside"
        const val RECORD = "record_fact"
        const val TELL = "tell_fact"
        const val DONE = "done"

        const val LOOK_UP = "Only some of the ledger is shown. Look up anything else with $FIND before you record " +
            "something it may already hold, or replace a fact you were not shown."

        val SYSTEM: String = ScrapePrompts.RULES + "\n\n" +
            """
            Report the turn by calling tools, several at once where you can: $SCENE once, then $THOUGHT, $ASIDE, $RECORD and $TELL for each thing the turn holds, and $DONE when you have reported everything. Each tool answers at once; when it reports an error, correct the call.
            """.trimIndent()

        private val ids = ToolParameterType.ListOf(ToolParameterType.Text)

        val TOOLS: List<ToolSpec> = listOf(
            ToolSpec(
                FIND,
                "Finds ledger facts that still hold, about some of the cast or containing some words.",
                listOf(
                    ToolParameter("about", "Cast ids the facts are about or known to", ids, required = false),
                    ToolParameter("words", "Words the facts contain", ids, required = false),
                ),
            ),
            ToolSpec(
                SCENE,
                "Says when this turn happens and who is in the scene besides the player's character.",
                listOf(
                    ToolParameter("time", "When the turn happens, as the story puts it", ToolParameterType.Text),
                    ToolParameter("present", "Cast ids in the scene", ids),
                ),
            ),
            ToolSpec(
                THOUGHT,
                "Marks part of the player's line as a private thought.",
                listOf(
                    ToolParameter("text", "The words, copied exactly from the player's line", ToolParameterType.Text),
                ),
            ),
            ToolSpec(
                ASIDE,
                "Marks part of the story that not everyone present perceived.",
                listOf(
                    ToolParameter(
                        "sentences",
                        "The numbers of the story's sentences that make it up",
                        ToolParameterType.ListOf(ToolParameterType.Integer),
                    ),
                    ToolParameter("perceived_by", "Cast ids who perceived it; empty for no one", ids),
                ),
            ),
            ToolSpec(
                RECORD,
                "Records a new fact. Answers the fact's key, for tell_fact.",
                listOf(
                    ToolParameter("text", "One plain claim, standing on its own", ToolParameterType.Text),
                    ToolParameter("known_by", "Cast ids who learned it as it happened", ids),
                    ToolParameter("public", "Whether everyone in the setting knows it", ToolParameterType.Flag),
                    ToolParameter(
                        "replaces",
                        "The id of the fact this one makes no longer true; leave out for most facts",
                        ToolParameterType.Text,
                        required = false,
                    ),
                ),
            ),
            ToolSpec(
                TELL,
                "Records that some of the cast learn a fact this turn without it being new.",
                listOf(
                    ToolParameter(
                        "fact",
                        "A ledger fact's id, or the key of a fact recorded this turn",
                        ToolParameterType.Text,
                    ),
                    ToolParameter("to", "Cast ids who learn it", ids),
                ),
            ),
            ToolSpec(DONE, "Ends the turn's report.", emptyList()),
        )
    }
}

private fun ToolMessage.size(): Int = when (this) {
    is ToolMessage.Chat -> message.text.length
    is ToolMessage.Calls -> text.length + calls.sumOf { it.tool.length + it.arguments.length }
    is ToolMessage.Result -> content.length
}

private infix fun Usage?.plus(other: Usage?): Usage? = when {
    this == null -> other
    other == null -> this
    else -> Usage(
        promptTokens = promptTokens + other.promptTokens,
        completionTokens = completionTokens + other.completionTokens,
        reasoningTokens = listOfNotNull(reasoningTokens, other.reasoningTokens).takeIf { it.isNotEmpty() }?.sum(),
        cost = cost?.let { mine -> other.cost?.let(mine::add) },
    )
}

private fun JsonObject.text(name: String): String? = (get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.flag(name: String): Boolean? = (get(name) as? JsonPrimitive)?.booleanOrNull

/** A list of whole numbers, also taken from a lone number or from numbers written as text. */
private fun JsonObject.integers(name: String): List<Int> = when (val value: JsonElement? = get(name)) {
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.toIntOrNull() }
    is JsonPrimitive -> listOfNotNull(value.content.trim().toIntOrNull())
    else -> emptyList()
}

/** A list of strings, also taken from a lone string, the way models sometimes send one. */
private fun JsonObject.strings(name: String): List<String> = when (val value: JsonElement? = get(name)) {
    is JsonArray -> value.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim() }
    is JsonPrimitive -> listOfNotNull(value.takeIf { it.isString }?.content?.trim()?.ifEmpty { null })
    else -> emptyList()
}.filter { it.isNotEmpty() }
