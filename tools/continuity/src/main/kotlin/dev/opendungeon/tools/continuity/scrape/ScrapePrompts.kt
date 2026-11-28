package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.tools.continuity.ledger.LedgerEntry
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.Scenario

/**
 * Frames one turn for a scraper. The prompt has a fixed shape whatever the story's length: the setup, the
 * last turn's scene, at most a slice of the ledger, and the new turn. Nothing of the scenario's answers goes
 * in: not its facts, not who it says was present, not which words it marks as thoughts.
 */
internal object ScrapePrompts {

    /** The single call: everything the scraper needs, [shown] being the part of the ledger it reads. */
    fun messages(input: ReadInput, shown: List<LedgerEntry>): List<ChatMessage> =
        listOf(ChatMessage.System(SYSTEM), ChatMessage.User(turn(input, shown)))

    /**
     * The turn as the scraper reads it: the setup, [shown] of the ledger, the last scene and the new turn.
     * [lookUp] says how to find more of the ledger than [shown], for a scraper that can.
     */
    fun turn(input: ReadInput, shown: List<LedgerEntry>, lookUp: String? = null): String {
        val scenario = input.scenario
        val ledger = input.ledger
        val scene = input.scene
        return buildString {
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
            if (shown.isEmpty()) append(if (ledger.current.isEmpty()) "\n(nothing yet)" else "\n(none shown)")
            shown.forEach { append("\n- ").append(line(it, scenario)) }
            lookUp?.let { append("\n").append(it) }
            append("\n\nThe last turn's scene: ")
            append(
                if (scene == null) {
                    "none, this is the opening."
                } else {
                    "${scene.time ?: "time unknown"}; present besides you: ${names(scene.present, scenario)}."
                },
            )
            append("\n\nTurn ").append(input.number).append(", the turn to read:")
            input.player?.let { append("\n[The player's turn]\n").append(it) }
            append("\n[Story")
            input.time?.let { append(", ").append(it) }
            append(", its sentences numbered]\n").append(Sentences(input.narration).numbered())
        }
    }

    /** A ledger fact as the scraper reads it: its id, since when, who knows it, and the claim. */
    fun line(entry: LedgerEntry, scenario: Scenario): String {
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

    /** What every scraper is told, however it answers. */
    val RULES: String =
        """
        You keep the ledger of an interactive story: the facts that matter later, who knows each one, and since when. The story is told to the player in the second person; "you" is the player's character, who knows everything and is never listed as knowing anything.
        After each turn you read that turn alone, with the ledger as it stands, and say what the turn changed. Report only what the turn says or makes unmistakable, never guesses.

        - time: when this turn happens: the time given with the story, if any, else in the story's own words ("Thursday evening"). Keep the last turn's time when the story moves on without saying.
        - present: the cast in the scene this turn, by id, besides you: who could see and hear what happened openly. Start from the last turn's scene; people arrive and leave.
        - thoughts: the parts of the player's line that are private thoughts rather than things said or done aloud, such as words between asterisks or "I think I'll...". Copy each character for character. Nobody else perceives them.
        - asides: the parts of the story that not everyone present perceived, such as a whisper, something done unseen, or a letter read alone: the numbers of their sentences, and who perceived them. A sentence that tells of something only you perceived ("you alone see...", "nobody notices you...") is an aside perceived by no one else.
        - record: each new fact worth remembering: events, plans, promises, secrets, who someone is, where something is, how someone or something has changed. One plain claim each, standing on its own, with names, not pronouns. Leave out what the ledger already holds and passing detail.
          - A quiet turn may change nothing worth recording. Routine upkeep and scenery, such as mending, washing, a small purchase, counting boats, the weather or a stranger passing by, is not worth recording unless the story makes it matter.
          - What the turn shows in passing counts: a mother calling you "my boy" tells that you are a boy. A plan in a private thought is a fact known by you alone.
          - When the turn tells of something that happened earlier, such as an arrangement made last week, say when it happened.
          - knownBy: who learned it as it happened. Those present perceived what was said and done openly; a thought is known by no one; a whisper by those who heard it.
            Someone also knows what they did, agreed to or went through themselves, even when it is told in a scene they are not in: a boy who stayed home knows he stayed home; someone who made an arrangement knows it.
          - public: true only for what everyone in the setting knows, whether or not they were there, such as news the whole town shares.
          - replaces: only when this fact makes a ledger fact no longer true, the two being states of the same thing: where the mirror is now, whether you are a boy or a girl, whether a plan still stands. A fact that adds to another, follows from it or is merely about the same people replaces nothing. Most facts replace nothing, and no fact is replaced twice. The old fact is kept as what used to be true.
        - tell: when someone learns a fact this turn without it being new, because they were told, shown, overheard it or worked it out: the fact's id, or the key of a fact you record now, and who learned it.
        """.trimIndent()

    private val SYSTEM = RULES
}
