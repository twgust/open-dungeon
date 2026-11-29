package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.AssembleNarration
import dev.opendungeon.domain.context.AssemblePerspective
import dev.opendungeon.domain.context.ContextBudget
import dev.opendungeon.domain.context.Witness.Companion.perceivedBy
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.TextEvent
import dev.opendungeon.domain.generation.TextGenerator
import dev.opendungeon.domain.generation.TextRequest
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.Provides
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.takeWhile
import java.math.BigDecimal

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
     * reports is the whole beat so far, trimmed, and never longer than [Story.MAX_BEAT_LENGTH]. The beat it writes,
     * everyone's words together, keeps to the length the story's style asks for, and ends on a whole sentence.
     */
    public operator fun invoke(story: Story, ask: BeatAsk, model: DraftingModel): Flow<WritingProgress>
}

/** Who writes what the people in a beat say and do. */
public enum class Voicing {
    /**
     * Each person speaks in a call of their own, from only what they perceived, and the narrator writes the scene
     * around them. What one person knows cannot reach another's lines through a prompt they share.
     */
    EachPerson,

    /**
     * The narrator writes everyone's words, from what the player's character knows: one call a beat, and no wall
     * between the people in it.
     */
    Narrator,
}

/** How beats are voiced in play: by each person. [Voicing.Narrator] is the way back if voices fail us. */
@BindingContainer
@ContributesTo(AppScope::class)
public object VoicingBindings {
    @Provides
    public fun provideVoicing(): Voicing = Voicing.EachPerson
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultWriteBeat(
    private val generator: TextGenerator,
    private val assemble: AssembleNarration,
    private val perspectives: AssemblePerspective,
    private val speak: SpeakInCharacter,
    guide: NamingGuide,
    sentences: SentenceBuilder,
    private val voicing: Voicing,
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
        val context = assemble(story, upTo, budget)
        when (voicing) {
            Voicing.Narrator -> whole(prompt.messages(context, story, ask), story, model)
            Voicing.EachPerson -> {
                val present = perspectives.present(story, upTo)
                val people = context.setup.people.filter { it.id != story.setup.protagonist?.id }
                val inScene = people.filter { it.id in present }.mapNotNull { it.name ?: it.role }
                Voiced(story, upTo, model, people, present).write(this, prompt.messages(context, story, ask, inScene))
            }
        }
    }

