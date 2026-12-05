package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.ContextRules
import dev.opendungeon.domain.drafting.LimitsInstructions
import dev.opendungeon.domain.drafting.keys
import dev.opendungeon.domain.drafting.occurrences
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.Cue
import dev.opendungeon.domain.story.Roll
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup

/**
 * Ensemble mode's own prompts, every one of them: a character's line, a character's action, and the narrator's
 * outcome. Nothing here is shared with the single narrator's request, so either can be tuned alone.
 *
 * Each move is written from short app-owned instructions and only what its writer may know: a character, only the
 * beats it perceived and the parts of others anyone can see; the narrator, everything but the player's thoughts.
 */
internal object EnsemblePrompts {

    /** The request for [cue], the move after [story]'s first [upTo] beats, as [ask] asks for it. */
    fun messages(story: Story, upTo: Int, cue: Cue, ask: BeatAsk): List<ChatMessage> {
        val before = story.beats.subList(0, upTo)
        val rejected = (ask as? BeatAsk.Again)?.let { story.beats.getOrNull(upTo)?.text }
        return when (val by = cue.by) {
            is Actor.Person -> character(story, before, cue, by, ask, rejected)
            Actor.Narrator -> narrator(story, before, cue, ask, rejected)
            Actor.Player -> error("The player's moves are the player's to write")
        }
    }

    private fun character(
        story: Story,
        before: List<Beat>,
        cue: Cue,
        by: Actor.Person,
        ask: BeatAsk,
        rejected: String?,
    ): List<ChatMessage> {
        val setup = story.setup
        val self = setup.cast.firstOrNull { it.id == by.id } ?: error("Only the cast moves")
        val name = EnsembleText.nameOf(self)
        val text = EnsembleText(setup, EnsembleText.Player.named(EnsembleText.playerName(setup)))
        val perceived = Perceived.by(self.id, before)
        val history = recent(perceived.map(text::of))
        val others = listOfNotNull(setup.protagonist) + setup.cast.filter { it.id in cue.scene && it.id != self.id }
        val user = listOfNotNull(
            "$WHO_YOU_ARE\n${CardText.entry(self)}",
            others.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$WITH_YOU\n") { "- ${seen(it)}" },
            world(setup, history),
            history?.let { "${saw(name)}\n$it" },
            notes(story, ask),
            rejected?.let { rejection(it, ask) },
            when (cue.act) {
                Act.Say -> say(name)
                Act.Do -> doing(name, lately(self, perceived, text))
                else -> error("A character says or does")
            },
        ).joinToString("\n\n")
        return listOf(ChatMessage.System(characterSystem(name)), ChatMessage.User(user))
    }

    private fun narrator(
        story: Story,
        before: List<Beat>,
        cue: Cue,
        ask: BeatAsk,
        rejected: String?,
    ): List<ChatMessage> {
        val setup = story.setup
        val text = EnsembleText(setup, EnsembleText.Player.You)
        val history = recent(Perceived.byNarrator(before).map(text::of))
        val present = setup.cast.filter { it.id in cue.scene }
        val user = listOfNotNull(
            setup.protagonist?.let { "$THE_PLAYER\n${seen(it)}" },
            present.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$HERE\n") { "- ${seen(it)}" },
            world(setup, history),
            history?.let { "$SO_FAR\n$it" },
            notes(story, ask),
            rejected?.let { rejection(it, ask) },
            results(cue, text),
            lead(ask.lead),
            WRITE_OUTCOME,
        ).joinToString("\n\n")
        return listOf(ChatMessage.System(NARRATOR_SYSTEM), ChatMessage.User(user))
    }

