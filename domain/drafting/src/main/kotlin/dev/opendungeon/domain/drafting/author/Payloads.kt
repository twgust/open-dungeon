package dev.opendungeon.domain.drafting.author

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// What the planners of an authored beat answer. Every field is required, so the schemas stay valid for strict
// structured outputs; a list may be empty.

/** The situation as the reader lays it out before a beat: the canvas the beat is painted on. */
@Serializable
@SerialName("Situation")
internal data class SituationPayload(
    val you: String,
    val people: List<PersonPayload>,
    val threads: List<ThreadPayload>,
    val planted: List<DetailPayload>,
    val attempt: String,
    val expected: List<String>,
) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Situation.you" to "Where \"you\" are right now, and what \"you\" can see and hear from there",
            "Situation.people" to
                "Everyone who matters to the situation now, present or not, including people the story's world " +
                "implies but never showed",
            "Situation.threads" to "The open tensions the story has set up",
            "Situation.planted" to "Concrete things the story has established that have not mattered yet",
            "Situation.attempt" to "What the player's last turn tries to do, in one line; empty when it tries nothing",
            "Situation.expected" to
                "The developments most stories would bring next here, the obvious and familiar ones, one line each",
            "Person.name" to "Their name, or what the story calls them",
            "Person.whereabouts" to "Where they are right now",
            "Person.wants" to "What they want right now, in their own eyes",
            "Person.knowsOfYou" to "What they know of \"you\" themselves; a stranger knows nothing",
            "Person.doing" to "What they are doing at this moment, on the page or off it",
            "Person.recent" to "Whether they came up in the last few beats",
            "Thread.tension" to "The tension, in one line",
            "Thread.playerStance" to "How the player has treated it so far: pursued, ignored or turned away from it",
            "Thread.recent" to "Whether it came up in the last few beats",
            "Detail.detail" to "The detail, in one line",
            "Detail.recent" to "Whether it came up in the last few beats",
        )

        val EXAMPLE = SituationPayload(
            you = "In the lighthouse kitchen, by the stove; the window shows the jetty, the storm drowns most sound.",
            people = listOf(
                PersonPayload(
                    name = "Maren Holt",
                    whereabouts = "On the jetty, out of earshot",
                    wants = "To get the mail boat tied up before the tide turns",
                    knowsOfYou = "That you are the new keeper; she has not met you",
                    doing = "Hauling at a mooring line alone",
                    recent = true,
                ),
            ),
            threads = listOf(
                ThreadPayload(
                    tension = "The logbook's last week is torn out",
                    playerStance = "Ignored it",
                    recent = false,
                ),
            ),
            planted = listOf(DetailPayload(detail = "The lamp's spare wick is missing", recent = false)),
            attempt = "Put the kettle on",
            expected = listOf("Maren knocks, soaked, and asks for help", "The storm cuts the power"),
        )
    }
}

@Serializable
@SerialName("Person")
internal data class PersonPayload(
    val name: String,
    val whereabouts: String,
    val wants: String,
    val knowsOfYou: String,
    val doing: String,
    val recent: Boolean,
)

@Serializable
@SerialName("Thread")
internal data class ThreadPayload(val tension: String, val playerStance: String, val recent: Boolean)

@Serializable
@SerialName("Detail")
internal data class DetailPayload(val detail: String, val recent: Boolean)

/** What one seed could cause now, as the author imagines it. */
@Serializable
@SerialName("Ideas")
internal data class IdeasPayload(val ideas: List<IdeaPayload>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Ideas.ideas" to "Different ideas for the next beat, each grown from the seed",
            "Idea.answer" to "How the world answers the player's attempt, as it would: success or failure as warranted",
            "Idea.happens" to "What happens in the beat, concretely, in one or two sentences",
            "Idea.because" to "The established things it follows from, link by link",
            "Idea.actors" to "Who acts, and why, from what each of them wants and knows themselves",
            "Idea.perceived" to
                "What of it \"you\" see or hear from where \"you\" are; the rest only the narrator tells",
            "Idea.unsaid" to "What the beat leaves unexplained, for the player to work out",
        )

        val EXAMPLE = IdeasPayload(
            listOf(
                IdeaPayload(
                    answer = "The kettle boils; the stove's flame gutters as it does.",
                    happens = "The lamp above goes dark mid-sweep, and stays dark.",
                    because = "The spare wick is missing, and the lamp burns through a wick in a week.",
                    actors = "Nobody: the lamp runs out as lamps do.",
                    perceived = "The beam stops crossing the kitchen window.",
                    unsaid = "Where the spare wick went.",
                ),
            ),
        )
    }
}

@Serializable
@SerialName("Idea")
internal data class IdeaPayload(
    val answer: String,
    val happens: String,
    val because: String,
    val actors: String,
    val perceived: String,
    val unsaid: String,
)

/** How the editor judged each idea. */
@Serializable
@SerialName("Verdicts")
internal data class VerdictsPayload(val verdicts: List<VerdictPayload>) {
    companion object {
        val DESCRIPTIONS: Map<String, String> = mapOf(
            "Verdicts.verdicts" to "One verdict for every idea",
            "Verdict.idea" to "The idea's number",
            "Verdict.why" to "What you checked, briefly, before deciding",
            "Verdict.grounded" to
                "Every link from what is established to what happens is already in the story or follows directly " +
                "from it; nothing convenient is added to make it possible",
            "Verdict.inCharacter" to
                "Everyone who acts does so from their own wants and from what they themselves know",
            "Verdict.leavesYouFree" to
                "It decides nothing for \"you\", and nothing turns toward \"you\" without a reason inside the story",
            "Verdict.surprise" to
                "1 to 5: 1 is one of the expected developments or close to one, 5 is what no reader would have predicted",
            "Verdict.hindsight" to
                "1 to 5: once it has happened, how clearly the player can trace it back to what was established; " +
                "5 is \"of course, because of that\"",
        )

        val EXAMPLE = VerdictsPayload(
            listOf(
                VerdictPayload(
                    idea = 1,
                    why = "The missing wick is established; a lamp dying is not expected; nobody bends toward you.",
                    grounded = true,
                    inCharacter = true,
                    leavesYouFree = true,
                    surprise = 4,
                    hindsight = 5,
                ),
            ),
        )
    }
}

@Serializable
@SerialName("Verdict")
internal data class VerdictPayload(
    val idea: Int,
    val why: String,
    val grounded: Boolean,
    val inCharacter: Boolean,
    val leavesYouFree: Boolean,
    val surprise: Int,
    val hindsight: Int,
)