    /**
     * A beat the narrator writes whole, everyone's words included. What runs past the beat's length is not shown, and
     * the beat ends on its last whole sentence that fits.
     */
    private suspend fun FlowCollector<WritingProgress>.whole(
        messages: List<ChatMessage>,
        story: Story,
        model: DraftingModel,
    ) {
        val budget = BeatBudget.of(story.style.length)
        val read = generator.streamCapped(
            request = request(messages, story, model, budget.tokens),
            chars = budget.chars,
            bounded = BeatBudget.isBounded(model),
            clean = { it.cleaned() },
            onText = { emit(WritingProgress.Writing(it)) },
        )
        when (read) {
            null -> Unit
            is CappedText.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(read.error)))
            is CappedText.Done -> emit(
                if (read.text.isEmpty()) {
                    WritingProgress.Failed(DraftingError.Unusable)
                } else {
                    WritingProgress.Written(read.text, read.cost)
                },
            )
        }
    }

    /** A request for [model] that may write [tokensLeft] more readable tokens of the beat. */
    private fun request(
        messages: List<ChatMessage>,
        story: Story,
        model: DraftingModel,
        tokensLeft: Int,
    ): TextRequest = TextRequest(
        model = model.model,
        messages = messages,
        tuning = BeatBudget.ceiling(model, tokensLeft),
        sessionId = story.id.value,
    )

    /**
     * One beat narrated in voices: the narrator writes until it cues someone, that person speaks from their own
     * perspective, and the narrator goes on from what they did, until it ends the beat or [MOST_VOICES] have spoken.
     * Everyone the narrator cues joins the scene, so later voices perceive them.
     *
     * The beat's length holds for all of them together: each person is given a share of what is left, by how much the
     * player wants people to talk, nobody is cued once too little is left for a line, and what runs past the length is
     * cut back to its last whole sentence that fits.
     */
    private inner class Voiced(
        private val story: Story,
        private val upTo: Int,
        private val model: DraftingModel,
        private val people: List<Character>,
        present: Set<CharacterId>,
    ) {
        private val present = present.toMutableSet()
        private val parts = mutableListOf<Told>()
        private var cost: BigDecimal? = null
        private val budget = BeatBudget.of(story.style.length)
        private val bounded = BeatBudget.isBounded(model)

        /** How much of the beat the player reads so far, in characters. */
        private val toldSoFar: Int get() = told(parts)?.text?.length ?: 0

        suspend fun write(out: FlowCollector<WritingProgress>, first: List<ChatMessage>) {
            var asked: List<ChatMessage>? = first
            var voices = 0
            var handedOver = 0
            var afterLine = false
            var cut = false
            while (asked != null) {
                val narrated = narrate(out, asked, afterLine) ?: return
                parts += narrated.text.parts.freshAfter(parts)
                val left = budget.tokensLeft(toldSoFar)
                val speaker = narrated.text.cue
                    ?.takeUnless { voices == MOST_VOICES || left < LEAST_LINE }
                    ?.let(::speakerFor)
                asked = if (narrated.full) {
                    // It ran to the beat's length: the beat ends there, whatever it cued after.
                    null
                } else if (narrated.text.quoted) {
                    // It began to write someone's words: the beat keeps what came before, and the narrator is asked
                    // to hand that moment over, a few times at most, after which the beat ends where it was cut.
                    afterLine = false
                    cut = true
                    prompt.handOver(asked, narrated.raw.upToQuote(), budget.wordsLeft(toldSoFar))
                        .takeIf { ++handedOver <= MOST_HAND_OVERS && left >= LEAST_LINE }
                } else if (speaker == null) {
                    null
                } else {
                    // A cue that picks up right where a cut left off goes on that line.
                    val ownLine = narrated.text.cueOnOwnLine && !(cut && narrated.text.parts.isEmpty())
                    cut = false
                    val line = speakAs(out, speaker, ownLine, share(left)) ?: return
                    // Someone who only says again what they said in this beat has nothing more to add: it ends there.
                    if (parts.echoes(line)) {
                        null
                    } else {
                        parts += line
                        voices++
                        afterLine = line.opensParagraph
                        // A line that leaves too little for the narrator to go on with ends the beat on it.
                        prompt.goOn(
                            asked,
                            narrated.raw.upToCue(),
                            nameOf(speaker) ?: narrated.text.cue.orEmpty(),
                            line.text,
                            last = voices == MOST_VOICES,
                            wordsLeft = budget.wordsLeft(toldSoFar),
                        ).takeIf { budget.tokensLeft(toldSoFar) >= LEAST_LINE }
                    }
                }
            }
            // A beat keeps to its length, and never ends mid-sentence: not where the narrator was cut, nor where it
            // stopped short.
            val whole = parts.toList().fitting(budget.chars).endingWhole()
            parts.clear()
            parts += whole
            finish(out)
        }

        /** What the narrator is told the person it cued is called: their name, else their role. */
        private fun nameOf(speaker: Speaker): String? = when (speaker) {
            is Speaker.Person -> people.first { it.id == speaker.id }.let { it.name ?: it.role }
            is Speaker.Unnamed -> speaker.name
        }

        /** The narrator's next stretch, streamed as it comes; `null` once it failed and said so. */
        private suspend fun narrate(
            out: FlowCollector<WritingProgress>,
            messages: List<ChatMessage>,
            afterLine: Boolean,
        ): Narrated? {
            val raw = StringBuilder()
            var shown = ""
            var full = false
            var failed = false
            val request = request(messages, story, model, budget.tokensLeft(toldSoFar))
            // Past the beat's length nothing more is shown; a request with a ceiling is read to its end for its price.
            generator.stream(request).takeWhile { !full || bounded }.collect { event ->
                when (event) {
                    is TextEvent.Delta -> {
                        raw.append(event.text)
                        val partial = NarratorText.read(raw.toString(), finished = false, opensParagraph = afterLine)
                        // Nothing after a cue is shown: it was written without hearing what the person said.
                        val text = told(parts + partial.parts.freshAfter(parts))
                        full = full || (text?.text?.length ?: 0) > budget.chars
                        if (!full && text != null && text.text != shown) {
                            shown = text.text
                            out.emit(WritingProgress.Writing(text.text, text))
                        }
                    }
                    is TextEvent.Reasoning -> Unit
                    is TextEvent.Completed -> spend(event.usage?.cost)
                    // Past the beat's length nothing more was needed, so a failure there loses nothing.
                    is TextEvent.Failed -> if (!full) {
                        failed = true
                        out.emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
                    }
                }
            }
            if (failed) return null
            val text = raw.toString()
            return Narrated(text, NarratorText.read(text, finished = true, opensParagraph = afterLine), full)
        }

        /**
         * What [speaker] says and does, in at most [allowance] tokens, streamed into the beat as it comes; `null` once
         * it failed and said so.
         */
        private suspend fun speakAs(
            out: FlowCollector<WritingProgress>,
            speaker: Speaker,
            ownLine: Boolean,
            allowance: Int,
        ): Told? {
            (speaker as? Speaker.Person)?.let { present += it.id }
            val perspective = perspectives(story, speaker, present, upTo)
            // Someone the story has not met perceives only what is done in the open.
            val moment = parts.filter { part ->
                when (speaker) {
                    is Speaker.Person -> part.perceivedBy(speaker.id, present)
                    is Speaker.Unnamed -> part.heardBy == Hearers.Present
                }
            }
            var line: Told? = null
            var failed = false
            speak(story.id, Cue(perspective, moment, story.style, allowance), model).collect { progress ->
                when (progress) {
                    is WritingProgress.Writing -> {
                        val told = told(parts + Told(progress.text, speaker = speaker, opensParagraph = ownLine))
                        if (told != null) out.emit(WritingProgress.Writing(told.text, told))
                    }
                    is WritingProgress.Written -> {
                        spend(progress.cost)
                        line = Told(progress.text, speaker = speaker, opensParagraph = ownLine)
                    }
                    is WritingProgress.Failed -> {
                        failed = true
                        out.emit(progress)
                    }
                }
            }
            return line.takeUnless { failed }
        }

        /**
         * The share of the [left] tokens a person's part may take, by how much the player wants people to talk: the
         * rest is the narrator's, to answer it and end the beat.
         */
        private fun share(left: Int): Int = when (story.style.dialogue) {
            StoryStyle.Dialogue.Sparse -> left / THIRDS
            StoryStyle.Dialogue.Balanced -> left / 2
            StoryStyle.Dialogue.Rich -> left * 2 / THIRDS
        }.coerceAtLeast(LEAST_LINE)

        private suspend fun finish(out: FlowCollector<WritingProgress>) {
            val telling = told(parts)
            out.emit(
                if (telling == null) {
                    WritingProgress.Failed(DraftingError.Unusable)
                } else {
                    WritingProgress.Written(telling.text, cost, telling)
                },
            )
        }

        /**
         * Whom a cue names: someone in the story by their name, a part of it or their role; someone the story has not
         * met, by the name the cue gave them. `null` for the player's character, whose words are the player's own.
         */
        private fun speakerFor(name: String): Speaker? {
            val wanted = name.trim().lowercase()
            val you = story.setup.protagonist
            if (you != null && you.answersTo(wanted)) return null
            if (wanted == YOU) return null
            val person = people.firstOrNull { it.name?.lowercase() == wanted || it.role?.lowercase() == wanted }
                ?: people.firstOrNull { it.answersTo(wanted) }
            return person?.let { Speaker.Person(it.id) } ?: Speaker.Unnamed(name.trim())
        }

        /** Two calls' costs together: what OpenRouter priced, counting a call it did not price as nothing. */
        private fun spend(more: BigDecimal?) {
            if (more != null) cost = (cost ?: BigDecimal.ZERO) + more
        }
    }

    /** One stretch of narration: its words as written, as read into parts, and whether it ran to the beat's length. */
    private class Narrated(val raw: String, val text: NarratorText, val full: Boolean)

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
        const val YOU = "you"

        /** Enough for an exchange among a few people in one beat; a longer one goes on in the next. */
        const val MOST_VOICES = 4

        /** How often a narrator that began to write someone's words is asked to hand them over instead, in one beat. */
        const val MOST_HAND_OVERS = 2

        /** Tokens below which a beat has no room left for anyone's line, nor for a narrator to answer one. */
        const val LEAST_LINE = 12

        /** A person's part of what is left: a third with little talk, a half, or two thirds with much. */
        const val THIRDS = 3

        /**
         * [this], the narrator's next stretch, without what it writes again: asked to go on after a cut or a line, a
         * narrator now and then starts over with what it already wrote, more or less word for word.
         */
        fun List<Told>.freshAfter(before: List<Told>): List<Told> {
            val written = before.filter { it.speaker == null }.map { words(it.text) }
            return filterNot { part -> part.speaker == null && written.any { alike(words(part.text), it) } }
        }

        /** Whether [line] is one its speaker already said in this beat, more or less word for word. */
        fun List<Told>.echoes(line: Told): Boolean =
            any { it.speaker != null && it.speaker == line.speaker && alike(words(it.text), words(line.text)) }

        private fun words(text: String): Set<String> =
            text.lowercase().split(NON_WORD).filterTo(HashSet()) { it.length > 2 }

        /** Two sentences that share most of their words: one written again, perhaps a little cut or changed. */
        private fun alike(one: Set<String>, other: Set<String>): Boolean {
            if (one.isEmpty() || other.isEmpty()) return false
            val shared = one.intersect(other).size
            return shared * ALIKE_OF >= minOf(one.size, other.size) * ALIKE_IN
        }

        private val NON_WORD = Regex("""[^\p{L}\p{N}']+""")

        /** Sentences alike in at least four words of every five of the shorter one. */
        private const val ALIKE_IN = 4
        private const val ALIKE_OF = 5

        /** The narrator's words up to where it began to quote someone. */
        fun String.upToQuote(): String = NarratorText.marked(this).let {
            it.substring(
                0,
                NarratorText.firstQuote(it) ?: it.length,
            )
        }

        private val SENTENCE_END = Regex("""[.!?\u2026][\u201D"')\]]*(?=\s|$)""")

        /**
         * [this] ending on a whole sentence: narration cut mid-sentence at its end is trimmed back to its last whole
         * sentence, and parts with none are left out, back to the last line someone spoke. The end of a beat that
         * stopped where the narrator began to write someone's words.
         */
        fun List<Told>.endingWhole(): List<Told> {
            val last = lastOrNull()?.takeIf { it.speaker == null } ?: return this
            val end = SENTENCE_END.findAll(last.text).lastOrNull()?.range?.last
            if (end == last.text.lastIndex) return this
            val whole = end?.let { last.text.substring(0, it + 1).trim() }.orEmpty()
            return if (whole.isEmpty()) dropLast(1).endingWhole() else dropLast(1) + last.copy(text = whole)
        }

        /**
         * [this], cut to the beat's [chars]: parts that fit are kept whole, and the first that runs past is cut back
         * to its last whole sentence that fits, or left out when none does. The first part alone is never left out:
         * when not even its first sentence fits, that sentence is kept.
         */
        fun List<Told>.fitting(chars: Int): List<Told> {
            val kept = mutableListOf<Told>()
            for (part in this) {
                val before = if (kept.isEmpty()) 0 else Telling(kept).text.length + PARAGRAPH_BREAK
                if (before + part.text.length <= chars) {
                    kept += part
                    continue
                }
                val room = chars - before
                val cut = Sentences.within(part.text, room)?.takeIf { kept.isEmpty() || it.length <= room }
                if (cut != null) kept += part.copy(text = cut)
                break
            }
            return kept
        }

        /** The most a telling puts between two parts: a blank line. */
        private const val PARAGRAPH_BREAK = 2

        /** The narrator's words up to and including its cue: what it is reminded it wrote. */
        fun String.upToCue(): String {
            val end = indexOf("]]")
            return if (end < 0) this else substring(0, end + 2)
        }

        /**
         * [parts] as a telling, cut to the longest beat: parts that would run past it are left out, and the first is
         * shortened if it alone does. `null` while there is nothing to tell.
         */
        fun told(parts: List<Told>): Telling? {
            if (parts.isEmpty()) return null
            val kept = mutableListOf<Told>()
            for (part in parts) {
                if (Telling(kept + part).text.length > Story.MAX_BEAT_LENGTH) {
                    if (kept.isEmpty()) kept += part.copy(text = part.text.take(Story.MAX_BEAT_LENGTH).trimEnd())
                    break
                }
                kept += part
            }
            return Telling(kept)
        }

        /** Whether [wanted] means this person: their whole name, one of its words, or their role. */
        fun Character.answersTo(wanted: String): Boolean {
            val own = name?.lowercase()
            val words = own?.split(' ').orEmpty().filter { it.length > 1 }
            return wanted == own || wanted in words || wanted == role?.lowercase() ||
                (own != null && own.length > 1 && own in wanted)
        }
    }
}