    /** What anyone can see of [person]: who they are and how they look, never what they want or hide. */
    private fun seen(person: Character): String = listOfNotNull(
        EnsembleText.nameOf(person),
        person.role?.takeIf { person.name != null },
        person.features.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text },
    ).joinToString(". ")

    /** The world, the limits, and the lore named in [history]. */
    private fun world(setup: StorySetup, history: String?): String {
        val said = history.orEmpty().lowercase()
        val lore = setup.lore.filter { card -> card.keys().any { said.occurrences(it) > 0 } }
        return listOfNotNull(
            setup.essentials.takeIf(String::isNotEmpty)?.let { "$WORLD\n$it" },
            lore.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$LORE\n") { "- ${CardText.entry(it)}" },
            LimitsInstructions.of(setup.limits).joinToString("\n", prefix = "$LIMITS\n") { "- $it" },
        ).joinToString("\n\n")
    }

    /** The latest of [lines], whole, back from the newest while they fit; `null` when there are none. */
    private fun recent(lines: List<String>): String? {
        var left = EnsembleRules.HISTORY_TOKENS
        val kept = ArrayDeque<String>()
        for (line in lines.asReversed()) {
            val cost = ContextRules.tokens(line) + 1
            if (cost > left) break
            left -= cost
            kept.addFirst(line)
        }
        return kept.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }

    /** The player's standing note and their direction for this turn, which are not part of the story. */
    private fun notes(story: Story, ask: BeatAsk): String? = listOfNotNull(
        story.style.note?.let { "$NOTE $it" },
        ask.guide?.let { "$DIRECTION $it" },
    ).takeIf { it.isNotEmpty() }?.joinToString("\n")

    private fun rejection(text: String, ask: BeatAsk): String {
        val reason = (ask as? BeatAsk.Again)?.reason
        return "$REJECTED\n$text\n${reason?.let { "$WHY $it" } ?: WRITE_ANOTHER}"
    }

    /** [self]'s own latest actions among what they perceived, newest last, to keep from repeating. */
    private fun lately(self: Character, perceived: List<Beat>, text: EnsembleText): List<String> = perceived
        .filter { it.cue?.by == Actor.Person(self.id) && it.cue?.act == Act.Do }
        .takeLast(EnsembleRules.OWN_ACTIONS)
        .map(text::of)

    /** The dice as the narrator must tell them, one line per attempt, and what breaks in. */
    private fun results(cue: Cue, text: EnsembleText): String? {
        val lines = cue.rolls.map { roll ->
            val who = when (val by = roll.by) {
                is Actor.Person -> text.name(by)
                Actor.Player -> "Your attempt"
                Actor.Narrator, null -> null
            }
            when (roll.result) {
                Roll.Result.Success -> "- $who: it works."
                Roll.Result.Partial -> "- $who: it partly works. It gets some of the way, or it works at a cost."
                Roll.Result.Failure -> "- $who: it fails, and the failure changes something."
                Roll.Result.Interruption ->
                    "- Then something from outside the scene breaks in: an arrival, a noise, an accident, grown out " +
                        "of what the story has set up. It is new, and it demands a reaction."
            }
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$HOW_IT_WENT\n")
    }

    private fun lead(lead: BeatLead): String? = when (lead) {
        BeatLead.People, BeatLead.SomethingHappens -> null
        BeatLead.DescribeScene ->
            "Then show the scene as it stands now, in plain terms: where everyone is and what can be seen. " +
                "Nothing new happens."
        BeatLead.TimePasses ->
            "Then let time pass to the next moment worth playing, in a sentence, and say where things stand."
    }

    private fun characterSystem(name: String): String =
        "You are $name in a story told one short move at a time. You know only what is written here: what $name " +
            "saw, heard and was told. Anything $name was not there for, $name does not know. $name understands " +
            "the situation only as $name would, at $name's age and with $name's nature, and acts on that " +
            "understanding, mistakes included. Feelings carry on from the latest moment: nothing calms down " +
            "unless something calmed it. Plain words. No smells, no weather, no metaphors."

    private fun say(name: String): String =
        "Write only what $name says aloud next: one line, in double quotes, under 30 words, as $name would " +
            "really put it. No narration, no actions, nothing around the quotes.\n\n$name says:"

    private fun doing(name: String, lately: List<String>): String {
        val done = lately.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$name did these lately:\n") {
            "- $it"
        }
        return listOfNotNull(
            done,
            "Write only what $name does next, in one or two sentences, present tense, starting with \"$name\". It " +
                "is an attempt to get something $name wants right now, and it changes the scene: $name moves, " +
                "takes, opens, blocks, pulls, hits, leaves or calls out. Not a look, a pose, a feeling or " +
                "waiting. Write the attempt only, not whether it works." +
                (if (done != null) " Do something different from what $name did lately." else ""),
            "What $name does:",
        ).joinToString("\n\n")
    }

    private const val NARRATOR_SYSTEM: String =
        "You narrate only what happens as a result of what was just attempted, in one to three plain sentences, " +
            "in the second person for the player's character, \"you\". The dice already decided each result: tell " +
            "it exactly so. Physical results only: who ends up where, what breaks, opens, falls or is caught. " +
            "Nobody speaks. Do not decide what \"you\" do, say or feel. Nothing undoes itself. No smells, no " +
            "weather, no metaphors."

    private const val WHO_YOU_ARE = "Who you are:"
    private const val WITH_YOU = "Also here, as anyone can see them:"
    private const val THE_PLAYER = "The player's character, \"you\":"
    private const val HERE = "Also here:"
    private const val WORLD = "The world:"
    private const val LORE = "Places and things:"
    private const val LIMITS = "Limits:"
    private const val SO_FAR = "The story so far, oldest first:"
    private const val NOTE = "The player's standing note, not part of the story:"
    private const val DIRECTION = "The player's direction for this turn, not part of the story:"
    private const val REJECTED = "The player turned down this version:"
    private const val WHY = "What to change, in the player's words:"
    private const val WRITE_ANOTHER = "Write a different one."
    private const val HOW_IT_WENT = "How it went:"
    private const val WRITE_OUTCOME = "What happens:"

    private fun saw(name: String) = "What $name saw and heard, oldest first:"
}
