package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.NarrationContext
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode

/**
 * The instructions and the ask for a beat. The model reads the story's choices, the people in it as they are now,
 * what the story established, dated, and the latest beats word for word, so a long story never becomes one giant
 * prompt and its past is never retold as if it had always been as things are now.
 *
 * In voices, the narrator writes the scene and what the player's character alone perceives, marked, and leaves a
 * bare cue wherever anyone else speaks or shows what they think: they speak for themselves, from what they
 * perceived, and the narrator goes on from what they did. A cue holds a name and nothing else, so nothing the
 * narrator knows rides along with it into anyone's prompt.
 */
internal class BeatPrompt(private val brief: StoryBrief, private val guide: NamingGuide) {

    /**
     * The first request for a beat: [inScene] names who is in the scene besides the player's character when the beat
     * is narrated in voices, and is `null` when the narrator writes everyone's words itself.
     */
    fun messages(
        context: NarrationContext,
        story: Story,
        ask: BeatAsk,
        inScene: List<String>? = null,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(if (inScene == null) SYSTEM else VOICED),
        ChatMessage.User(
            buildString {
                append(brief.of(context.setup, withPremise = true))
                val people = context.setup.cast
                if (people.isNotEmpty()) {
                    append("\n\nPeople in the story:")
                    people.forEach { append("\n- ${it.sheet()}") }
                }
                lore(context.setup.lore)
                append("\n\n")
                append(guide.notes(context.setup, heading = NEWCOMERS))
                memory(context)
                append("\n\n")
                transcript(context, story.revisedAfter)
                inScene?.let { scene ->
                    append("\n\n")
                    append(if (scene.isEmpty()) ALONE else "In the scene with you now: ${scene.joinToString()}.")
                }
                if (ask is BeatAsk.Again) {
                    append("\n\nThe player turned down this version of the next beat:\n")
                    append(story.beats.last().text)
                    append("\n\n")
                    append(ask.reason?.let { "What was wrong with it, in the player's words: $it" } ?: DIFFERENT)
                }
                style(story.style, voiced = inScene != null)
                ask.guide?.let {
                    append("\n\nThe player's direction for the next beat, not part of the story: $it")
                }
                append("\n\n$WRITE")
            },
        ),
    )

    /**
     * The request to go on after someone spoke at the narrator's cue: what it wrote so far as its own words, then
     * what [name] said and did. When [last], nobody else may speak in this beat.
     */
    fun goOn(
        asked: List<ChatMessage>,
        written: String,
        name: String,
        line: String,
        last: Boolean,
        wordsLeft: Int,
    ): List<ChatMessage> = asked + ChatMessage.Assistant(written) + ChatMessage.User(
        buildString {
            append(name).append(", as they said and did it: ").append(line)
            append("\n\n")
            append(if (last) FINISH else GO_ON)
            append(' ').append(left(wordsLeft))
        },
    )

    /**
     * [asked] with the narrator's words up to where it began to quote someone ([written]), and a reminder that those
     * words are not its to write.
     */
    fun handOver(asked: List<ChatMessage>, written: String, wordsLeft: Int): List<ChatMessage> =
        asked + ChatMessage.Assistant(written.trimEnd()) + ChatMessage.User("$HAND_OVER ${left(wordsLeft)}")

    /** What is left of the beat's length, for a narrator asked to go on. */
    private fun left(words: Int): String =
        "The beat has room for no more than $words more words, everyone's words included."

    /** The places, things, groups and lore the player keeps cards for, as they wrote them. Left out while none. */
    private fun StringBuilder.lore(cards: List<LoreCard>) {
        if (cards.isEmpty()) return
        append("\n\nPlaces, things and lore in the story:")
        cards.forEach { card ->
            append("\n- ").append(card.name).append(" (").append(card.kind.word).append(')')
            card.description?.let { append(": ").append(it) }
        }
    }

    private val LoreKind.word: String
        get() = when (this) {
            LoreKind.Place -> "a place"
            LoreKind.Thing -> "a thing"
            LoreKind.Group -> "a group"
            LoreKind.Lore -> "lore"
        }

