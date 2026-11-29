package dev.opendungeon.tools.continuity.beats

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.LedgerRepository
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Hearers
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.StorageError
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.Telling
import dev.opendungeon.domain.story.Told
import dev.opendungeon.domain.story.TurnMode
import dev.opendungeon.tools.continuity.scenario.CastId
import dev.opendungeon.tools.continuity.scenario.CastMember
import dev.opendungeon.tools.continuity.scenario.Passage
import dev.opendungeon.tools.continuity.scenario.Probe
import dev.opendungeon.tools.continuity.scenario.Scenario
import dev.opendungeon.tools.continuity.scenario.ScriptedTurn
import dev.opendungeon.tools.continuity.scenario.TurnId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import dev.opendungeon.domain.ledger.Fact as LedgerFact
import dev.opendungeon.domain.ledger.FactId as LedgerFactId

/**
 * A scenario as the app holds a story in play: its setup and beats, each told part by part with who perceived it,
 * and a ledger with the scenario's hand-written facts and who knows them. It is what a perfect reader would have
 * built, so a beat the app writes from it tests the writing alone, not the reading.
 */
internal class ScenarioStory(private val scenario: Scenario) {

    private val id = StoryId(scenario.id)

    /** The story right after [probe]'s turn, with [action] as the player's next turn, taken as [mode]. */
    fun at(probe: Probe, action: String, mode: TurnMode = TurnMode.Do): Story {
        val upTo = scenario.turns.indexOfFirst { it.id == probe.after }
        require(upTo >= 0) { "${probe.id} follows no turn" }
        val beats = scenario.turns.take(upTo + 1).flatMapIndexed { index, turn -> beats(turn, opening = index == 0) }
        return Story(
            id = id,
            setup = setup(),
            beats =
                beats + Beat(BeatId("${probe.id}-turn"), Beat.Kind.Turn, action, mode),
        )
    }

    /** The scenario's record of who knows what, as ledger ops: every fact, scene and telling, read perfectly. */
    val ledgers: LedgerRepository = object : LedgerRepository {
        private val log = ops()

        override fun log(story: StoryId): Flow<List<LedgerOp>> = flowOf(if (story == id) log else emptyList())

        override suspend fun append(story: StoryId, ops: List<LedgerOp>) = refused()

        override suspend fun reread(story: StoryId, beat: BeatId, ops: List<LedgerOp>) = refused()

        override suspend fun replace(story: StoryId, ops: List<LedgerOp>) = refused()

        override suspend fun forget(story: StoryId, beats: Set<BeatId>) = refused()

        private fun refused(): Outcome<Unit, StorageError> = error("A scenario's ledger is read, never written")
    }

    private fun setup() = StorySetup(
        protagonist = scenario.protagonist.character(),
        premise = Phrase.Own(scenario.premise),
        cast = scenario.cast.map { it.character() },
    )

    private fun CastMember.character() = Character(CharacterId(id.value), role = sheet, name = name)

    /** A turn as beats: the player's line, told with its thoughts as theirs alone, then the narration that answered. */
    private fun beats(turn: ScriptedTurn, opening: Boolean): List<Beat> = buildList {
        turn.player?.let { line ->
            val told = line.told(turn.thoughts)
            add(Beat(BeatId("${turn.id}-turn"), Beat.Kind.Turn, told.text, TurnMode.Do, tellings = listOf(told)))
        }
        val told = Telling(turn.narration.map { it.told() })
        add(
            Beat(
                narration(turn.id),
                if (opening) Beat.Kind.Opening else Beat.Kind.Narration,
                told.text,
                tellings = listOf(told),
            ),
        )
    }

    /** [this] line cut into what was said or done aloud and the [thoughts] in it, each in its place. */
    private fun String.told(thoughts: List<String>): Telling {
        val parts = mutableListOf<Told>()
        var rest = this
        while (rest.isNotBlank()) {
            val next = thoughts.mapNotNull { thought ->
                rest.indexOf(thought).takeIf { it >= 0 }?.let { it to thought }
            }
                .minByOrNull { it.first }
            if (next == null) {
                parts += Told(rest.trim())
                break
            }
            val (at, thought) = next
            rest.substring(0, at).trim().takeIf(String::isNotEmpty)?.let { parts += Told(it) }
            parts += Told(thought.trim(), Hearers.You)
            rest = rest.substring(at + thought.length)
        }
        return Telling(parts)
    }

    private fun Passage.told() = Told(
        text.trim(),
        when (val only = perceivedBy) {
            null -> Hearers.Present
            else -> Hearers.Only(only.mapTo(HashSet()) { CharacterId(it.value) })
        },
    )

    private fun ops(): List<LedgerOp> = buildList {
        scenario.turns.forEach { turn ->
            add(
                LedgerOp.Scene(
                    OpId("scene-${turn.id}"),
                    Source.Scraper(narration(turn.id)),
                    narration(turn.id),
                    turn.time?.let(::StoryTime),
                    turn.present.mapTo(HashSet()) { CharacterId(it.value) },
                ),
            )
        }
        val replaced = scenario.facts.mapNotNull { fact -> fact.supersededBy?.let { it to fact.id } }.toMap()
        scenario.facts.filterNot { it.check }.forEach { fact ->
            val turn = scenario.turns.first { it.id == fact.establishedIn }
            val at = Moment.At(narration(turn.id))
            val source = Source.Scraper(narration(turn.id))
            val own = LedgerFact(
                id = LedgerFactId(fact.id.value),
                text = fact.text,
                since = at,
                replaces = replaced[fact.id]?.let { LedgerFactId(it.value) },
                audience = if (fact.public) Audience.Public else Audience.Private,
            )
            add(LedgerOp.Establish(OpId("fact-${fact.id}"), source, own))
            if (fact.public) return@forEach
            val knowers = (fact.knownBy ?: turn.present) + scenario.protagonist.id
            knowers.forEach { who -> add(perceive(own.id, who, at, How.Witnessed, source)) }
            fact.toldTo.forEach { telling ->
                val told = narration(telling.at)
                add(perceive(own.id, telling.who, Moment.At(told), How.Told(), Source.Scraper(told)))
            }
        }
    }

    private fun perceive(fact: LedgerFactId, who: CastId, at: Moment, how: How, source: Source): LedgerOp {
        val id = "${fact.value}:${who.value}:${(at as Moment.At).beat.value}"
        return LedgerOp.Perceive(OpId(id), source, Perception(PerceptionId(id), fact, CharacterId(who.value), at, how))
    }

    private fun narration(turn: TurnId) = BeatId(turn.value)
}
