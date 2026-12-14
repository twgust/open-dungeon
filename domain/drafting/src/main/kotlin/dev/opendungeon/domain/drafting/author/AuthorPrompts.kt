package dev.opendungeon.domain.drafting.author

import dev.opendungeon.domain.drafting.ActionText
import dev.opendungeon.domain.drafting.BeatAsk
import dev.opendungeon.domain.drafting.BeatLead
import dev.opendungeon.domain.drafting.ContextRules
import dev.opendungeon.domain.drafting.DefaultAssembleContext
import dev.opendungeon.domain.drafting.LimitsInstructions
import dev.opendungeon.domain.drafting.Narrator
import dev.opendungeon.domain.drafting.StoryCards
import dev.opendungeon.domain.drafting.StoryPast
import dev.opendungeon.domain.drafting.WordWindow
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StorySetup

/**
 * The prompts of an authored beat: the reader's, the author's, the editor's and the narrator's.
 *
 * The planners read the whole world, every card with its secrets included, since what is hidden from the player is
 * often what a surprise grows from. The narrator reads only the plan, the cards it names and enough of the latest story
 * to carry the voice on: it is told what happens and only writes it, so it has nothing left to fill in from habit.
 */
internal object AuthorPrompts {

    /** The reader reads the story alone: what the player asks of the beat is the author's, not the reader's. */
    fun read(story: Story, upTo: Int): List<ChatMessage> = listOf(
        ChatMessage.System(READ),
        ChatMessage.User(listOf(world(story, upTo), READ_ASK).joinToString(BREAK)),
    )

    fun imagine(story: Story, upTo: Int, ask: BeatAsk, situation: SituationPayload, seed: Seed?): List<ChatMessage> =
        listOf(
            ChatMessage.System(IMAGINE),
            ChatMessage.User(
                listOfNotNull(
                    world(story, upTo),
                    situationText(situation),
                    expectedText(situation),
                    asked(story, upTo, ask),
                    seed?.let { "$SEED\n${it.text}" } ?: NO_SEED,
                    IMAGINE_ASK,
                ).joinToString(BREAK),
            ),
        )

    fun judge(
        story: Story,
        upTo: Int,
        ask: BeatAsk,
        situation: SituationPayload,
        ideas: List<IdeaPayload>,
    ): List<ChatMessage> = listOf(
        ChatMessage.System(JUDGE),
        ChatMessage.User(
            listOfNotNull(
                world(story, upTo),
                situationText(situation),
                expectedText(situation),
                asked(story, upTo, ask),
                ideas.mapIndexed { index, idea -> "${index + 1}. ${ideaText(idea)}" }
                    .joinToString("\n\n", prefix = "$IDEAS\n"),
                JUDGE_ASK,
            ).joinToString(BREAK),
        ),
    )

    fun tell(story: Story, upTo: Int, idea: IdeaPayload): List<ChatMessage> {
        val actions = actions(story, upTo)
        val plan = planText(idea)
        val past = StoryPast.fit(
            actions = actions.dropLast(1),
            passages = emptyList(),
            beats = story.beats,
            room = AuthorRules.TELLING_HISTORY_TOKENS,
            summaryShare = 0,
        )
        val pacing = DefaultAssembleContext.pacing(WordWindow.of(story.style.length).target)
        val note = listOfNotNull(story.style.note, pacing).joinToString(" ")
        val text = listOfNotNull(
            essentials(story),
            StoryCards.section(withoutSecrets(story.setup), actions + plan, AuthorRules.TELLING_CARD_TOKENS),
            past.history,
            "[Author's note: $note]",
            actions.last(),
            plan,
        ).joinToString(BREAK)
        return listOf(ChatMessage.System(Narrator.instructions(story.setup.instructions)), ChatMessage.User(text))
    }

    /**
     * [setup] with every secret taken off its cards, for the narrator: a secret shapes a beat only where the plan uses
     * it, and then the plan says how much of it shows.
     */
    private fun withoutSecrets(setup: StorySetup): StorySetup = setup.copy(
        protagonist = setup.protagonist?.copy(secret = Secret.None),
        cast = setup.cast.map { it.copy(secret = Secret.None) },
    )

    /** The story's first [upTo] beats, each as the narrator reads it. */
    private fun actions(story: Story, upTo: Int): List<String> = story.beats.subList(0, upTo).map(ActionText::of)

