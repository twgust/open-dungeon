package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/** What a narrator is sent to write a beat in play. */
public interface AssembleContext {
    /**
     * The request for the beat after the story's first [upTo] beats, as [ask] asks for it, of at most [budget] tokens,
     * the answer apart.
     */
    public operator fun invoke(story: Story, upTo: Int, ask: BeatAsk, budget: Int): List<ChatMessage>
}

/**
 * The request assembled as AI Dungeon assembles it. The AI instructions are the system prompt; the rest is one text:
 * the plot essentials, the story cards whose triggers were said lately, as much of the story as fits, the author's
 * note, then the last action, which the narrator carries on from.
 *
 * The parts sent every beat, the last action, author's note, plot essentials and instructions, take at most
 * [ContextRules.REQUIRED_PERCENT] of the budget; past it, the lowest of them in that order is cut at its end and those
 * after it are left out. Of what is left, the cards take up to [ContextRules.CARDS_PERCENT], and the story the rest,
 * whole actions back from the newest, never skipping one to fit an older.
 *
 * Nothing else goes in: no title, no naming notes, no direction apart from the author's note, so a story played here
 * and in AI Dungeon reads alike. What the player asks of one beat goes inside the author's note for that beat alone.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultAssembleContext : AssembleContext {

    override fun invoke(story: Story, upTo: Int, ask: BeatAsk, budget: Int): List<ChatMessage> {
        val actions = story.beats.subList(0, upTo).map(ActionText::of)
        val last = actions.last()
        val required = Required.fit(
            room = ContextRules.share(budget, ContextRules.REQUIRED_PERCENT) - ContextRules.tokens(last),
            note = authorsNote(story, ask),
            essentials = plotEssentials(story.setup),
            instructions = Narrator.instructions(story.setup.instructions),
        )
        val dynamic = (budget - ContextRules.tokens(last) - required.used).coerceAtLeast(0)
        val cards = StoryCards.section(story.setup, actions, ContextRules.share(dynamic, ContextRules.CARDS_PERCENT))
        val historyRoom = if (ContextRules.HISTORY_TAKES_SLACK) {
            dynamic - (cards?.let(ContextRules::tokens) ?: 0) - SECTION_BREAKS * SEPARATOR_TOKENS
        } else {
            ContextRules.share(dynamic, ContextRules.HISTORY_PERCENT)
        }
        val history = recentStory(actions.dropLast(1), historyRoom)
        val text = listOfNotNull(required.essentials, cards, history, required.note, last).joinToString("\n\n")
        return listOfNotNull(required.instructions?.let(ChatMessage::System), ChatMessage.User(text))
    }

    /** The story before the last action, whole actions back from the newest while they fit [room], oldest first. */
    private fun recentStory(older: List<String>, room: Int): String? {
        var left = room - ContextRules.tokens(RECENT_STORY)
        val kept = ArrayDeque<String>()
        for (action in older.asReversed()) {
            val cost = ContextRules.tokens(action) + SEPARATOR_TOKENS
            if (cost > left) break
            left -= cost
            kept.addFirst(action)
        }
        return kept.takeIf { it.isNotEmpty() }?.joinToString("\n\n", prefix = "$RECENT_STORY\n")
    }

    /**
     * The plot essentials as the player wrote them, then the player's character and the limits, which hold every beat
     * as the essentials do: AI Dungeon keeps the player's character there.
     */
    private fun plotEssentials(setup: StorySetup): String = listOfNotNull(
        setup.essentials.takeIf(String::isNotEmpty),
        setup.protagonist?.let(CardText::entry)?.takeIf(String::isNotEmpty)?.let { "$YOU\n$it" },
        LimitsInstructions.of(setup.limits).joinToString("\n", prefix = "$LIMITS\n") { "- $it" },
    ).joinToString("\n\n")

    /**
     * The standing note, the beat's pacing, then what the player asks of this beat alone: what it leads with, their
     * direction and why.
     */
    private fun authorsNote(story: Story, ask: BeatAsk): String = listOfNotNull(
        story.style.note,
        pacing(WordWindow.of(story.style.length).target),
        lead(ask.lead),
        ask.guide,
        (ask as? BeatAsk.Again)?.reason,
    ).joinToString(" ")

    private fun lead(lead: BeatLead): String? = when (lead) {
        BeatLead.People -> null
        BeatLead.SomethingHappens -> SOMETHING_HAPPENS
        BeatLead.DescribeScene -> DESCRIBE_SCENE
        BeatLead.TimePasses -> TIME_PASSES
    }

    /** The parts sent every beat, as they fit; `null` where one is empty or had no room. */
    private class Required(val note: String?, val essentials: String?, val instructions: String?, val used: Int) {
        companion object {
            /**
             * Each part whole while it fits [room], in order of what matters most: the author's note, the essentials,
             * the instructions. The first that does not fit is cut at its end to what is left, and the rest are left
             * out.
             */
            fun fit(room: Int, note: String, essentials: String, instructions: String): Required {
                var left = room
                var full = false

                fun place(text: String, render: (String) -> String): String? {
                    if (full || text.isEmpty()) return null
                    val whole = render(text)
                    val placed = if (ContextRules.tokens(whole) <= left) {
                        whole
                    } else {
                        full = true
                        Cut.toFit(text, left - ContextRules.tokens(render("")))?.let(render)
                    }
                    placed?.let { left -= ContextRules.tokens(it) }
                    return placed
                }
                val placedNote = place(note) { "[Author's note: $it]" }
                val placedEssentials = place(essentials) { it }
                val placedInstructions = place(instructions) { it }
                return Required(placedNote, placedEssentials, placedInstructions, room - left)
            }
        }
    }

    internal companion object {
        const val RECENT_STORY = "Recent Story:"

        /**
         * The beat's length, asked of every model as pacing: a model that knows its length gets to what happens, where
         * one left to fill a page winds up to it, or retells the player's turn first. The length is never a token cap,
         * which reasoning would spend.
         */
        fun pacing(words: Int): String =
            "Each reply is one short moment of about $words words. It starts after the last line, which has already " +
                "happened, and gets to the dialogue or event right away."

        const val YOU = "The player's character, \"you\":"
        const val LIMITS = "Limits:"

        /** A blank line, between actions and between sections. */
        private const val SEPARATOR_TOKENS = 1

        /** The most blank lines between sections: after the essentials, the cards, the story and the note. */
        private const val SECTION_BREAKS = 4

        const val SOMETHING_HAPPENS =
            "Bring something new into the scene that grows out of what the story has set up: an event, an arrival or " +
                "a turn."
        const val DESCRIBE_SCENE =
            "Describe the scene as it stands: the place, who is where, what can be seen and heard. Nothing new happens."
        const val TIME_PASSES =
            "Let time pass to the next moment worth playing, in a line or two, and set the scene there."
    }
}

/** The narrator's system prompt. */
internal object Narrator {
    /**
     * The player's AI instructions, which own the whole system prompt; a story with none, such as one made before they
     * could be written, is narrated from the app's default, since AI Dungeon warns an empty one goes astray.
     */
    fun instructions(text: String): String = text.ifBlank { BuiltInPresets.DEFAULT_INSTRUCTIONS.text }
}

/** Text cut at its end to fit, never mid-word. */
internal object Cut {
    /**
     * [text] cut back to fit [tokens]: to its last whole line that fits, else its last whole sentence, else its last
     * whole word; `null` when not even a word fits.
     */
    fun toFit(text: String, tokens: Int): String? {
        if (tokens <= 0) return null
        val chars = tokens * ContextRules.CHARS_PER_TOKEN
        if (text.length <= chars) return text
        val head = text.take(chars)
        val end = head.lastIndexOf('\n').takeIf { it > 0 }
            ?: SENTENCE_END.findAll(head).lastOrNull()?.range?.last?.plus(1)
            ?: head.lastIndexOf(' ').takeIf { it > 0 }
            ?: return null
        return head.substring(0, end).trimEnd().ifEmpty { null }
    }

    private val SENTENCE_END = Regex("""[.!?]["')\]]?(?=\s)""")
}
