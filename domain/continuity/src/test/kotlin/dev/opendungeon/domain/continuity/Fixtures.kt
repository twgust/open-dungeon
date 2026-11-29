package dev.opendungeon.domain.continuity

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.drafting.StoryModel
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.generation.StructuredGenerator
import dev.opendungeon.domain.generation.StructuredRequest
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

internal val reader = DraftingModel(aiModel("acme/reader"), Tuning(temperature = 0.2))

internal val alex = Character(
    id = CharacterId("alex"),
    role = "a sixteen-year-old",
    name = "Alex Lind",
    properties = listOf(Property("Body", "a boy"), Property("Age", "sixteen")),
)
internal val mom = Character(id = CharacterId("mom"), name = "Ingrid Lind", role = "your mother")
internal val helga = Character(
    id = CharacterId("helga"),
    name = "Helga Berg",
    role = "the neighbour",
    secret = Secret.Sealed("Helga has read your diary"),
)
internal val saga = Character(id = CharacterId("saga"), name = "Saga", role = "your best friend")

/** The linden story: Alex wakes up a girl on Sunday, and Saga comes over at noon. */
internal val linden = Story(
    id = StoryId("linden"),
    setup = StorySetup(
        protagonist = alex,
        premise = Phrase.Own("You wake up on Sunday in a body that is not the one you went to sleep in."),
        setting = Phrase.Offered("a linden-lined suburb"),
        cast = listOf(mom, helga, saga),
    ),
    beats = listOf(
        Beat(BeatId("dawn"), Beat.Kind.Opening, "You wake before the alarm. The mirror shows a girl."),
        Beat(BeatId("t1"), Beat.Kind.Turn, "I text Saga to come over."),
        Beat(BeatId("noon"), Beat.Kind.Narration, "Saga stares at you from the doorway. Helga waves from her hedge."),
    ),
)

internal class CountingIds(private val prefix: String = "id") : IdGenerator {
    private var next = 0

    override fun next(): String = "$prefix-${++next}"
}

/** Answers every request with [answer] and keeps the requests. */
internal class ScriptedStructuredGenerator(private val answer: Outcome<Any, GenerationError>) : StructuredGenerator {
    val requests = mutableListOf<StructuredRequest<*>>()

    @Suppress("UNCHECKED_CAST")
    override suspend fun <T> generate(request: StructuredRequest<T>): Outcome<T, GenerationError> {
        requests += request
        return answer as Outcome<T, GenerationError>
    }
}

/** Reads every story with [model]; writing is not asked of it. */
internal class FakeDrafter(model: DraftingModel? = reader) : ResolveStoryModels {
    val model = MutableStateFlow(model)

    override fun writer(story: StoryId): Flow<StoryModel?> = model.map { it?.let { StoryModel(it, own = false) } }

    override fun reader(story: StoryId): Flow<DraftingModel?> = model
}

/**
 * Reads each beat as a scene at a time named after it, with nobody else present, recording what it was given. [failing] beats fail;
 * [hold], while set, makes every read wait for it.
 */
internal class ScriptedReads : ReadBeat {
    val reads = mutableListOf<Pair<BeatId, String>>()
    val ledgers = mutableListOf<Ledger>()
    var failing: Set<BeatId> = emptySet()
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun invoke(
        story: Story,
        ledger: Ledger,
        beat: BeatId,
        model: DraftingModel,
    ): Outcome<List<LedgerOp>, DraftingError> {
        hold?.await()
        val text = story.beats.single { it.id == beat }.text
        reads += beat to text
        ledgers += ledger
        if (beat in failing) return Outcome.Failure(DraftingError.Unusable)
        val scene = LedgerOp.Scene(
            OpId("scene:${beat.value}:${reads.size}"),
            Source.Scraper(beat),
            beat,
            StoryTime(beat.value),
            emptySet(),
            ReadBeat.digest(story, beat),
        )
        return Outcome.Success(listOf(scene))
    }
}