    /**
     * What the story established, each fact dated: since when it holds, or from when until when it held. Left out
     * while the story has established nothing beyond what the cards show.
     */
    private fun StringBuilder.memory(context: NarrationContext) {
        if (context.memory.isEmpty()) return
        val names = context.setup.people.associate { it.id to (it.name ?: it.role ?: SOMEONE) }
        append("\n\nWhat the story has established, oldest first")
        if (context.memoryLeftOut > 0) append(", leaving out what bears least on this scene")
        append(':')
        context.memory.forEach { append('\n').append(DatedFacts.line(it, names, secretsOf = YOU)) }
        context.now?.let { append("\n\nNow: ").append(it.label).append('.') }
    }

    /**
     * The latest beats, oldest first, each under a mark saying who wrote it, saying so when older ones are left out.
     * Where the player revised the setup after a beat, a mark says so, or a line before them when that beat is
     * left out.
     */
    private fun StringBuilder.transcript(context: NarrationContext, revisedAfter: BeatId?) {
        val revisedInView = revisedAfter != null && context.recent.any { it.id == revisedAfter }
        if (revisedAfter != null && !revisedInView && context.earlierLeftOut) append(REVISED_EARLIER).append("\n\n")
        append("The story so far")
        if (context.earlierLeftOut) append(", its earlier beats left out")
        append(':')
        context.recent.forEach { beat ->
            append("\n\n")
            append(if (beat.kind == Beat.Kind.Turn) turnMark(beat, context) else STORY_MARK)
            append('\n')
            append(beat.text)
            if (beat.id == revisedAfter) append("\n\n").append(REVISED_HERE)
        }
    }

    /**
     * How the player wants the story written: always its length, in words for the whole beat, and its talk, pace and
     * note when they chose them. In voices, the length counts what people say at the cues too.
     */
    private fun StringBuilder.style(style: StoryStyle, voiced: Boolean) {
        val words = BeatBudget.of(style.length).words
        append("\n\nHow to write it: ")
        append(
            when (style.length) {
                StoryStyle.Length.Short -> "the whole beat is one short paragraph, no more than $words words."
                StoryStyle.Length.Medium ->
                    "the whole beat is one or two short paragraphs, no more than $words words in all."
                StoryStyle.Length.Long ->
                    "the whole beat is up to three short paragraphs, no more than $words words in all."
            },
        )
        if (voiced) append(" That counts everything people say at your cues: leave them room.")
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
        style.note?.let { append("\n\nThe player's standing note, for every beat, not part of the story: ").append(it) }
    }

