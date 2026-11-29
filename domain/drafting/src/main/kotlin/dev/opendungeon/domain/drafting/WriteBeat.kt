package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.AssembleNarration
import dev.opendungeon.domain.context.ContextBudget
import dev.opendungeon.domain.context.NarrationContext
import dev.opendungeon.domain.context.When
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** What the player asked a model to write in play. */
public sealed interface BeatAsk {
    /** The player's direction for the beat, if they gave one. Never part of the story. */
    public val guide: String?

    /** The beat after the story's last one. */
    public data class Next(override val guide: String? = null) : BeatAsk

    /**
     * The story's last beat again, which must be one a model wrote. [reason] is what the player found
     * wrong with it, if they said.
     */
    public data class Again(override val guide: String? = null, val reason: String? = null) : BeatAsk
}

/** Writes a beat of a story in play, streaming as it writes. */
public interface WriteBeat {
    /**
     * A cold flow: nothing is requested until it is collected, and cancelling the collector cancels the
     * request. It ends with exactly one [WritingProgress.Written] or [WritingProgress.Failed]. Every text it
     * reports is the whole beat so far, trimmed, and never longer than [Story.MAX_BEAT_LENGTH].
     */
    public operator fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteBeat(
    private val generator: TextGenerator,
    private val assemble: AssembleNarration,
    guide: NamingGuide,
    sentences: SentenceBuilder,
) : WriteBeat {

    private val prompt = BeatPrompt(StoryBrief(sentences), guide)

    override fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress> = flow {
        val upTo = when (ask) {
            is BeatAsk.Next -> story.beats.size
            is BeatAsk.Again -> {
                require(story.beats.last().kind == Beat.Kind.Narration) { "Only a beat a model wrote is written again" }
                story.beats.size - 1
            }
        }
        val budget = ContextBudget.forModel(
            contextLength = model.model.contextLength,
            maxOutput = model.model.maxCompletionTokens,
            tunedOutput = model.tuning.maxTokens,
        )
        val request = TextRequest(
            model = model.model,
            messages = prompt.messages(assemble(story, upTo, budget), story, ask),
            tuning = model.tuning,
            sessionId = story.id.value,
        )
        val written = StringBuilder()
        var shown = ""
        generator.stream(request).collect { event ->
            when (event) {
                is TextEvent.Delta -> {
                    written.append(event.text)
                    val beat = written.toString().cleaned()
                    // Whitespace and an opening quote arrive on their own now and then; only news is reported.
                    if (beat.isNotEmpty() && beat != shown) {
                        shown = beat
                        emit(WritingProgress.Writing(beat))
                    }
                }
                is TextEvent.Reasoning -> Unit
                is TextEvent.Completed -> {
                    val beat = written.toString().cleaned()
                    emit(
                        if (beat.isEmpty()) {
                            WritingProgress.Failed(
                                DraftingError.Unusable,
                            )
                        } else {
                            WritingProgress.Written(beat, event.usage?.cost)
                        },
                    )
                }
                is TextEvent.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
            }
        }
    }

    /**
     * Trimmed, and cut at the longest beat. Models asked for bare prose still wrap it in quotes now and then;
     * quotes are only taken off when nothing inside is quoted, so dialogue keeps its marks.
     */
    private fun String.cleaned(): String {
        val text = trim()
        val inner = text.removePrefix(QUOTE).removeSuffix(QUOTE)
        val bare = if (QUOTE in inner) text else inner.trim()
        return bare.take(Story.MAX_BEAT_LENGTH).trimEnd()
    }

    private companion object {
        const val QUOTE = "\""
    }
}

/**
 * The instructions and the ask for a beat. The model reads the story's choices, the people in it as they are now,
 * what the story established, dated, and the latest beats word for word, so a long story never becomes one giant
 * prompt and its past is never retold as if it had always been as things are now.
 */
internal class BeatPrompt(private val brief: StoryBrief, private val guide: NamingGuide) {

