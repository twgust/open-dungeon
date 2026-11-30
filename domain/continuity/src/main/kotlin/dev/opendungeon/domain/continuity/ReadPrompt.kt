package dev.opendungeon.domain.continuity

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.Entry
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode

/**
 * The instructions and the ask for reading one beat. The prompt has a fixed shape whatever the story's length:
 * the setup, the people with what is true of them now, at most a slice of the ledger, the last scene and the
 * beat itself. Secrets are in the ledger like any fact: reading needs to know them to know who learns them.
 */
internal object ReadPrompt {

    fun messages(frame: ReadingFrame): List<ChatMessage> =
        listOf(ChatMessage.System(SYSTEM), ChatMessage.User(ask(frame)))

    private fun ask(frame: ReadingFrame): String = buildString {
        val setup = frame.story.setup
        append("The story's setup:")
        setup.premise?.let { append("\nPremise: ").append(it.text) }
        setup.setting?.let { append("\nSetting: ").append(it.text) }
        append("\n\n\"You\" (you) is the player's character")
        setup.protagonist?.let { append(", ").append(person(it, frame)) }
        append(".")
        append("\n\nThe cast, by handle:")
        if (frame.cast.isEmpty()) append("\n(no one)")
        frame.cast.forEach { (handle, character) ->
            append("\n- ").append(handle).append(": ").append(person(character, frame))
        }

        lore(frame)

        append("\n\nThe ledger, by handle")
        if (frame.shown.size < frame.holding) append(", the facts that still hold which bear most on this beat")
        append(":")
        if (frame.shown.isEmpty()) append("\n(nothing yet)")
        frame.shown.forEach { (handle, entry) ->
            append("\n- [").append(handle).append("] ").append(line(entry, frame))
        }

        append("\n\nThe last scene: ")
        val last = frame.lastScene
        if (last == null) {
            append("none, this is the opening.")
        } else {
            append(last.time?.label ?: "time unknown").append("; present besides you: ")
            append(names(frame.ledger.present(last).mapNotNull(frame::handle), frame)).append(".")
        }

        beat(frame)
    }

    /** The beat being read: the player's turn with its mark, then the story, part by part when it was told so. */
    private fun StringBuilder.beat(frame: ReadingFrame) {
        append("\n\nBeat ").append(frame.number).append(", the beat to read:")
        frame.turn?.let { turn ->
            val whispered = turn.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only
            val mark = if (whispered != null &&
                turn.mode != TurnMode.Think
            ) {
                whisperMark(whispered, frame)
            } else {
                turnMark(turn.mode)
            }
            append('\n').append(mark).append('\n').append(turn.text)
        }
        val telling = frame.telling
        if (telling == null) {
            append("\n[Story]\n").append(frame.narration)
        } else {
            append("\n[Story, told part by part]")
            telling.parts.forEach { append('\n').append(partMark(it, frame)).append(it.text) }
        }
    }

    /** What a part of a beat told part by part is: who alone perceived it, or whose words and actions it is. */
    private fun partMark(part: Told, frame: ReadingFrame): String {
        val by = when (val speaker = part.speaker) {
            is Speaker.Person -> frame.handle(speaker.id)?.let { "${names(listOf(it), frame)} speaks and acts" }
            is Speaker.Unnamed -> "${speaker.name}, not in the cast, speaks and acts"
            null -> null
        }
        val only = (part.heardBy as? Hearers.Only)?.let { hearers ->
            val others = hearers.people.mapNotNull(frame::handle).filter { it != ReadingFrame.YOU }
            if (others.isEmpty()) "only you perceive this" else "only you and ${names(others, frame)} perceive this"
        }
        val marks = listOfNotNull(by, only)
        return if (marks.isEmpty()) "" else marks.joinToString("; ", prefix = "[", postfix = "] ")
    }

    private fun whisperMark(hearers: Hearers.Only, frame: ReadingFrame): String {
        val to = hearers.people.mapNotNull(frame::handle).filter { it != ReadingFrame.YOU }
        return "[The player's turn: what you say, heard only by ${names(to, frame)}]"
    }

    /** The story's lore cards by handle, as the player wrote them; left out while it keeps none. */
    private fun StringBuilder.lore(frame: ReadingFrame) {
        if (frame.lore.isEmpty()) return
        append("\n\nPlaces, things and lore, by handle:")
        frame.lore.forEach { (handle, card) ->
            append("\n- ").append(handle).append(": ").append(card.name)
            append(" (").append(card.kind.word).append(')')
            card.description?.let { append(": ").append(it) }
        }
    }

    /** What a turn is, by how the player meant it: a thought is perceived by you alone, own words are story. */
    private fun turnMark(mode: TurnMode): String = when (mode) {
        TurnMode.Do -> "[The player's turn: what you do]"
        TurnMode.Say -> "[The player's turn: what you say aloud]"
        TurnMode.Think -> "[The player's turn: what you think; nobody else perceives it]"
        TurnMode.Story -> "[The player's own words for the story, part of the beat to read]"
    }

