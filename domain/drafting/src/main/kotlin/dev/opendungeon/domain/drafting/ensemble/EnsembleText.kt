package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.SecondPerson
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StorySetup

/**
 * The story as every move is written from: as the player reads it, in the second person, one beat per paragraph.
 * A line said aloud is tagged with who says it, `Skippa: "…"`, so a stretch of short moves always reads as whose; the
 * player's own action is turned to "you", as the page tells everything else. Nothing else is marked: the fewer
 * conventions a model has to learn, the more of it is left for the story.
 *
 * Ensemble mode's own rendering, apart from the single narrator's, so either can change alone.
 */
internal class EnsembleText(setup: StorySetup) {

    private val names: Map<CharacterId, String> = setup.cast.associate { it.id to nameOf(it) }

    /** [beat] as a paragraph of the story. */
    fun of(beat: Beat): String {
        val cue = beat.cue
        val text = beat.text.trim()
        val by = cue?.by
        return when {
            cue == null && beat.kind == Beat.Kind.Turn -> player(Act.of(beat.mode), text)
            cue == null -> text
            by == Actor.Player -> player(cue.act, text)
            by is Actor.Person && cue.act == Act.Say -> "${name(by)}: ${quoted(text)}"
            else -> text
        }
    }

    /** What [person] is called in the story. */
    fun name(person: Actor.Person): String = names[person.id] ?: SOMEONE

    private fun player(act: Act, text: String): String = when (act) {
        Act.Say -> "$YOU: ${quoted(text)}"
        Act.Do -> doing(text)
        Act.Think -> "$YOU think: $text"
        Act.Story, Act.Outcome -> text
    }

    /** "I open the box" as "You open the box.": the player's words turned to the second person, "You" put first. */
    private fun doing(typed: String): String {
        val said = SecondPerson.of(typed).replaceFirstChar(Char::uppercaseChar)
        val line = if (said.startsWith("$YOU ") || said.startsWith("Your ")) said else "$YOU ${lowered(said)}"
        return if (line.last().isLetterOrDigit()) "$line." else line
    }

    private fun lowered(text: String): String =
        if (text.getOrNull(1)?.isUpperCase() == true) text else text.replaceFirstChar(Char::lowercaseChar)

    companion object {
        private const val YOU = "You"
        private const val SOMEONE = "Someone"

        /** A person by name, else by their role, else plainly someone. */
        fun nameOf(person: Character): String = person.name?.trim()?.takeIf(String::isNotEmpty)
            ?: person.role?.trim()?.takeIf(String::isNotEmpty)
            ?: SOMEONE

        /** [text] inside one pair of double quotes, whether the model wrote them or not. */
        fun quoted(text: String): String = "\"${unquoted(text)}\""

        /** [text] without the quotes wrapped around it. */
        fun unquoted(text: String): String = text.trim().trim('"', '“', '”').trim()
    }
}
