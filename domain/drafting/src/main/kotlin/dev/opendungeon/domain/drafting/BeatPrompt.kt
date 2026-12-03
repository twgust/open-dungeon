package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode

/**
 * The request for a beat, and nothing else shapes it: the player's AI instructions as the system prompt, then the
 * story's parts as the player set them up, the latest beats word for word, how the player wants it written, and the
 * ask. One narrator writes everything, so what a beat says follows from this request alone.
 */
internal class BeatPrompt(private val guide: NamingGuide) {

    /** The request for the beat after the story's first [upTo] beats, as [ask] asks for it. */
    fun messages(story: Story, upTo: Int, ask: BeatAsk): List<ChatMessage> = listOf(
        ChatMessage.System(narrator(story.setup.instructions)),
        ChatMessage.User(
            buildString {
                append(StoryBrief.of(story.setup))
                append("\n\n").append(guide.notes(story.setup, heading = NEWCOMERS))
                append("\n\n")
                transcript(story, upTo)
                if (ask is BeatAsk.Again) {
                    append("\n\nThe player turned down this version of the next beat:\n")
                    append(story.beats[upTo].text)
                    append("\n\n")
                    append(ask.reason?.let { "$AGAIN_AS_ASKED$it" } ?: DIFFERENT)
                }
                style(story.style)
                story.style.note?.let { append("\n\n").append(NOTE).append(it) }
                lead(ask.lead)?.let { append("\n\n").append(it) }
                ask.guide?.let { append("\n\n").append(DIRECTION).append(it) }
                append("\n\n").append(WRITE)
            },
        ),
    )

    /** What the beat is to do, when the player asked the narrator for more than the next beat. */
    private fun lead(lead: BeatLead): String? = when (lead) {
        BeatLead.People -> null
        BeatLead.SomethingHappens -> SOMETHING_HAPPENS
        BeatLead.DescribeScene -> DESCRIBE_SCENE
        BeatLead.TimePasses -> TIME_PASSES
    }

    /**
     * The latest beats before [upTo], as many as the story's style recalls, oldest first, each under a mark saying who
     * wrote it, saying so when older ones are left out. Where the player revised the setup after a beat, a mark says
     * so, or a line before them when that beat is left out.
     */
    private fun StringBuilder.transcript(story: Story, upTo: Int) {
        val before = story.beats.subList(0, upTo)
        val recent = before.takeLast(story.style.recall)
        val earlierLeftOut = recent.size < before.size
        val revisedAfter = story.revisedAfter
        val revisedInView = revisedAfter != null && recent.any { it.id == revisedAfter }
        if (revisedAfter != null && !revisedInView && earlierLeftOut) append(REVISED_EARLIER).append("\n\n")
        append("The story so far")
        if (earlierLeftOut) append(", its earlier beats left out")
        append(':')
        recent.forEach { beat ->
            append("\n\n")
            append(if (beat.kind == Beat.Kind.Turn) turnMark(beat, story) else STORY_MARK)
            append('\n')
            append(beat.text)
            if (beat.id == revisedAfter) append("\n\n").append(REVISED_HERE)
        }
    }

    /** How the player wants the beat written: always its length, and its talk and pace when they chose them. */
    private fun StringBuilder.style(style: StoryStyle) {
        append("\n\nHow to write it: ")
        append(
            when (style.length) {
                StoryStyle.Length.Short -> "the whole beat is one short paragraph, about $SHORT_WORDS words."
                StoryStyle.Length.Medium -> "the whole beat is one or two short paragraphs, about $MEDIUM_WORDS words."
                StoryStyle.Length.Long -> "the whole beat is up to three short paragraphs, about $LONG_WORDS words."
            },
        )
        when (style.dialogue) {
            StoryStyle.Dialogue.Sparse -> append(" Tell more than people say: they speak when it matters.")
            StoryStyle.Dialogue.Balanced -> Unit
            StoryStyle.Dialogue.Rich -> append(" Let people talk a lot, each in their own voice.")
        }
        when (style.pace) {
            StoryStyle.Pace.Slow -> append(" Take it slowly: let each moment linger, with room for detail and feeling.")
            StoryStyle.Pace.Steady -> Unit
            StoryStyle.Pace.Brisk -> append(" Keep it moving: things happen, and quiet moments pass quickly.")
        }
    }

    /** What a turn is, by how the player meant it, and to whom alone when it was said so. */
    private fun turnMark(beat: Beat, story: Story): String {
        val only = beat.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only
        val to = only?.people?.mapNotNull { id -> story.setup.people.firstOrNull { it.id == id }?.tag() }
        if (beat.mode != TurnMode.Say || to.isNullOrEmpty()) return turnMark(beat.mode)
        return "[The player's turn: what you say to ${to.joinToString(" and ")} alone, out of everyone else's hearing]"
    }

    private fun turnMark(mode: TurnMode): String = when (mode) {
        TurnMode.Do -> "[The player's turn: what you do]"
        TurnMode.Say -> "[The player's turn: what you say aloud]"
        TurnMode.Think -> "[The player's turn: what you think, unheard]"
        TurnMode.Story -> "[The player's own words for the story]"
    }

    companion object {
        /**
         * The narrator's whole system prompt: the player's AI instructions, which own all of it. A story with none,
         * such as one made before they could be written, is narrated from the app's default.
         */
        fun narrator(instructions: String): String = instructions.ifBlank { BuiltInPresets.DEFAULT_INSTRUCTIONS.text }

        private const val SHORT_WORDS = 50
        private const val MEDIUM_WORDS = 100
        private const val LONG_WORDS = 150

        const val SOMETHING_HAPPENS =
            "Bring something new into the scene that grows out of what the story has set up here: an event, an " +
                "arrival or a turn."
        const val DESCRIBE_SCENE =
            "Describe the scene as it stands: the place, who is where, what can be seen and heard. Nothing new happens."
        const val TIME_PASSES =
            "Let time pass to the next moment worth playing, in a line or two, and set the scene there."

        const val REVISED_HERE = "[The player revised the setup here: what follows keeps to it as it now stands]"
        const val REVISED_EARLIER =
            "The player revised the setup since the earliest beats: keep to it as it now stands."
        const val NEWCOMERS = "Names, for anyone new who needs one:"
        const val STORY_MARK = "[Story]"
        const val NOTE = "The author's note, for every beat, not part of the story: "
        const val DIRECTION = "The player's direction for the next beat, not part of the story: "
        const val DIFFERENT = "Write a different one."
        const val AGAIN_AS_ASKED =
            "Write it again as the player asks, above all else; it may be about what someone says, what happens, " +
                "or how it is told. Not part of the story: "
        const val WRITE = "Write the next beat."
    }
}