    /** "Helga Berg, the neighbour; Age: seventy; Where: the bakery", as the ledger has them before the beat. */
    private fun person(character: Character, frame: ReadingFrame): String = buildList {
        listOfNotNull(character.name, character.role).joinToString(", ").takeIf(String::isNotEmpty)?.let(::add)
        frame.properties(character.id).forEach { add("${it.fact.property}: ${it.fact.text}") }
    }.joinToString("; ").ifEmpty { "unnamed" }

    /** A fact as the reader sees it: since when, who knows it, and the claim. */
    private fun line(entry: Entry, frame: ReadingFrame): String {
        val since = entry.since.time?.label ?: if (entry.since == frame.ledger.start) "the start" else "earlier"
        val who = when (entry.fact.audience) {
            Audience.Public -> "public"
            Audience.Visible, Audience.Private -> {
                val knowers = frame.ledger.knowers(entry.id)
                    .filter { it.at <= frame.before }
                    .mapNotNull { frame.handle(it.who) }
                    .distinct()
                // A belief is passed on like a fact, but the story must never be read as making it so.
                (if (entry.fact.untrue) "untrue, believed by " else "known by ") + names(knowers, frame)
            }
        }
        val concerns = entry.fact.concerns.mapNotNull(frame::handle).sorted()
        val about = if (concerns.isEmpty()) "" else "; concerns " + concerns.joinToString()
        return "(since $since; $who$about) ${entry.fact.text}"
    }

    private val LoreKind.word: String
        get() = when (this) {
            LoreKind.Place -> "a place"
            LoreKind.Thing -> "a thing"
            LoreKind.Group -> "a group"
            LoreKind.Lore -> "lore"
        }

    private fun names(handles: List<String>, frame: ReadingFrame): String = handles.joinToString { handle ->
        if (handle == ReadingFrame.YOU) "you" else "${frame.cast[handle]?.name ?: handle} ($handle)"
    }.ifEmpty { "no one" }

    private val SYSTEM =
        """
        You keep the ledger of an interactive story: the facts that matter later, who knows each one, and since when. The story is told to the player in the second person; "you" is the player's character, who perceives everything told to the player.
        After each beat you read that beat alone, with the ledger as it stands, and say what it changed. Report only what the beat says or makes unmistakable, never guesses. People are named by their handles: you, c1, c2 and so on, everywhere but in a fact's text, which is read by the story's writers and uses people's names and the names of places and things, never a handle.
        Nobody has to be human: a person may be a starship's mind, a galactic emperor or a talking cat.
        The beat comes after the player's turn it answers. What you say aloud is heard by those present; what you think is perceived by you alone, and never makes a fact anyone else knows. Words the player wrote for the story itself are part of the beat: read them as you read the story.
        A beat told part by part marks its parts that only some perceived, and whose words and actions a part is. Those marks are certain: a part only you perceive is known by no one else, a part only some perceive is known by them alone, and whoever speaks or acts in a part was there and knows what they said and did.

        - time: when this beat happens, in the story's own words ("Thursday evening"). Keep the last scene's time when the story moves on without saying.
        - newcomers: anyone who comes into the story this beat and is not in the cast, if they matter beyond a passing mention: someone who speaks, acts, is named, or will plausibly be met again. Give each a handle, new1 onward, and use it wherever this answer names them. Someone the cast already has is named by their handle, never added again. A crowd, a passer-by or a voice in the dark is not a newcomer.
        - present: the cast in the scene this beat, besides you, newcomers included: who could see and hear what happened openly. Start from the last scene; people arrive and leave.
        - record: each new fact worth remembering: events, plans, promises, secrets, who someone is, where something is, how someone has changed. One plain claim each, standing on its own, with names, not pronouns. Leave out what the ledger already holds and passing detail; a quiet beat may record nothing.
          - property: when the fact is something true of someone that can change, such as their age, body, looks, where they are or what they carry, give it a short label and only the new value as its text ("Hair": "short and dyed blue"), with about naming whose it is. Use the label the cast list already shows for the same thing, so the new value takes the old one's place.
          - visible: true for what anyone who sees them can tell, such as looks, clothes or a wound.
          - involved: everyone who did it, said it, planned it, decided it or went through it knowingly, wherever they were. They know it whether or not they were in the scene: whoever made a plan knows the plan, whoever stayed home knows they stayed home.
          - knownBy: who else surely perceived it as it happened. Those present perceived what was said and done openly; a thought or something done unseen is known by no one else; a whisper only by those who heard it.
          - unsureOf: who may have perceived it when the story leaves it unclear, such as someone in the next room. They are checked by the player, so use it rather than guess either way.
          - public: true for what everyone in the setting knows, whether or not they were there: something done before a crowd, such as a death in a full tavern; news that spreads; a fact of the setting anyone would know.
          - concerns: the places, things and lore it is about, by their handles l1 onward, whatever else it is about: the mill that burned, who holds the ring now. Empty for a fact about none of them, and for a property, which is someone's.
          - replaces: only when this fact makes a ledger fact no longer true, the two being states of the same thing, such as whether a plan still stands. Most facts replace nothing.
        - tell: when someone learns a ledger fact this beat because they were told, shown, overheard it or worked it out: its handle, who learned it, who told them, and whether it is unclear that they took it in.
        """.trimIndent()
}