    /** What is always true, everyone and everything on a card, and the story so far, as the planners read it. */
    private fun world(story: Story, upTo: Int): String {
        val cards = StoryCards.cards(story.setup).map { it.entry }.filter(String::isNotEmpty)
        val past = StoryPast.fit(
            actions = actions(story, upTo),
            passages = story.chronicle.current(story.beats.subList(0, upTo)),
            beats = story.beats,
            room = AuthorRules.PLANNING_HISTORY_TOKENS,
            summaryShare = AuthorRules.PLANNING_HISTORY_TOKENS,
        )
        return listOfNotNull(
            essentials(story),
            cards.takeIf { it.isNotEmpty() }?.joinToString(BREAK, prefix = "$CARDS\n"),
            past.summary,
            past.history,
        ).joinToString(BREAK)
    }

    /** The essentials, the player's character and the limits, which hold for every beat. */
    private fun essentials(story: Story): String = listOfNotNull(
        story.setup.essentials.takeIf(String::isNotEmpty),
        story.setup.protagonist?.let(CardText::entry)?.takeIf(String::isNotEmpty)
            ?.let { "${DefaultAssembleContext.YOU}\n$it" },
        LimitsInstructions.of(story.setup.limits).joinToString("\n", prefix = "${DefaultAssembleContext.LIMITS}\n") {
            "- $it"
        },
    ).joinToString(BREAK)

    /**
     * What the player asks of this beat: the standing note, what it leads with, their direction, and, for a beat
     * written again, every version they have seen of it, so the next is another idea and not the same in other words.
     */
    private fun asked(story: Story, upTo: Int, ask: BeatAsk): String? {
        val shown = (ask as? BeatAsk.Again)?.let {
            story.beats.getOrNull(upTo)
        }?.let { it.takes.ifEmpty { listOf(it.text) } }
        return listOfNotNull(
            story.style.note?.let { "$NOTE $it" },
            lead(ask.lead),
            ask.guide?.let { "$DIRECTION $it" },
            (ask as? BeatAsk.Again)?.reason?.let { "$REASON $it" },
            shown?.takeIf { it.isNotEmpty() }?.joinToString("\n\n", prefix = "$SHOWN\n"),
        ).takeIf { it.isNotEmpty() }?.joinToString(BREAK)
    }

    private fun lead(lead: BeatLead): String? = when (lead) {
        BeatLead.People -> null
        BeatLead.SomethingHappens -> "$LEAD ${DefaultAssembleContext.SOMETHING_HAPPENS}"
        BeatLead.DescribeScene -> "$LEAD ${DefaultAssembleContext.DESCRIBE_SCENE}"
        BeatLead.TimePasses -> "$LEAD ${DefaultAssembleContext.TIME_PASSES}"
    }

    private fun situationText(situation: SituationPayload): String = buildList {
        add("$SITUATION\nWhere \"you\" are: ${situation.you}")
        if (situation.people.isNotEmpty()) {
            add(
                situation.people.joinToString("\n", prefix = "People:\n") {
                    "- ${it.name} (${it.whereabouts}). Wants: ${it.wants}. Knows of \"you\": ${it.knowsOfYou}. " +
                        "Doing: ${it.doing}."
                },
            )
        }
        if (situation.threads.isNotEmpty()) {
            add(
                situation.threads.joinToString("\n", prefix = "Open threads:\n") {
                    "- ${it.tension} (${it.playerStance})"
                },
            )
        }
        if (situation.planted.isNotEmpty()) {
            add(situation.planted.joinToString("\n", prefix = "Established, not yet mattered:\n") { "- ${it.detail}" })
        }
        situation.attempt.takeIf(String::isNotBlank)?.let { add("The player's attempt: $it") }
    }.joinToString("\n\n")

    private fun expectedText(situation: SituationPayload): String? =
        situation.expected.filter(String::isNotBlank).takeIf { it.isNotEmpty() }
            ?.joinToString("\n", prefix = "$EXPECTED\n") { "- $it" }

    private fun ideaText(idea: IdeaPayload): String = listOf(
        "Answer: ${idea.answer}",
        "Happens: ${idea.happens}",
        "Because: ${idea.because}",
        "Who acts and why: ${idea.actors}",
        "\"You\" perceive: ${idea.perceived}",
        "Left unexplained: ${idea.unsaid}",
    ).joinToString("\n")

