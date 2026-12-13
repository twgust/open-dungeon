package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.flowOf

internal val RABBIT = StoryId("rabbit")

internal fun story(vararg beats: Beat, chronicle: Chronicle = Chronicle()) =
    Story(RABBIT, StorySetup(), beats.toList(), chronicle = chronicle)

internal val played = story(
    opening("o", "A moving box twitches."),
    turn("t1", "I open it"),
    narration("n1", "A rabbit hybrid shakes inside."),
    turn("t2", "I call her Slippa"),
    narration("n2", "She leans into your hand."),
)

/** A story of [exchanges] after its opening, each told by a passage of [linesEach] lines; the opening is not. */
internal fun toldStory(exchanges: Int, linesEach: Int = 1): Pair<List<Beat>, List<Passage>> {
    val pairs = (1..exchanges).map { listOf(turn("t$it"), narration("n$it")) }
    val beats = listOf(opening("o")) + pairs.flatten() + turn("end")
    val told = pairs.map { pair ->
        val name = pair.first().id.value
        Passage(PassageId(name), List(linesEach) { "Line $name.$it" }, pair.map(Beat::id), Passage.fingerprintOf(pair))
    }
    return beats to told
}

internal fun InMemoryStories.current(): List<Passage> = stored(RABBIT)!!.let { it.chronicle.current(it.beats) }

internal fun InMemoryStories.lines(): List<String> = current().flatMap(Passage::lines)

internal val Summarizer = ResolveSummaryModel { flowOf(SummaryModel(aiModel("acme/storyteller"), chosen = false)) }

internal class CountingIds : IdGenerator {
    private var next = 0

    override fun next(): String = "p${++next}"
}

/**
 * Reads each part as "Read <beat ids>.", as many lines as asked up to [linesEach], failing those that start at
 * [failing]; folds as "Fold of <lines>.". [answer] stands in for what is read, when set.
 */
internal class FakeChronicler(
    var failing: Set<String> = emptySet(),
    private val linesEach: Int = 1,
    private val during: suspend (part: List<Beat>) -> Unit = {},
    private val answer: ((List<Beat>) -> List<String>)? = null,
) : Chronicler {
    val earlier = mutableListOf<List<String>>()
    val foldEarlier = mutableListOf<List<String>>()
    val mosts = mutableListOf<Int>()
    val marks = mutableListOf<Boolean>()
    val parts = mutableListOf<List<String>>()
    val models = mutableListOf<AiModel>()
    var folds = 0

    override suspend fun read(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        part: List<Beat>,
        most: Int,
        marked: Boolean,
        model: AiModel,
    ): Outcome<List<String>, DraftingError> {
        this.earlier += earlier
        mosts += most
        marks += marked
        parts += part.map { it.id.value }
        models += model
        during(part)
        if (part.first().id.value in failing) return Outcome.Failure(DraftingError.Unusable)
        answer?.let { return Outcome.Success(it(part)) }
        val line = part.joinToString(" ", prefix = "Read ", postfix = ".") { it.id.value }
        return Outcome.Success(List(minOf(linesEach, most)) { if (it == 0) line else "$line ($it)" })
    }

    override suspend fun fold(
        story: StoryId,
        setup: StorySetup,
        earlier: List<String>,
        lines: List<String>,
        model: AiModel,
    ): Outcome<String, DraftingError> {
        folds++
        foldEarlier += earlier
        return Outcome.Success("Fold of ${lines.size}.")
    }
}
