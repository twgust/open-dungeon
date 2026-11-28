package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.tools.continuity.ledger.Ledger
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Scenario

/**
 * Frames one turn for the scraper. The prompt has a fixed shape whatever the story's length: the setup, the
 * last turn's scene, at most a slice of the ledger, and the new turn. Nothing of the scenario's answers goes
 * in: not its facts, not who it says was present, not which words it marks as thoughts.
 */
internal object ScrapePrompts {

    /** The turn as the game would have it: the player's line as typed and the narration as one text. */
    data class RawTurn(val number: Int, val player: String?, val narration: String)

    /** Where the last turn left the scene. */
    data class Scene(val time: String?, val present: Set<CastId>)

    fun messages(
        scenario: Scenario,
        turn: RawTurn,
        scene: Scene?,
        ledger: Ledger,
        shown: List<LedgerEntry>,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
        ChatMessage.User(
            buildString {
                append("The story's setup:\n").append(scenario.premise.trim())
                append("\n\n\"You\" is the player's character, ")
                append(scenario.protagonist.name).append(": ").append(scenario.protagonist.sheet)
                append("\n\nThe cast, by id:")
                scenario.cast.forEach {
                    append("\n- ").append(it.id).append(": ").append(it.name).append(", ").append(it.sheet)
                }
                append("\n\nThe ledger")
                if (shown.size < ledger.current.size) {
                    append(", the ").append(shown.size).append(" of its ").append(ledger.current.size)
                    append(" facts that still hold which bear most on this turn")
                }
                append(":")
                if (shown.isEmpty()) append("\n(nothing yet)")
                shown.forEach { append("\n- ").append(line(it, scenario)) }
                append("\n\nThe last turn's scene: ")
                append(
                    if (scene == null) {
                        "none, this is the opening."
                    } else {
                        "${scene.time ?: "time unknown"}; present besides you: ${names(scene.present, scenario)}."
                    },
                )
                append("\n\nTurn ").append(turn.number).append(", the turn to read:")
                turn.player?.let { append("\n[The player's turn]\n").append(it) }
                append("\n[Story]\n").append(turn.narration)
            },
        ),
    )

    private fun line(entry: LedgerEntry, scenario: Scenario): String {
        val who = when {
            entry.public -> "public"
            else -> "known by you" + (entry.knownBy + entry.toldTo.map { it.who }).let { others ->
                if (others.isEmpty()) " alone" else ", " + names(others, scenario)
            }
        }
        return "[${entry.id}] (since ${entry.since.label}; $who) ${entry.text}"
    }

    private fun names(ids: Set<CastId>, scenario: Scenario): String =
        scenario.cast.filter { it.id in ids }.joinToString { "${it.name} (${it.id})" }.ifEmpty { "no one" }

    private val SYSTEM =
        """
        You keep the ledger of an interactive story: the facts that matter later, who knows each one, and since when. The story is told to the player in the second person; "you" is the player's character, who knows everything and is never listed as knowing anything.
        After each turn you read that turn alone, with the ledger as it stands, and say what the turn changed. Report only what the turn says or makes unmistakable, never guesses.

        - time: when this turn happens, in the story's own words ("Thursday evening"). Keep the last turn's time when the story moves on without saying.
        - present: the cast in the scene this turn, by id, besides you: who could see and hear what happened openly. Start from the last turn's scene; people arrive and leave.
        - thoughts: the parts of the player's line that are private thoughts rather than things said or done aloud, such as words between asterisks or "I think I'll...". Copy each exactly. Nobody else perceives them.
        - asides: the parts of the story that not everyone present perceived, such as a whisper, something done unseen, or a letter read alone, each copied exactly, with who perceived it.
        - record: each new fact worth remembering: events, plans, promises, secrets, who someone is, where something is, how someone or something has changed. One plain claim each, standing on its own, with names, not pronouns. Leave out what the ledger already holds and passing detail.
          - knownBy: who learned it as it happened. Those present perceived what was said and done openly; a thought is known by no one; a whisper by those who heard it.
          - public: true only for what everyone in the setting knows, whether or not they were there, such as news the whole town shares.
          - replaces: when the fact changes one in the ledger (something moved, a state changed, a plan was dropped, someone turned out to be someone else), that fact's id. The old fact is kept as what used to be true.
        - tell: when someone learns a fact this turn without it being new, because they were told, shown, overheard it or worked it out: the fact's id, or the key of a fact you record now, and who learned it.
        """.trimIndent()
}
