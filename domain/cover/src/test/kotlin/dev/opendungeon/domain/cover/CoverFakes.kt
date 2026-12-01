package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.AccountCredential
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.sync.CloudAccount
import dev.opendungeon.domain.sync.CloudUser
import dev.opendungeon.domain.sync.SyncError
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf

internal fun story(id: String, premise: String? = null, title: String? = null) = Story(
    id = StoryId(id),
    setup = StorySetup(genres = listOf(Phrase.Offered("Slice of life")), premise = premise?.let(Phrase::Offered)),
    beats = listOf(Beat(BeatId("o"), Beat.Kind.Opening, "Rain.")),
    title = title,
)

internal class FakeModels(model: String = "a/painter") : CoverModels {
    override val chosen: Flow<ModelId> = flowOf(ModelId(model))

    override suspend fun choose(id: ModelId): Outcome<Unit, DataError> = Outcome.Success(Unit)

    override suspend fun offered(): Outcome<List<ImageModel>, DataError> = Outcome.Success(emptyList())
}

/** Paints each prompt as the words "painting N", or fails with [failWith]; [hold] keeps a painting waiting. */
internal class FakePainter(var failWith: DataError? = null) : CoverPainter {
    val prompts = mutableListOf<Pair<ModelId, String>>()
    var hold: CompletableDeferred<Unit>? = null

    override suspend fun paint(model: ModelId, prompt: String): Outcome<ByteArray, DataError> {
        prompts += model to prompt
        hold?.await()
        failWith?.let { return Outcome.Failure(it) }
        return Outcome.Success("painting ${prompts.size}".encodeToByteArray())
    }
}

internal class FakeAccount(user: CloudUser? = CloudUser("me", null), override val configured: Boolean = true) :
    CloudAccount {
    override val user = MutableStateFlow(user)

    override suspend fun signIn(credential: AccountCredential): Outcome<CloudUser, SyncError> = error("unused")

    override suspend fun signOut() = Unit
}

/** Covers in the cloud as entries and images, each image's hash its own text. */
internal class FakeCloudCovers(vararg entries: Pair<CloudCoverEntry, String>) : CloudCovers {
    val stored = entries.associate { (entry, image) -> entry.story to (entry to image.encodeToByteArray()) }
        .toMutableMap()
    val written = mutableListOf<StoryId>()

    override suspend fun entries(user: CloudUser): Outcome<List<CloudCoverEntry>, SyncError> =
        Outcome.Success(stored.values.map { it.first })

    override suspend fun read(user: CloudUser, story: StoryId): Outcome<ByteArray?, SyncError> =
        Outcome.Success(stored[story]?.second)

    override suspend fun write(user: CloudUser, entry: CloudCoverEntry, image: ByteArray): Outcome<Unit, SyncError> {
        written += entry.story
        stored[entry.story] = entry to image
        return Outcome.Success(Unit)
    }
}
