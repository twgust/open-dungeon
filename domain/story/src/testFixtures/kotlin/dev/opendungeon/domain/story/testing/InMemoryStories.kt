package dev.opendungeon.domain.story.testing

import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.DraftId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StorySummary
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.time.Instant

/**
 * Stories in a map, kept the way the app database keeps them: a save writes play but not the title, and
 * every save is played later than the last. [fail] makes that many of the next writes fail with
 * [StorageError.Full]; [hold] makes the next writes wait until it completes, so a test can look at what
 * shows while a write is under way.
 */
public class InMemoryStories(vararg stories: Story) : StoryRepository {

    private val stored = MutableStateFlow(stories.map { Entry(it, playedAt = 0) }.associateBy { it.story.id })
    private var clock = 0L

    public var fail: Int = 0
    public var hold: CompletableDeferred<Unit>? = null

    /** Every write, in order, as "rename salt: The Salt Key" and the like. */
    public val writes: MutableList<String> = mutableListOf()

    /** The story as stored, in the trash or not. */
    public fun stored(id: StoryId): Story? = stored.value[id]?.story

    public fun isTrashed(id: StoryId): Boolean = stored.value[id]?.trashed == true

    override val stories: Flow<List<StorySummary>> = stored.map { entries ->
        entries.values
            .filterNot(Entry::trashed)
            .sortedWith(compareByDescending<Entry> { it.playedAt }.thenBy { it.story.id.value })
            .map { (story, playedAt, _) ->
                StorySummary(story.id, story.title, Instant.fromEpochMilliseconds(playedAt))
            }
    }

    override fun observe(id: StoryId): Flow<Story?> =
        stored.map { entries -> entries[id]?.takeUnless(Entry::trashed)?.story }.distinctUntilChanged()

    override suspend fun updateCard(story: StoryId, card: Character): Outcome<Unit, StorageError> =
        write("card ${story.value}: ${card.id.value}") {
            stored.value[story]?.let { entry ->
                stored.value += story to entry.copy(story = entry.story.copy(setup = entry.story.setup.withCard(card)))
            }
        }

    override suspend fun addPerson(story: StoryId, card: Character): Outcome<Unit, StorageError> =
        write("person ${story.value}: ${card.id.value}") {
            stored.value[story]?.let { entry ->
                val setup = entry.story.setup
                if (setup.people.none { it.id == card.id }) {
                    val person = card
                    stored.value +=
                        story to entry.copy(story = entry.story.copy(setup = setup.copy(cast = setup.cast + person)))
                }
            }
        }

    override suspend fun putLore(story: StoryId, card: LoreCard, before: LoreId?): Outcome<Unit, StorageError> =
        write("lore ${story.value}: ${card.id.value}") {
            setup(story) { setup ->
                val at = setup.lore.indexOfFirst { it.id == before }
                if (at < 0 || setup.lore.any { it.id == card.id }) {
                    setup.withLore(card)
                } else {
                    setup.copy(lore = setup.lore.toMutableList().apply { add(at, card) })
                }
            }
        }

    override suspend fun removeLore(story: StoryId, lore: LoreId): Outcome<Unit, StorageError> =
        write("unlore ${story.value}: ${lore.value}") {
            setup(story) { it.withoutLore(lore) }
        }

    private fun setup(story: StoryId, change: (StorySetup) -> StorySetup) {
        val entry = stored.value[story] ?: return
        stored.value += story to entry.copy(story = entry.story.copy(setup = change(entry.story.setup)))
    }

    override suspend fun story(id: StoryId): Outcome<Story?, StorageError> =
        Outcome.Success(stored.value[id]?.takeUnless(Entry::trashed)?.story)

    override suspend fun begin(story: Story, from: DraftId): Outcome<Unit, StorageError> =
        write("begin ${story.id.value}") {
            stored.value += story.id to Entry(story, ++clock)
        }

    override suspend fun bring(story: Story, playedAt: Instant): Outcome<Boolean, StorageError> {
        var brought = false
        val outcome = write("bring ${story.id.value}") {
            if (story.id !in stored.value) {
                stored.value += story.id to Entry(story, playedAt.toEpochMilliseconds())
                brought = true
            }
        }
        return when (outcome) {
            is Outcome.Success -> Outcome.Success(brought)
            is Outcome.Failure -> outcome
        }
    }

    override suspend fun save(story: Story): Outcome<Unit, StorageError> = write("save ${story.id.value}") {
        val before = stored.value[story.id] ?: return@write
        // As the database does: a save writes play and the revisable choices, never the people, lore, title or model.
        val people = before.story.setup.let {
            story.setup.copy(protagonist = it.protagonist, cast = it.cast, lore = it.lore)
        }
        val kept = story.copy(
            setup = people,
            title = before.story.title,
            model = before.story.model,
            chronicle = before.story.chronicle,
        )
        stored.value += story.id to Entry(kept, ++clock)
    }

    override suspend fun setModel(id: StoryId, model: ModelId?): Outcome<Unit, StorageError> =
        write("model ${id.value}: ${model?.value}") {
            stored.value[id]?.let { stored.value += id to it.copy(story = it.story.copy(model = model)) }
        }

    override suspend fun editChronicle(
        story: StoryId,
        put: List<Passage>,
        remove: List<PassageId>,
        expected: List<Passage>,
    ): Outcome<Boolean, StorageError> {
        var edited = false
        val outcome = write("chronicle ${story.value}: +${put.size} -${remove.size}") {
            val entry = stored.value[story] ?: return@write
            val after = entry.story.chronicle.edited(put, remove, expected) ?: return@write
            stored.value += story to entry.copy(story = entry.story.copy(chronicle = after))
            edited = true
        }
        return when (outcome) {
            is Outcome.Success -> Outcome.Success(edited)
            is Outcome.Failure -> outcome
        }
    }

    override suspend fun rename(id: StoryId, title: String): Outcome<Unit, StorageError> =
        write("rename ${id.value}: $title") {
            retitle(id) { title }
        }

    override suspend fun nameIfUntitled(id: StoryId, title: String): Outcome<Unit, StorageError> =
        write("name ${id.value}: $title") { retitle(id) { it ?: title } }

    override suspend fun overwrite(story: Story, playedAt: Instant): Outcome<Unit, StorageError> =
        write("overwrite ${story.id.value}") {
            stored.value += story.id to Entry(story, playedAt.toEpochMilliseconds())
        }

    override suspend fun trash(id: StoryId): Outcome<Unit, StorageError> = write("trash ${id.value}") {
        stored.value[id]?.let { stored.value += id to it.copy(trashed = true) }
    }

    override suspend fun restore(id: StoryId): Outcome<Unit, StorageError> = write("restore ${id.value}") {
        stored.value[id]?.let { stored.value += id to it.copy(trashed = false) }
    }

    override suspend fun emptyTrash(): Outcome<Unit, StorageError> = write("empty trash") {
        stored.value = stored.value.filterValues { !it.trashed }
    }

    private fun retitle(id: StoryId, title: (String?) -> String) {
        val entry = stored.value[id] ?: return
        stored.value += id to entry.copy(story = entry.story.copy(title = title(entry.story.title)))
    }

    private suspend fun write(name: String, block: () -> Unit): Outcome<Unit, StorageError> {
        hold?.await()
        if (fail > 0) {
            fail--
            return Outcome.Failure(StorageError.Full)
        }
        writes += name
        block()
        return Outcome.Success(Unit)
    }

    private data class Entry(val story: Story, val playedAt: Long, val trashed: Boolean = false)
}
