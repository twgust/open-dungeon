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
     * reports is the whole beat so far, trimmed, and never longer than [Story.MAX_BEAT_LENGTH].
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

    /** A beat the narrator writes whole, everyone's words included. */
    private suspend fun FlowCollector<WritingProgress>.whole(
        messages: List<ChatMessage>,
        story: Story,
        model: DraftingModel,
    ) {
        val written = StringBuilder()
        var shown = ""
        generator.stream(request(messages, story, model)).collect { event ->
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
                            WritingProgress.Failed(DraftingError.Unusable)
                        } else {
                            WritingProgress.Written(beat, event.usage?.cost)
                        },
                    )
                }
                is TextEvent.Failed -> emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
            }
        }
    }

    private fun request(messages: List<ChatMessage>, story: Story, model: DraftingModel) = TextRequest(
        model = model.model,
        messages = messages,
        tuning = model.tuning,
        sessionId = story.id.value,
    )

    /**
     * One beat narrated in voices: the narrator writes until it cues someone, that person speaks from their own
     * perspective, and the narrator goes on from what they did, until it ends the beat or [MOST_VOICES] have spoken.
     * Everyone the narrator cues joins the scene, so later voices perceive them.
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

        suspend fun write(out: FlowCollector<WritingProgress>, first: List<ChatMessage>) {
            var asked: List<ChatMessage>? = first
            var voices = 0
            var handedOver = 0
            var afterLine = false
            var cut = false
            // Whether the beat's last words are where the narrator was cut, likely mid-sentence.
            var endsCut = false
            while (asked != null) {
                val narrated = narrate(out, asked, afterLine) ?: return
                val fresh = narrated.text.parts.freshAfter(parts)
                parts += fresh
                if (fresh.isNotEmpty()) endsCut = narrated.text.quoted
                val speaker = narrated.text.cue?.takeUnless { voices == MOST_VOICES }?.let(::speakerFor)
                asked = if (narrated.text.quoted) {
                    // It began to write someone's words: the beat keeps what came before, and the narrator is asked
                    // to hand that moment over, a few times at most, after which the beat ends where it was cut.
                    afterLine = false
                    cut = true
                    prompt.handOver(asked, narrated.raw.upToQuote()).takeIf { ++handedOver <= MOST_HAND_OVERS }
                } else if (speaker == null) {
                    null
                } else {
                    // A cue that picks up right where a cut left off goes on that line.
                    val ownLine = narrated.text.cueOnOwnLine && !(cut && narrated.text.parts.isEmpty())
                    cut = false
                    val line = speakAs(out, speaker, ownLine) ?: return
                    // Someone who only says again what they said in this beat has nothing more to add: it ends there.
                    if (parts.echoes(line)) {
                        null
                    } else {
                        parts += line
                        endsCut = false
                        voices++
                        afterLine = line.opensParagraph
                        prompt.goOn(
                            asked,
                            narrated.raw.upToCue(),
                            nameOf(speaker) ?: narrated.text.cue.orEmpty(),
                            line.text,
                            last = voices == MOST_VOICES,
                        )
                    }
                }
            }
            if (endsCut) {
                val whole = parts.toList().endingWhole()
                parts.clear()
                parts += whole
            }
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
            var failed = false
            generator.stream(request(messages, story, model)).collect { event ->
                when (event) {
                    is TextEvent.Delta -> {
                        raw.append(event.text)
                        val partial = NarratorText.read(raw.toString(), finished = false, opensParagraph = afterLine)
                        // Nothing after a cue is shown: it was written without hearing what the person said.
                        val text = told(parts + partial.parts.freshAfter(parts))
                        if (text != null && text.text != shown) {
                            shown = text.text
                            out.emit(WritingProgress.Writing(text.text, text))
                        }
                    }
                    is TextEvent.Reasoning -> Unit
                    is TextEvent.Completed -> spend(event.usage?.cost)
                    is TextEvent.Failed -> {
                        failed = true
                        out.emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
                    }
                }
            }
            if (failed) return null
            val text = raw.toString()
            return Narrated(text, NarratorText.read(text, finished = true, opensParagraph = afterLine))
        }

        /** What [speaker] says and does, streamed into the beat as it comes; `null` once it failed and said so. */
        private suspend fun speakAs(out: FlowCollector<WritingProgress>, speaker: Speaker, ownLine: Boolean): Told? {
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
            speak(story.id, Cue(perspective, moment, story.style), model).collect { progress ->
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

    /** One stretch of narration: its words as written, and as read into parts. */
    private class Narrated(val raw: String, val text: NarratorText)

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
