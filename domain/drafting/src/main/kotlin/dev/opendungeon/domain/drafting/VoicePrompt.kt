package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.context.Perspective
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Speaker
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode

/**
 * The instructions and the ask for one person's part of a beat. Everything in it comes from their [Perspective] and
 * the moment they perceived: who they are, their secret, the world, who is around them as they see them, what they
 * know, and what they saw and heard. The premise, the narrator's notes and anything only the player's character
 * knows never reach it, so what they say cannot give those away.
 */
internal object VoicePrompt {

    fun messages(cue: Cue): List<ChatMessage> {
        val view = cue.perspective
        val name = view.self.name ?: view.self.role ?: SOMEONE
        return listOf(
            ChatMessage.System(system(name)),
            ChatMessage.User(
                buildString {
                    world(view.world)
                    append("\n\nWhom you play:\n- ").append(view.self.tag() ?: name)
                    view.self.lines(withName = false).forEach { (label, text) -> append("\n  - $label: $text") }
                    view.secret?.let { secret ->
                        append("\n\n").append(name).append("'s secret, ")
                        append(if (secret.sharedWithYou) "which \"you\" know too: " else "which nobody else knows: ")
                        append(secret.text)
                    }
                    around(name, view.around)
                    knowledge(name, view)
                    lore(name, view)
                    scenes(name, view)
                    view.now?.let { append("\n\nNow: ").append(it.label).append('.') }
                    append("\n\nThe moment, as ").append(name).append(" perceives it:")
                    if (cue.moment.isEmpty()) {
                        append("\n(it has just begun)")
                    } else {
                        cue.moment.forEach { append("\n").append(part(it, name, view.called)) }
                    }
                    append("\n\nHow to write it: ").append(length(cue.style.dialogue))
                    cue.allowance?.let { tokens ->
                        append(" No more than ").append(BeatBudget.wordsIn(tokens)).append(" words in all.")
                    }
                    cue.direction?.let { direction ->
                        append("\n\nThe player's direction for this beat, not part of the story: ").append(direction)
                        append("\nFollow it wherever it concerns what ").append(name).append(" says or does.")
                    }
                    append("\n\nWrite what ").append(name).append(" says and does now.")
                },
            ),
        )
    }

    /**
     * The ask to write a part again, after a [CheckLine] found it claiming what the cue kept from them: what it
     * claimed, quoted, and how to write the gap instead.
     */
    fun again(cue: Cue, claims: List<Overreach>): String {
        val view = cue.perspective
        val name = view.self.name ?: view.self.role ?: SOMEONE
        return buildString {
            append("That part has ").append(name).append(" claim to know what nothing they saw or heard gave them:")
            claims.forEach { append("\n- \"").append(it.quote).append("\": ").append(it.about) }
            append("\n\nWrite ").append(name).append("'s part again, from what they were given alone. Where they ")
            append("lack something, they say they do not know, ask, or guess aloud and make plain it is a guess. ")
            append("Change only what is listed: keep everything else they know, were told or saw, and keep the ")
            append("point of what they meant to say. Do not bring a listed claim back in their actions or in what ")
            append("they notice. Answer with the part alone.")
        }
    }

    /**
     * Their part as written, on one line, without any mark a narrator uses, cut at [SpeakInCharacter.MAX_LINE]. Quotes
     * stay: a part that is all quoted is a line of speech, and goes into the prose as one.
     */
    fun cleaned(text: String): String = text.replace(
        CUE,
        " ",
    ).replace(TAG, "").replace(PARAGRAPHS, " ").trim().take(SpeakInCharacter.MAX_LINE).trimEnd()

    private fun StringBuilder.world(world: Perspective.World) {
        append("The world:")
        if (world.genres.isNotEmpty()) append("\n- Kind of story: ").append(world.genres.joinToString { it.text })
        world.setting?.let { append("\n- Setting: ").append(it.text) }
        world.tone?.let { append("\n- Tone: ").append(it.text) }
        append("\n\nLimits:")
        LimitsInstructions.of(world.limits).forEach { append("\n- ").append(it) }
    }

    private fun StringBuilder.around(name: String, around: List<Perspective.Seen>) {
        append("\n\nAround ").append(name).append(" now, as they see them:")
        around.forEach { seen ->
            val person = seen.person
            append("\n- ")
            if (seen.isYou) append("\"You\", the player's character: ")
            append(person.tag() ?: SOMEONE)
            person.properties.forEach { append("; ").append(it.label).append(": ").append(it.value) }
            if (person.features.isNotEmpty()) append("; Looks: ").append(person.features.joinToString("; ") { it.text })
        }
    }

    private fun StringBuilder.knowledge(name: String, view: Perspective) {
        if (view.knowledge.isEmpty()) return
        append("\n\nWhat ").append(name).append(" knows, oldest first")
        if (view.knowledgeLeftOut > 0) append(", leaving out what bears least on this scene")
        append(':')
        val names = view.called + view.around.mapNotNull { seen ->
            (if (seen.isYou) "you" else seen.person.name ?: seen.person.role)?.let { seen.person.id to it }
        } + (view.self.id to name)
        view.knowledge.forEach { append('\n').append(DatedFacts.line(it, names)) }
    }