    fun messages(context: NarrationContext, story: Story, ask: BeatAsk): List<ChatMessage> = listOf(
        ChatMessage.System(SYSTEM),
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
                if (ask is BeatAsk.Again) {
                    append("\n\nThe player turned down this version of the next beat:\n")
                    append(story.beats.last().text)
                    append("\n\n")
                    append(ask.reason?.let { "What was wrong with it, in the player's words: $it" } ?: DIFFERENT)
                }
                style(story.style)
                ask.guide?.let {
                    append("\n\nThe player's direction for the next beat, not part of the story: $it")
                }
                append("\n\n$WRITE")
            },
        ),
    )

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
        context.memory.forEach { memory ->
            val span = memory.until?.let { "from ${memory.since.label()} until ${it.label()}, no longer true" }
                ?: "since ${memory.since.label()}"
            val mark = if (memory.public) "; everyone knows" else ""
            append("\n- ($span$mark) ")
            val label = memory.property
            if (label == null) {
                append(memory.text)
            } else {
                append(memory.about.mapNotNull(names::get).joinToString(" and ").ifEmpty { SOMEONE })
                append(" — ").append(label).append(": ").append(memory.text)
            }
        }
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
            append(if (beat.kind == Beat.Kind.Turn) turnMark(beat.mode) else STORY_MARK)
            append('\n')
            append(beat.text)
            if (beat.id == revisedAfter) append("\n\n").append(REVISED_HERE)
        }
    }

    /** How the player wants the story written: always its length, and its talk, pace and note when they chose them. */
    private fun StringBuilder.style(style: StoryStyle) {
        append("\n\nHow to write it: ")
        append(
            when (style.length) {
                StoryStyle.Length.Short -> "each beat is one short paragraph."
                StoryStyle.Length.Medium -> "each beat is one or two short paragraphs."
                StoryStyle.Length.Long -> "each beat is three or four paragraphs."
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
        style.note?.let { append("\n\nThe player's standing note, for every beat, not part of the story: ").append(it) }
    }

    /** What a turn is, by how the player meant it. */
    private fun turnMark(mode: TurnMode): String = when (mode) {
        TurnMode.Do -> "[The player's turn: what you do]"
        TurnMode.Say -> "[The player's turn: what you say aloud]"
        TurnMode.Think -> "[The player's turn: what you think, unheard]"
        TurnMode.Story -> "[The player's own words for the story]"
    }

    /** "Sunday noon", as the story put it, else how far back it was. */
    private fun When.label(): String = when (this) {
        When.Start -> "the start"
        is When.At -> time?.label ?: when (beatsAgo) {
            0 -> "the latest beat"
            1 -> "one beat ago"
            else -> "$beatsAgo beats ago"
        }
    }

    private companion object {
        val SYSTEM =
            """
            You narrate an interactive story. The player plays its main character, who is addressed as "you", in the second person and the present tense.
            You write one beat at a time, as long as the player asks, that moves the story on from exactly where it stands. When the story ends on the player's turn, the beat answers that turn.
            Use only what the story gives you and what follows from it. Keep the people, places, things and lore as they are written, and bring people in by name.
            What the story has established is the record of its earlier beats: keep to it. A fact that is no longer true held only in its own time, so the past is told as it was then, never as if it had always been as things are now.
            A turn says what you do, what you say aloud, or what you think. A thought is yours alone: nobody in the story hears it or answers it, though it can colour how you see things. When the player writes the story's words themselves, they are part of the story as written: carry on from where they leave off.
            Never decide what the player does, says, thinks or feels beyond what their turns state. Stop at a moment the player can answer.
            The player may give a standing note and a direction for the next beat. Follow both, but never mention them or quote them.
            The player may revise the premise, tone, setting or limits as the story goes. Beats before a revision were written under the old ones: carry on under the setup as it now stands, without retelling what came before.
            Answer with the beat alone: plain prose, no title, no headings, no preamble, no list of choices.
            """.trimIndent()

        const val REVISED_HERE = "[The player revised the setup here: what follows keeps to it as it now stands]"
        const val REVISED_EARLIER =
            "The player revised the setup since the earliest beats: keep to it as it now stands."
        const val NEWCOMERS = "Names, for anyone new who needs one:"
        const val STORY_MARK = "[Story]"
        const val DIFFERENT = "Write a different one."
        const val WRITE = "Write the next beat."
        const val SOMEONE = "someone"
    }
}