    /** The plan as the narrator is handed it, last, where a model follows most. */
    private fun planText(idea: IdeaPayload): String = listOf(
        "[THE AUTHOR'S PLAN FOR THIS REPLY. Write it, and only it:",
        "How the world answers the player: ${idea.answer}",
        "What happens: ${idea.happens}",
        "What \"you\" perceive, from where \"you\" are: ${idea.perceived}",
        "Why people act (for you to write them truly; never state it): ${idea.actors}",
        "Leave unexplained, so the player can work it out: ${idea.unsaid}",
        TELL_RULES,
    ).joinToString("\n", postfix = "]")

    private const val BREAK = "\n\n"

    private const val CARDS = "Everyone and everything on a card:"
    private const val SITUATION = "The situation, as the reader laid it out:"
    private const val EXPECTED =
        "What most stories would bring next here (steer clear of these and anything like them):"
    private const val SEED = "Your seed, something this story has established:"
    private const val NO_SEED = "You have no seed: the story has set up little yet, so grow it from whatever it has."
    private const val IDEAS = "The ideas:"
    private const val NOTE = "The player's standing note:"
    private const val LEAD = "The player asks this beat to:"
    private const val DIRECTION = "The player's direction for this beat:"
    private const val REASON = "What the player wanted different:"
    private const val SHOWN = "Versions of this beat the player has seen and turned down (bring something else):"

    private val READ =
        """
        You read an interactive story told in the second person, where the player plays "you", and lay out the situation as it stands right now, before its next beat is planned.
        Report only what the story and its cards establish, or what follows directly from them. Never invent.
        People who matter include those the story's world implies but never showed, such as someone's owner, family or neighbours. Each knows only what they have seen, heard or been told: a stranger knows nothing of "you".
        Say how the player has treated each open thread, as their turns show it.
        Mark everything the last few beats brought up as recent.
        Then name the developments most stories would bring next here: the obvious, familiar moves, so they can be avoided.
        """.trimIndent()

    private val READ_ASK = "Lay out the situation now. Name ${AuthorRules.EXPECTED} expected developments."

    private val IMAGINE =
        """
        You are the author of an interactive story told in the second person, where the player plays "you". You decide what happens in the next beat; a narrator will write it.
        Aim for a development the player does not see coming, which afterwards they can trace back to something already established: "oh, it must be because of that". Surprise first, explanation second, and never surprise for its own sake.
        - Grow it from your seed: ask what it would plausibly cause now, through people acting on their own wants and on what they themselves know.
        - Every link from what is established to what happens must already be in the story or follow directly from it. Add no new fact that makes it possible.
        - People act from their own view. Nobody knows or cares about "you" unless the story gave them a reason, and the world does not arrange itself around "you": things happen where they would happen, whether or not "you" are there to see.
        - Answer the player's attempt first, as the world would, success or failure as it warrants.
        - Never decide what "you" do, say, think or feel.
        - Steer clear of the expected developments, and of anything like them.
        - Keep to the story's tone and scale.
        """.trimIndent()

    private val IMAGINE_ASK = "Give ${AuthorRules.IDEAS_PER_SEED} different ideas."

    private val JUDGE =
        """
        You edit an interactive story told in the second person, where the player plays "you". Check each idea for its next beat strictly against the story as established.
        - Grounded: every link from what is established to what happens is already in the story or follows directly from it. An idea that needs a convenient new fact (a door left open, a sound that carries, someone who happens to know) is not grounded.
        - In character: everyone who acts does so from their own wants and from what they themselves know, not from what the story or the player knows.
        - Leaves "you" free: it decides nothing for "you", and nothing turns toward "you" without a reason inside the story.
        - Surprise: compared with the expected developments, would a reader have seen it coming?
        - Hindsight: once it has happened, can the player trace it back to what was established?
        """.trimIndent()

    private const val JUDGE_ASK = "Judge every idea."

    private const val TELL_RULES =
        "Tell it in the story's own voice. What \"you\" do not perceive may be told by the narrator, plainly, but " +
            "never as something \"you\" see or hear, and never turned toward \"you\" as something to act on. Decide " +
            "nothing for \"you\"."
}