    private fun StringBuilder.lore(name: String, view: Perspective) {
        if (view.lore.isEmpty()) return
        append("\n\nPlaces, things and lore ").append(name).append(" knows of:")
        view.lore.forEach { card ->
            append("\n- ").append(card.name).append(" (").append(card.kind.word).append(')')
            card.description?.let { append(": ").append(it) }
        }
    }

    private fun StringBuilder.scenes(name: String, view: Perspective) {
        append("\n\nWhat ").append(name).append(" saw and heard lately, oldest first")
        if (view.earlierLeftOut) append(", earlier scenes left out")
        append(':')
        if (view.scenes.isEmpty()) append("\n(nothing yet: this is the first they see of it)")
        view.scenes.forEach { scene ->
            append("\n\n")
            if (scene.kind == Beat.Kind.Turn) {
                scene.parts.forEach { append(turn(it, scene.mode, name)) }
            } else {
                append(scene.parts.joinToString("\n") { part(it, name, view.called) })
            }
        }
    }

    /** What the player's character did or said in front of them, under a mark saying which. */
    private fun turn(part: Told, mode: TurnMode, name: String): String {
        val mark = when {
            part.heardBy is Hearers.Only -> "[You, to $name alone]"
            mode == TurnMode.Say -> "[You say aloud]"
            mode == TurnMode.Story -> "[What happens]"
            else -> "[You do]"
        }
        return "$mark ${part.text}"
    }

    /** A part of a beat: someone's own words under their name, a passage only some perceived marked so. */
    private fun part(part: Told, name: String, called: Map<CharacterId, String>): String {
        val mark = when (val speaker = part.speaker) {
            is Speaker.Person -> "[${called[speaker.id] ?: name}] "
            is Speaker.Unnamed -> "[${speaker.name}] "
            null -> if (part.heardBy is Hearers.Only) "[Only you and $name perceive this] " else ""
        }
        return mark + part.text
    }

    private fun length(dialogue: StoryStyle.Dialogue): String = when (dialogue) {
        StoryStyle.Dialogue.Sparse ->
            "a line or two, or only a gesture when words would not come; they speak when it matters."
        StoryStyle.Dialogue.Balanced -> "a few short lines, with short actions between them."
        StoryStyle.Dialogue.Rich ->
            "several short lines in their own voice, with brief actions between them: they talk freely."
    }

    private fun system(name: String): String =
        """
        You play $name in an interactive story, and only $name. The player plays its main character, who is addressed as "you" and is someone else.
        Write what $name says and does next, as it goes straight into the story. It is mostly what they say, in double quotes and in their own voice, said the way people talk: a few short lines rather than one long speech, with their pauses, asides and second thoughts. Between the lines goes what they do, between asterisks, in the third person and the present tense, in a few words: a gesture, a look, a pause. The form, not words to use: "So. I've been thinking." *A pause.* "Which is usually a good thing." *$name looks away.* "Usually." When $name would not speak, write only what they do. Nothing else: no description of the place, of how anyone looks or of the moment, and nothing of anyone but $name.
        $name knows only what you are given here: who they are, what they know, and what they saw and heard. They know nothing else: not what anyone thinks, nor what happened where they were not, nor anything said out of their hearing. Where they lack something they guess, ask, assume or do not care, the way a person would, and they can be wrong. They never remember words or events they were not there for: asked about one, they say they do not know, or guess and make plain that it is a guess.
        The narration of the moment was written by a narrator who may know more than $name. Where it has $name look at something, pause or seem to know a thing, that is only what they did: it tells them nothing they do not know, and they never act on more than what they saw and heard.
        A secret of theirs is theirs: they keep it, hint at it, lie about it or let it out, as they would. What they want, and their flaws, drive what they do: they act on it now, not later. A threat or a promise of theirs is carried out unless something real in the moment stops them, and they do not stall, repeat themselves or change their mind without a reason. They may act on "you" too: write plainly what they do to you, and what it does.
        $name has a life beyond this moment: work to do, places to be, people of their own. They act on it without waiting for "you": when the talk has run its course, or something of theirs calls, they leave, turn to it or change the subject, and say or show why, so it can come back later. Of all they know, they draw only on what bears on this moment; most of it goes unsaid.
        Their part ends on something that moves the moment on, such as a short action, a choice or a turn, never on talk alone.
        What $name already said and did in the moment is done: go on from it, and never say or do it again.
        Never write what "you" say, do, think or feel, nor anyone else's words or actions. Never narrate beyond $name's own part of the moment.
        Answer with $name's part alone: no name labels, no preamble, no notes.
        """.trimIndent()

    private val LoreKind.word: String
        get() = when (this) {
            LoreKind.Place -> "a place"
            LoreKind.Thing -> "a thing"
            LoreKind.Group -> "a group"
            LoreKind.Lore -> "lore"
        }

    private val CUE = Regex("""\[\[[^\]]*]]""")
    private val TAG = Regex("""<\s*/?\s*you\s*>""", RegexOption.IGNORE_CASE)
    private val PARAGRAPHS = Regex("""\s*\n\s*""")
    private const val SOMEONE = "someone"
}
