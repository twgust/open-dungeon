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
import dev.opendungeon.domain.story.TurnMode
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

    /** Who opens the beat: the people in the scene, or the narrator bringing something to it. */
    public val lead: BeatLead

    /** Everything the player asked of this beat, their direction and what they want different, or `null`. */
    public val direction: String?
        get() = listOfNotNull(guide, (this as? Again)?.reason).joinToString(" ").ifBlank { null }

    /** The beat after the story's last one. */
    public data class Next(override val guide: String? = null, override val lead: BeatLead = BeatLead.People) :
        BeatAsk

    /**
     * The story's last beat again, which must be one a model wrote. [reason] is what the player asked of the new
     * version, if they said: what to change, or what to do instead. It is followed like a direction.
     */
    public data class Again(
        override val guide: String? = null,
        val reason: String? = null,
        override val lead: BeatLead = BeatLead.People,
    ) : BeatAsk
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
     * Each person speaks in a call of their own, from only what they perceived, and the narrator, when it opens the
     * beat, writes only the narration. What one person knows cannot reach another's lines through a prompt they share.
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
    private val choose: ChooseResponders,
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
        val people = context.setup.people.filter { it.id != story.setup.protagonist?.id }
        val present = perspectives.present(story, upTo)
        // With nobody there to answer, the narrator brings something to the scene instead.
        val nobody = choose(BeatScene(story, upTo, people, present)).isEmpty()
        val lead = if (nobody && !ask.lead.narrated) BeatLead.SomethingHappens else ask.lead
        when (voicing) {
            Voicing.Narrator -> whole(prompt.messages(context, story, ask, lead), story, model)
            Voicing.EachPerson -> {
                val inScene = people.filter { it.id in present }.mapNotNull { it.name ?: it.role }
                // Nobody perceives what the player does but as the narration tells it, so a turn that does something
                // is told before anyone answers it.
                val acted = !ask.lead.narrated && story.beats.getOrNull(upTo - 1)?.isDeed() == true
                // A direction may ask for something to happen, which only the narrator brings in.
                val opens = when {
                    acted -> BeatLead.YourAct
                    !ask.lead.narrated && ask.direction != null -> BeatLead.AsDirected
                    else -> lead
                }
                val narration = if (opens.narrated) prompt.messages(context, story, ask, opens, inScene) else null
                Voiced(story, upTo, model, people, present, ask.direction).write(this, narration, answered = !nobody)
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
     * One beat in voices: the narrator opens it when the player asked it to, and stops where someone would answer;
     * then whoever answers speaks and acts for themselves, each from their own perspective, in turn. Everyone who
     * speaks joins the scene, so later voices perceive them.
     *
     * The beat's length holds for all of them together, and the narration never takes it all: it keeps to its own
     * share, so whatever it writes, the rest is the people's. They split what is left in turn, nobody speaks once too
     * little is left for a line, and what runs past the length is cut back to its last whole sentence that fits.
     */
    private inner class Voiced(
        private val story: Story,
        private val upTo: Int,
        private val model: DraftingModel,
        private val people: List<Character>,
        present: Set<CharacterId>,
        private val direction: String?,
    ) {
        private val present = present.toMutableSet()
        private val parts = mutableListOf<Told>()
        private var cost: BigDecimal? = null
        private val budget = BeatBudget.of(story.style.length)
        private val bounded = BeatBudget.isBounded(model)

        /** How much of the beat the player reads so far, in characters. */
        private val toldSoFar: Int get() = told(parts)?.text?.length ?: 0

        /**
         * Writes the beat: [narration] first when it is asked for, then everyone who answers. [answered] says whether
         * anyone in the scene will, so the narration may take the whole beat when nobody does.
         */
        suspend fun write(out: FlowCollector<WritingProgress>, narration: List<ChatMessage>?, answered: Boolean) {
            var cued: Speaker? = null
            if (narration != null) {
                val narrated = narrate(out, narration, budget.narrationTokens(story.style.dialogue, answered)) ?: return
                parts += narrated.parts
                cued = narrated.cue?.let(::speakerFor)
            }
            val responders = choose(BeatScene(story, upTo, people, present, cued))
            for ((index, speaker) in responders.withIndex()) {
                val left = budget.tokensLeft(toldSoFar)
                if (left < LEAST_LINE) break
                // Each takes an even part of what is left for those still to speak.
                parts += speakAs(out, speaker, allowance = left / (responders.size - index)) ?: return
            }
            // A beat keeps to its length, and never ends mid-sentence: not where the narration was cut, nor where it
            // stopped short.
            val whole = parts.toList().fitting(budget.chars).endingWhole()
            parts.clear()
            parts += whole
            finish(out)
        }

        /**
         * The narration, in at most [tokens], streamed as it comes, up to where it hands the moment to someone or
         * starts to write their words; `null` once it failed and said so.
         */
        private suspend fun narrate(
            out: FlowCollector<WritingProgress>,
            messages: List<ChatMessage>,
            tokens: Int,
        ): NarratorText? {
            val raw = StringBuilder()
            var shown = ""
            var full = false
            var failed = false
            val chars = tokens * BeatBudget.CHARS_PER_TOKEN
            // Past its share nothing more is shown; a request with a ceiling is read to its end for its price.
            generator.stream(request(messages, story, model, tokens)).takeWhile { !full || bounded }.collect { event ->
                when (event) {
                    is TextEvent.Delta -> {
                        raw.append(event.text)
                        // Nothing after a cue is shown: it is the people's to say.
                        val text = told(NarratorText.read(raw.toString(), finished = false).parts)
                        full = full || (text?.text?.length ?: 0) > chars
                        if (!full && text != null && text.text != shown) {
                            shown = text.text
                            out.emit(WritingProgress.Writing(text.text, text))
                        }
                    }
                    is TextEvent.Reasoning -> Unit
                    is TextEvent.Completed -> spend(event.usage?.cost)
                    // Past its share nothing more was needed, so a failure there loses nothing.
                    is TextEvent.Failed -> if (!full) {
                        failed = true
                        out.emit(WritingProgress.Failed(DraftingError.Generation(event.error)))
                    }
                }
            }
            if (failed) return null
            // Narration never ends mid-sentence, and when it ran past its share, whomever it cued after is not heard.
            val read = NarratorText.read(raw.toString(), finished = true)
            val parts = if (full) read.parts.fitting(chars) else read.parts
            return read.copy(parts = parts.endingWhole(), cue = read.cue.takeUnless { full })
        }

        /**
         * What [speaker] says and does, in at most [allowance] tokens, streamed into the beat as it comes, in a
         * paragraph of its own; `null` once it failed and said so.
         */
        private suspend fun speakAs(out: FlowCollector<WritingProgress>, speaker: Speaker, allowance: Int): Told? {
            (speaker as? Speaker.Person)?.let { present += it.id }
            val perspective = perspectives(story, speaker, present, upTo)
            // Someone the story has not met perceives only what is done in the open.
            val moment = parts.filter { part ->
                when (speaker) {
                    is Speaker.Person -> part.perceivedBy(speaker.id, present)
                    is Speaker.Unnamed -> part.heardBy == Hearers.Present
                }
            }
            val ownLine = parts.isNotEmpty()
            var line: Told? = null
            var failed = false
            speak(story.id, Cue(perspective, moment, story.style, allowance, direction), model).collect { progress ->
                when (progress) {
                    is WritingProgress.Writing -> {
                        val said = Told(apart(progress.text), speaker = speaker, opensParagraph = ownLine)
                        val told = told(parts + said)
                        if (told != null) out.emit(WritingProgress.Writing(told.text, told))
                    }
                    is WritingProgress.Written -> {
                        spend(progress.cost)
                        line = Told(apart(progress.text), speaker = speaker, opensParagraph = ownLine)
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

        /** Tokens below which a beat has no room left for anyone's line. */
        const val LEAST_LINE = 12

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
         * [this], cut to [chars]: parts that fit are kept whole, and the first that runs past is cut back
         * to its last whole sentence that fits, or left out when none does. The first part alone is never left out:
         * when not even its first sentence fits, that sentence is kept.
         */
        fun List<Told>.fitting(chars: Int): List<Told> {
            val kept = mutableListOf<Told>()
            for (part in this) {
                val before = if (kept.isEmpty()) 0 else Telling(kept).text.length + PARAGRAPH_BREAK
                if (before + part.text.length > chars) {
                    val room = chars - before
                    val cut = Sentences.within(part.text, room)?.takeIf { kept.isEmpty() || it.length <= room }
                    return if (cut == null) kept else kept + part.copy(text = cut)
                }
                kept += part
            }
            return kept
        }

        /** The most a telling puts between two parts: a blank line. */
        private const val PARAGRAPH_BREAK = 2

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

        private val ACTION = Regex("""\*[^*]+\*""")

        /** Between one quoted line and the next, with nothing else between them. */
        private val NEXT_QUOTE = Regex("""(?<=["\u201D])\s+(?=["\u201C])""")

        /** Whether this is a turn that says what the player does. */
        fun Beat.isDeed(): Boolean = kind == Beat.Kind.Turn && mode == TurnMode.Do

        /**
         * [line] with each action, between asterisks, and each of two quoted lines in a row, in a paragraph of its
         * own, so a reader tells what someone does from what they say at a glance.
         */
        fun apart(line: String): String {
            val pieces = mutableListOf<String>()
            var at = 0
            ACTION.findAll(line).forEach { action ->
                pieces += line.substring(at, action.range.first)
                pieces += action.value
                at = action.range.last + 1
            }
            pieces += line.substring(at)
            return pieces.flatMap { it.split(NEXT_QUOTE) }.map(String::trim).filter(String::isNotEmpty)
                .joinToString("\n\n")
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
