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
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Voice

/**
 * Ensemble mode's own prompts, every one of them: a character's line, a character's action, and the narrator's
 * outcome. Nothing is shared with the single narrator's request, and the story's AI instructions are not sent: they
 * are written for a narrator writing whole beats. What a story is lives in its plot essentials and cards, which are.
 *
 * Every request has one shape, so a model meets nothing it must work out: a short system prompt saying whose moves
 * it writes and how; then, most lasting first and most pressing last, who that is, the world, who is here, the story
 * as they know it, the player's notes, and the one thing to write now. The story reads as the player reads it, in
 * the second person; whatever is not in a request, its writer does not know.
 *
 * - A character is sent their own whole card, secret included, and of anyone else only their name and looks: what
 *   anyone can see. Their story is only the beats they perceived.
 * - A line, an action and an outcome each have their own system prompt, opening on the one form to write and showing
 *   it, and the request ends on that form again: what comes first and last is what a model follows. Only a line's
 *   request carries how anyone talks; an action's and an outcome's would only invite speech.
 * - The narrator is sent every card in the scene but its secret and voice, since how a result lands depends on bodies, places
 *   and what holds whom, and the whole story but the player's thoughts. It is told how each attempt went: the dice
 *   decided, not it.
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
        val history = recent(Perceived.by(self.id, before).map(EnsembleText(setup)::of))
        val others = listOfNotNull(setup.protagonist) + setup.cast.filter { it.id in cue.scene && it.id != self.id }
        val user = listOfNotNull(
            CardText.entry(if (cue.act == Act.Say) self else self.copy(voice = Voice())),
            world(setup, history),
            others.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$HERE\n") { "- ${looks(it)}" },
            history?.let { "What $name saw and heard:\n$it" },
            notes(story, ask),
            rejected?.let { rejection(it, ask) },
            when (cue.act) {
                Act.Say -> say(name)
                Act.Do -> doing(name)
                else -> error("A character says or does")
            },
        ).joinToString("\n\n")
        val system = when (cue.act) {
            Act.Say -> lineSystem(name, playerName(setup))
            else -> actionSystem(name, playerName(setup))
        }
        return listOf(ChatMessage.System(system), ChatMessage.User(user))
    }

    private fun narrator(
        story: Story,
        before: List<Beat>,
        cue: Cue,
        ask: BeatAsk,
        rejected: String?,
    ): List<ChatMessage> {
        val setup = story.setup
        val text = EnsembleText(setup)
        val history = recent(Perceived.byNarrator(before).map(text::of))
        val here = listOfNotNull(setup.protagonist) + setup.cast.filter { it.id in cue.scene }
        val user = listOfNotNull(
            world(setup, history),
            here.joinToString("\n\n", prefix = "$HERE\n") {
                CardText.entry(it.copy(secret = Secret.None, voice = Voice()))
            }
                .takeIf { here.isNotEmpty() },
            history?.let { "$SO_FAR\n$it" },
            notes(story, ask),
            rejected?.let { rejection(it, ask) },
            results(cue, Attempts.since(before), text),
            lead(ask.lead),
            WHAT_HAPPENS,
        ).joinToString("\n\n")
        return listOf(ChatMessage.System(narratorSystem(playerName(setup))), ChatMessage.User(user))
    }

    /** What anyone can see of [person]: their name, and how they look. */
    private fun looks(person: Character): String = listOfNotNull(
        EnsembleText.nameOf(person),
        person.features.takeIf { it.isNotEmpty() }?.joinToString(" ") { it.text },
    ).joinToString(": ")

    /** The world as the player wrote it, the places and things the story has named, and the limits. */
    private fun world(setup: StorySetup, history: String?): String {
        val said = history.orEmpty().lowercase()
        val lore = setup.lore.filter { card -> card.keys().any { said.occurrences(it) > 0 } }
        return listOfNotNull(
            setup.essentials.takeIf(String::isNotEmpty)?.let { "$WORLD\n$it" },
            lore.takeIf { it.isNotEmpty() }?.joinToString("\n\n", prefix = "$PLACES\n") { CardText.entry(it) },
            LimitsInstructions.of(setup.limits).joinToString("\n", prefix = "$LIMITS\n") { "- $it" },
        ).joinToString("\n\n")
    }

    /** The latest of [paragraphs], whole, back from the newest while they fit; `null` when there are none. */
    private fun recent(paragraphs: List<String>): String? {
        var left = EnsembleRules.HISTORY_TOKENS
        val kept = ArrayDeque<String>()
        for (paragraph in paragraphs.asReversed()) {
            val cost = ContextRules.tokens(paragraph) + 1
            if (cost > left) break
            left -= cost
            kept.addFirst(paragraph)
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

    /**
     * How each attempt went, one line each, the attempt as the story told it and then its result, and what breaks in.
     * [attempts] are the beats the rolls were made for, in the same order.
     */
    private fun results(cue: Cue, attempts: List<Beat>, text: EnsembleText): String? {
        var next = 0
        val lines = cue.rolls.map { roll ->
            if (roll.result == Roll.Result.Interruption) return@map INTERRUPTION
            val attempt = attempts.getOrNull(next++)?.let(text::of) ?: who(roll.by, text)
            "- $attempt (${result(roll.result)})"
        }
        return lines.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "$HOW_IT_WENT\n")
    }

    private fun who(by: Actor?, text: EnsembleText): String = when (by) {
        is Actor.Person -> "${text.name(by)}'s attempt."
        else -> "Your attempt."
    }

    private fun result(result: Roll.Result): String = when (result) {
        Roll.Result.Success -> "it works"
        Roll.Result.Partial -> "it partly works: only some of the way, or at a cost"
        Roll.Result.Failure -> "it fails, and the failure changes something"
        Roll.Result.Interruption -> error("Something breaking in is nobody's attempt")
    }

    private fun lead(lead: BeatLead): String? = when (lead) {
        BeatLead.People, BeatLead.SomethingHappens -> null
        BeatLead.DescribeScene ->
            "Then show the scene as it stands, plainly: where everyone is and what can be seen. Nothing new happens."
        BeatLead.TimePasses ->
            "Then let time pass to the next moment worth playing, in a sentence, and say where things stand."
    }

    /** What the cast calls the player's character, who is "you" in the story. */
    private fun playerName(setup: StorySetup): String =
        setup.protagonist?.let(EnsembleText::nameOf) ?: "the player's character"

    /** Who [name] is and how they know what they know: the same for their lines and their actions. */
    private fun knowing(name: String, player: String): String =
        "The story is told to $player in the second person: \"you\" in the story is $player. Write only $name, " +
            "and only from what $name knows: who $name is, the world, and what $name saw and heard, all below. " +
            "Whatever $name was not there for, $name does not know, and from where $name is, at $name's size, " +
            "$name may not have seen or heard all of what is told. $name understands things only as $name would, " +
            "and acts on that, mistakes included. Feelings carry on from the latest moment: nothing calms down " +
            "unless something calmed it. Plain words. No smells, no weather, no metaphors."

    private fun lineSystem(name: String, player: String): String =
        "You write what $name says aloud, one line at a time. ${knowing(name, player)}\n\n" +
            "A line is $name thinking out loud by $name's own logic, sure of it however wrong, and landing it on " +
            "someone: a verdict, a rule, a demand with $name's reason for it, a question that corners them. Played " +
            "straight, never a wink, and never only a reaction to what just happened. As long or short as it " +
            "needs.\n\n" +
            "Your answer is only the words $name says, in double quotes: no name before them, no \"$name says\", " +
            "no action, no tone of voice. What $name does is written by someone else.\n\n" +
            "The form, from other stories, in other voices:\n" +
            "\"If the ghost wanted us gone it would have broken the good plate. It broke the ugly one. It is on " +
            "our side.\"\n" +
            "\"Nobody touches the cake until we know who licked the knife. I am not saying it was you. I am saying " +
            "the knife.\""

    private fun actionSystem(name: String, player: String): String =
        "You write what $name does, one action at a time. ${knowing(name, player)}\n\n" +
            "Your answer is one or two sentences of what $name does, under 40 words, in the present tense, " +
            "starting with \"$name\". $name says nothing in them: no words in quotes, no \"says\", \"asks\" or " +
            "\"calls\". What $name says is written by someone else. Write the attempt only, not whether it works.\n\n" +
            "The form, from other stories:\n" +
            "Maren snatches the lantern off its hook and runs for the stairs.\n" +
            "Ilse shoves the cart across the doorway, wedging it under the handle."

    private fun say(name: String): String =
        "$name's next line: what $name makes of this, by $name's own logic, said to someone and landing on " +
            "something they have to answer. Only the words $name says, in double quotes, nothing else:"

    private fun doing(name: String): String =
        "$name's next action: an attempt at something $name wants right now that changes the scene. $name moves, " +
            "takes, opens, blocks, pulls, hits or leaves; not a look, a pose, a feeling or waiting, and not " +
            "something $name already did here. Only what $name does, nothing said aloud:"

    private fun narratorSystem(player: String): String =
        "You tell what happens when attempts land, in a story told to $player in the second person: \"you\" is " +
            "$player. The results are already decided below: show each through what happens, never by naming it, " +
            "and let failure and harm stick. Physical results only: who ends up where, what breaks, opens, falls " +
            "or is caught. Bodies keep their size and reach. Never decide what $player does, says or feels. No " +
            "smells, no weather, no metaphors.\n\n" +
            "Your answer is one to three plain sentences of what happens. Nobody speaks in them: no words in " +
            "quotes, no \"says\". Everyone's lines are written by someone else.\n\n" +
            "The form, from another story:\n" +
            "The latch gives and the door swings into the dark. Ilse is through before it stops; Maren's sleeve " +
            "catches on the hinge and tears."

    private const val HERE = "Here now:"
    private const val WORLD = "The world:"
    private const val PLACES = "Places and things:"
    private const val LIMITS = "Limits:"
    private const val SO_FAR = "The story so far:"
    private const val NOTE = "The player's note, not part of the story:"
    private const val DIRECTION = "The player's direction for this turn, not part of the story:"
    private const val REJECTED = "The player turned down this version:"
    private const val WHY = "What to change, in the player's words:"
    private const val WRITE_ANOTHER = "Write a different one."
    private const val HOW_IT_WENT = "How it went, already decided:"
    private const val INTERRUPTION =
        "- Then something from outside the scene breaks in: an arrival, a noise, an accident, grown out of what the " +
            "story has set up. It is new, and it demands a reaction."
    private const val WHAT_HAPPENS = "What happens, in one to three sentences, with nobody speaking:"
}
