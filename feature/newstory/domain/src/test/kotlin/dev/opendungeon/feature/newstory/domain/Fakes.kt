package dev.opendungeon.feature.newstory.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.model.Tuning
import dev.opendungeon.domain.drafting.DraftingError
import dev.opendungeon.domain.drafting.DraftingModel
import dev.opendungeon.domain.drafting.ResolveDraftingModel
import dev.opendungeon.domain.drafting.WriteOpening
import dev.opendungeon.domain.drafting.WritingProgress
import dev.opendungeon.domain.openrouter.testing.aiModel
import dev.opendungeon.domain.story.BeginStory
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.PresetPart
import dev.opendungeon.domain.story.PresetRepository
import dev.opendungeon.domain.story.StoryDraft
import dev.opendungeon.domain.story.StoryDraftRepository
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlin.coroutines.cancellation.CancellationException

internal class CountingIds(private val prefix: String = "id") : IdGenerator {
    private var next = 0

    override fun next(): String = "$prefix-${++next}"
}

/** Fails the next [count] calls with [StorageError.Full], so tests can walk the failure paths without a database. */
internal class Failing(var count: Int = 0) {
    inline fun <T> run(block: () -> T): Outcome<T, StorageError> {
        if (count > 0) {
            count--
            return Outcome.Failure(StorageError.Full)
        }
        return Outcome.Success(block())
    }
}

/** Drafts in a map. */
internal class InMemoryDrafts(vararg drafts: StoryDraft) : StoryDraftRepository {
    val drafts = MutableStateFlow(drafts.associateBy(StoryDraft::id))
    val reads = Failing()
    val saves = Failing()

    val stored: StoryDraft
        get() = drafts.value.values.single()

    override suspend fun openDraft(): Outcome<StoryDraft?, StorageError> = reads.run {
        drafts.value.values.firstOrNull()
    }

    override suspend fun draft(id: DraftId): Outcome<StoryDraft?, StorageError> = reads.run { drafts.value[id] }

    override suspend fun save(draft: StoryDraft): Outcome<Unit, StorageError> =
        saves.run { drafts.value = mapOf(draft.id to draft) }

    override suspend fun discard(id: DraftId): Outcome<Unit, StorageError> = saves.run { drafts.value -= id }
}

/** The player's presets in a list, in the order saved. */
internal class InMemoryPresets(vararg presets: Preset) : PresetRepository {
    val presets = MutableStateFlow(presets.toList())
    val saves = Failing()

    override fun own(part: PresetPart): Flow<List<Preset>> = presets.map { all -> all.filter { it.part == part } }

    override suspend fun save(preset: Preset): Outcome<Unit, StorageError> = saves.run {
        val all = presets.value
        presets.value =
            if (all.any { it.id == preset.id }) all.map { if (it.id == preset.id) preset else it } else all + preset
    }

    override suspend fun delete(id: PresetId): Outcome<Unit, StorageError> =
        saves.run { presets.value = presets.value.filterNot { it.id == id } }
}

internal val storyteller = DraftingModel(aiModel("acme/storyteller", name = "Storyteller"), Tuning.Untouched)

/** The drafting model a test sets; none until it does. */
internal class FakeDrafter(model: DraftingModel? = null) : ResolveDraftingModel {
    val model = MutableStateFlow(model)

    override fun invoke(): Flow<DraftingModel?> = model
}

/** Openings the test writes by hand: every run waits for what the test sends it. */
internal class ScriptedOpening : WriteOpening {
    val runs = mutableListOf<Run>()

    class Run(val draft: StoryDraft, val model: DraftingModel) {
        private val progress = Channel<WritingProgress>(Channel.UNLIMITED)
        var cancelled = false
            internal set

        fun writing(text: String) = progress.trySend(WritingProgress.Writing(text))

        fun written(text: String) = finish(WritingProgress.Written(text))

        fun failed(error: DraftingError) = finish(WritingProgress.Failed(error))

        internal fun flow() = progress.consumeAsFlow()

        private fun finish(last: WritingProgress) {
            progress.trySend(last)
            progress.close()
        }
    }

    val last: Run get() = runs.last()

    override fun invoke(draft: StoryDraft, model: DraftingModel): Flow<WritingProgress> = flow {
        val run = Run(draft, model)
        runs += run
        emitAll(run.flow().onCompletion { cause -> if (cause is CancellationException) run.cancelled = true })
    }
}

/** Begins stories as the app does, closing the draft in [drafts], and keeps what it began from. */
internal class FakeBeginStory(private val drafts: InMemoryDrafts) : BeginStory {
    val begun = mutableListOf<Pair<StoryDraft, String>>()
    val fails = Failing()

    override suspend fun invoke(draft: StoryDraft, opening: String): Outcome<StoryId, StorageError> = fails.run {
        begun += draft to opening
        drafts.drafts.value -= draft.id
        StoryId("story-${begun.size}")
    }
}