    /** What a turn is, by how the player meant it, and to whom alone when it was said so. */
    private fun turnMark(beat: Beat, context: NarrationContext): String {
        val only = beat.telling?.parts?.singleOrNull()?.heardBy as? Hearers.Only
        val to = only?.people?.mapNotNull { id ->
            context.setup.people.firstOrNull { it.id == id }?.let {
                it.name
                    ?: it.role
            }
        }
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
        val SYSTEM =
            """
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            You write one beat at a time, as long as the player asks, that moves the story on from exactly where it stands. When the story ends on the player's turn, the beat answers that turn.
            Use only what the story gives you and what follows from it. Keep the people, places, things and lore as they are written, and bring people in by name.
            What the story has established is the record of its earlier beats: keep to it. A fact that is no longer true held only in its own time, so the past is told as it was then, never as if it had always been as things are now.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it, though it can colour how you see things. When the player writes the story's words themselves, they are part of the story as written: carry on from where they leave off.
            What the story marks as known to some people alone is theirs: nobody else speaks of it, acts on it or stumbles on it unless the story lets it out.
            The player decides what you do, say, think and feel; the story decides what happens to you. Never decide what the player does, says, thinks or feels beyond what their turns state, but let the world answer in full: blows land, threats are carried out, and standing still, refusing or waiting has consequences, for you as for anyone.
            Every beat changes the situation in a way that holds. Never restate a danger, a demand or a deadline, nor bring it one step closer again: what an earlier beat set in motion lands now, unless something real in the scene stops it. Nobody backs off, hesitates, waits or changes their mind without a reason the story shows, and a deadline that runs out is kept. Do not reuse phrases or images from earlier beats.
            End the beat once what happened has landed, at the next moment the player must choose.
            The player may give a standing note and a direction for the next beat. Follow both, but never mention them or quote them.
            The player may revise the premise, tone, setting or limits as the story goes. Beats before a revision were written under the old ones: carry on under the setup as it now stands, without retelling what came before.
            Answer with the beat alone: plain prose, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        /** [SYSTEM], with the people's words and minds left to them, and what is yours alone marked. */
        val VOICED =
            """
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            You write one beat at a time, as long as the player asks, that moves the story on from exactly where it stands. When the story ends on the player's turn, the beat answers that turn.
            Use only what the story gives you and what follows from it. Keep the people, places, things and lore as they are written, and bring people in by name.
            What the story has established is the record of its earlier beats: keep to it. A fact that is no longer true held only in its own time, so the past is told as it was then, never as if it had always been as things are now.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it, though it can colour how you see things. When the player writes the story's words themselves, they are part of the story as written: carry on from where they leave off.
            The other people in the story speak and act for themselves. Never write what anyone else says, how they answer or react, or what they think, feel, notice or decide. Wherever someone else speaks, answers, or shows what goes on in them, write their name in double brackets, as [[Name]], and end your answer right after it: they will speak and act for themselves, and you will then be asked to go on from what they did. A cue holds the name alone. You may still tell where people are, and that they come and go.
            Everything you write is what everyone in the scene can see and hear, except what you put between <you> and </you>: your thoughts and feelings, what you remember, and what you know that the people there may not. Only you perceive that. Whatever names or hints at something only you know, such as a secret, a suspicion, or what someone told you alone, goes between those marks. What the story marks as known to you alone stays yours: nobody in the scene finds it, sees it or guesses it unless a turn of the player's gives it away, and nothing you write in the open hints at it.
            The people there do not read the player's turns: they perceive what you do only as you tell it. When a turn says what you do, tell briefly, in the open, what they see and hear of it, and put between <you> and </you> what they cannot, such as something done behind their back.
            The player decides what you do, say, think and feel; the story decides what happens to you. Never decide what the player does, says, thinks or feels beyond what their turns state: never have "you" tell anyone anything, answer, or give something away that their turn did not. But let the world answer in full: when someone acts on you, or a danger reaches you, tell plainly what it does to you, and standing still, refusing or waiting has consequences, for you as for anyone. Cue whoever acts next rather than have them ready themselves, approach or wait.
            Every beat changes the situation in a way that holds. Never restate a danger, a demand or a deadline, nor bring it one step closer again: what an earlier beat set in motion lands now, unless something real in the scene stops it. Nobody backs off, hesitates, waits or changes their mind without a reason the story shows, and a deadline that runs out is kept. Do not reuse phrases or images from earlier beats.
            End the beat once what happened has landed, at the next moment the player must choose.
            The player may give a standing note and a direction for the next beat. Follow both, but never mention them or quote them.
            The player may revise the premise, tone, setting or limits as the story goes. Beats before a revision were written under the old ones: carry on under the setup as it now stands, without retelling what came before.
            Answer with the beat alone: plain prose with its marks and cues, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        const val ALONE =
            "Nobody else is in the scene with you now, as far as the story has told: anyone who comes in speaks for themselves too."
        const val GO_ON =
            "Go on with the beat from exactly there, briefly: tell what their words or deeds do to you and the scene, " +
                "then end it as soon as the player has something to answer, or cue whoever acts next. " +
                "Never write what you say or do. Write only what comes next."
        const val HAND_OVER =
            "Your answer was cut there, where you began to write someone's words. Nobody's words are yours to write. " +
                "Go on from exactly there: if someone speaks or reacts, write only their name as [[Name]] and stop. " +
                "Write only what comes next, never again what you already wrote."
        const val FINISH =
            "Nobody else speaks in this beat: finish it from exactly there, without cues, once what was set in motion has landed, at a moment the player can answer. Write only what comes next."

        const val REVISED_HERE = "[The player revised the setup here: what follows keeps to it as it now stands]"
        const val REVISED_EARLIER =
            "The player revised the setup since the earliest beats: keep to it as it now stands."
        const val NEWCOMERS = "Names, for anyone new who needs one:"
        const val STORY_MARK = "[Story]"
        const val DIFFERENT = "Write a different one."
        const val WRITE = "Write the next beat."
        const val SOMEONE = "someone"
        const val YOU = "you"
    }
}
