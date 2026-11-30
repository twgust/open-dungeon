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
 * In voices, the narrator writes only the narration that opens a beat, when the player asks for one: the scene, and
 * what the player's character alone perceives, marked. It stops at a bare cue where someone would answer, and the
 * people speak and act for themselves, from what they perceived. A cue holds a name and nothing else, so nothing the
 * narrator knows rides along with it into anyone's prompt.
 */
internal class BeatPrompt(private val brief: StoryBrief, private val guide: NamingGuide) {

    /**
     * The request for a beat opened by [lead]: [inScene] names who is in the scene besides the player's character when
     * the narrator writes only the narration, and is `null` when it writes everyone's words itself.
     */
    fun messages(
        context: NarrationContext,
        story: Story,
        ask: BeatAsk,
        lead: BeatLead = ask.lead,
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
                    append(ask.reason?.let { "$AGAIN_AS_ASKED$it" } ?: DIFFERENT)
                }
                if (inScene == null) style(story.style) else narration(story.style, answered = inScene.isNotEmpty())
                append("\n\n").append(lead(lead))
                ask.guide?.let {
                    append("\n\nThe player's direction for the next beat, not part of the story: $it")
                }
                append("\n\n").append(if (inScene == null) WRITE else OPEN)
            },
        ),
    )

    /** What the beat is to do, by who opens it. */
    private fun lead(lead: BeatLead): String = when (lead) {
        BeatLead.People -> PEOPLE
        BeatLead.SomethingHappens -> SOMETHING_HAPPENS
        BeatLead.DescribeScene -> DESCRIBE_SCENE
        BeatLead.TimePasses -> TIME_PASSES
        BeatLead.YourAct -> YOUR_ACT
        BeatLead.AsDirected -> AS_DIRECTED
    }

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
     * How the player wants the story written when one call writes the whole beat: always its length, in words for the
     * whole beat, and its talk, pace and note when they chose them.
     */
    private fun StringBuilder.style(style: StoryStyle) {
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
        note(style)
    }

    /**
     * How long the narration that opens a beat in voices runs: its own share of the beat, so the people [answered] by
     * it have the rest. Its pace and the player's note hold as they do for a whole beat.
     */
    private fun StringBuilder.narration(style: StoryStyle, answered: Boolean) {
        val words = BeatBudget.wordsIn(BeatBudget.of(style.length).narrationTokens(style.dialogue, answered))
        append("\n\nHow to write it: your narration is no more than $words words")
        append(if (answered) ", then the moment is the people's." else ", in one short paragraph.")
        when (style.pace) {
            StoryStyle.Pace.Slow -> append(" Take it slowly: let the moment linger, with room for detail and feeling.")
            StoryStyle.Pace.Steady -> Unit
            StoryStyle.Pace.Brisk -> append(" Keep it moving.")
        }
        note(style)
    }

    private fun StringBuilder.note(style: StoryStyle) {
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
            A beat is told in three ways: what people say, in double quotes; what they do, between asterisks, like *Maren looks away.*; and narration, plain prose that brings in what nobody there could say. Narrate only what the beat needs: most of a beat is the people talking, in short lines with short actions between them, and narration is a sentence or two at most. A beat ends on a line of action or prose that moves things on, never on talk alone. People have lives of their own: they come and go for reasons of their own, and what someone left to do can come back later.
            Answer with the beat alone: plain prose, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        /**
         * The narrator's part when the people speak for themselves: only the narration that opens a beat, with the
         * people's words and minds left to them, and what is yours alone marked.
         */
        val VOICED =
            """
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            The people in the story speak and act for themselves. You write only the narration that opens the next beat: what nobody in the scene could say, such as something that happens, the scene as it stands, or time passing. It moves the story on from exactly where it stands, in a sentence or two: no description of the place or of how anyone looks unless it changed. People have lives of their own: they come and go for reasons of their own, and what someone left to do can come back later.
            Use only what the story gives you and what follows from it. Keep the people, places, things and lore as they are written, and bring people in by name.
            What the story has established is the record of its earlier beats: keep to it. A fact that is no longer true held only in its own time, so the past is told as it was then, never as if it had always been as things are now.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it, though it can colour how you see things. When the player writes the story's words themselves, they are part of the story as written: carry on from where they leave off.
            Never write what anyone else says, how they answer or react, or what they think, feel, notice or decide. Where someone would speak, answer or show what goes on in them, write their name in double brackets, as [[Name]], and end your answer right after it: they speak and act for themselves from there. A cue holds the name alone. You may still tell where people are, and that they come and go. When nobody would answer, end once what happened has landed, at the next moment the player must choose.
            Everything you write is what everyone in the scene can see and hear, except what you put between <you> and </you>: your thoughts and feelings, what you remember, and what you know that the people there may not. Only you perceive that. Whatever names or hints at something only you know, such as a secret, a suspicion, or what someone told you alone, goes between those marks. What the story marks as known to you alone stays yours: nobody in the scene finds it, sees it or guesses it unless a turn of the player's gives it away, and nothing you write in the open hints at it.
            The people there do not read the player's turns: they perceive what you do only as you tell it. When a turn says what you do, tell briefly, in the open, what they see and hear of it, and put between <you> and </you> what they cannot, such as something done behind their back.
            The player decides what you do, say, think and feel; the story decides what happens to you. Never decide what the player does, says, thinks or feels beyond what their turns state: never have "you" tell anyone anything, answer, or give something away that their turn did not. But let the world answer in full: when someone acts on you, or a danger reaches you, tell plainly what it does to you, and standing still, refusing or waiting has consequences, for you as for anyone. Cue whoever acts next rather than have them ready themselves, approach or wait.
            Every beat changes the situation in a way that holds. Never restate a danger, a demand or a deadline, nor bring it one step closer again: what an earlier beat set in motion lands now, unless something real in the scene stops it. Nobody backs off, hesitates, waits or changes their mind without a reason the story shows, and a deadline that runs out is kept. Do not reuse phrases or images from earlier beats.
            The player may give a standing note and a direction for the next beat. Follow both, but never mention them or quote them.
            The player may revise the premise, tone, setting or limits as the story goes. Beats before a revision were written under the old ones: carry on under the setup as it now stands, without retelling what came before.
            Answer with the narration alone: plain prose with its marks and its cue, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        const val ALONE =
            "Nobody else is in the scene with you now, as far as the story has told: anyone who comes in speaks for themselves too."
        const val PEOPLE =
            "The people in the scene answer: write only what they say and do, their words in double quotes and " +
                "their actions between asterisks. No narration."
        const val SOMETHING_HAPPENS =
            "Bring something new into the scene that grows out of what the story has set up here: an event, an " +
                "arrival or a turn. Nothing from outside the scene that the story has not set in motion, and " +
                "nothing that undoes what it established."
        const val DESCRIBE_SCENE =
            "Describe the scene as it stands: the place, who is where, what can be seen and heard. Nothing new happens."
        const val YOUR_ACT =
            "Tell briefly, in the open, what the people there see and hear of what your turn says you do, and what " +
                "it does at once. Nothing new happens beyond it."
        const val AS_DIRECTED =
            "Follow the player's direction for this beat. When it asks for something to happen, bring it in. When it " +
                "is only about what people say or do, write no narration at all: answer with the cue alone."
        const val TIME_PASSES =
            "Let time pass to the next moment worth playing, in a line or two, and set the scene there."

        const val REVISED_HERE = "[The player revised the setup here: what follows keeps to it as it now stands]"
        const val REVISED_EARLIER =
            "The player revised the setup since the earliest beats: keep to it as it now stands."
        const val NEWCOMERS = "Names, for anyone new who needs one:"
        const val STORY_MARK = "[Story]"
        const val DIFFERENT = "Write a different one."
        const val AGAIN_AS_ASKED =
            "Write it again as the player asks, above all else; it may be about what someone says, what happens, " +
                "or how it is told. Not part of the story: "
        const val WRITE = "Write the next beat."
        const val OPEN = "Write the narration that opens the next beat."
        const val SOMEONE = "someone"
        const val YOU = "you"
    }
}
