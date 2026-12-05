package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StorySetup

/**
 * The story as a move is written from: one line or paragraph per beat, each saying whose move it is, so a model
 * reading a stretch of short moves always knows who said and did what. Ensemble mode's own rendering, apart from the
 * single narrator's, so either can change alone.
 *
 * [player] is how the player's character is named: "You" for the narrator, who tells the story to the player, and
 * their name for a character, to whom "you" would be themselves.
 */
internal class EnsembleText(setup: StorySetup, private val player: Player) {

    private val names: Map<CharacterId, String> = setup.people.associate { it.id to nameOf(it) }

    /** [beat] as a line of the story. */
    fun of(beat: Beat): String {
        val cue = beat.cue
        val text = beat.text.trim()
        val by = cue?.by
        return when {
            cue == null && beat.kind == Beat.Kind.Turn -> playerMove(Act.of(beat.mode), text)
            cue == null -> text
            by == Actor.Player -> playerMove(cue.act, text)
            by is Actor.Person && cue.act == Act.Say -> "${name(by)} says, ${quoted(text)}"
            else -> text
        }
    }

    /** What [person] is called in the story. */
    fun name(person: Actor.Person): String = names[person.id] ?: SOMEONE

    /** The player's moves, as the player wrote them, in their own person, so marked rather than reworded. */
    private fun playerMove(act: Act, text: String): String = when (act) {
        Act.Say -> "${player.says} ${quoted(text)}"
        Act.Do -> "${player.does} $text"
        Act.Think -> "${player.thinks} $text"
        Act.Story, Act.Outcome -> text
    }

    /** How the player's character is named in a rendering. */
    class Player private constructor(val says: String, val does: String, val thinks: String) {
        companion object {
            /** To the narrator, who tells the story to them. */
            val You = Player(says = "You say,", does = "You, in the player's words:", thinks = "You think:")

            /** To a character, by [name]. */
            fun named(name: String) = Player(
                says = "$name says,",
                does = "$name, in the player's own words:",
                thinks = "$name thinks:",
            )
        }
    }

    companion object {
        private const val SOMEONE = "Someone"

        /** What the player's character is called to the cast: their name, else their role. */
        fun playerName(setup: StorySetup): String = setup.protagonist?.let(::nameOf)?.takeIf { it != SOMEONE }
            ?: "the player's character"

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
