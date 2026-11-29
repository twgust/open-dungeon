package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.domain.openrouter.ModelCatalogRepository
import dev.opendungeon.domain.openrouter.ModelSetupRepository
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** The model that writes a story's beats, and whether it is the story's own choice or the one every story uses. */
public data class StoryModel(val drafting: DraftingModel, val own: Boolean)

/** Decides which models write and read a story that is played. */
public interface ResolveStoryModels {
    /**
     * The model that writes [story]'s beats: the story's own, while it has one the catalog offers, else the model
     * chosen for every story. `null` while neither can write. Emits again when either choice or its tuning changes.
     */
    public fun writer(story: StoryId): Flow<StoryModel?>

    /**
     * The model that reads [story]'s beats into its ledger: the reader the player chose apart, while the catalog
     * offers it, else the model that writes the story.
     */
    public fun reader(story: StoryId): Flow<DraftingModel?>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultResolveStoryModels(
    private val stories: StoryRepository,
    private val setup: ModelSetupRepository,
    private val catalog: ModelCatalogRepository,
) : ResolveStoryModels {

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun writer(story: StoryId): Flow<StoryModel?> {
        val own = stories.observe(story).map { it?.model }.distinctUntilChanged()
        return combine(own, setup.chosenModel, catalog.catalog) { own, chosen, catalog ->
            own?.let { catalog?.get(it) }?.let { it to true }
                ?: chosen?.let { catalog?.get(it) }?.let { it to false }
        }
            .distinctUntilChanged()
            .flatMapLatest { found ->
                if (found == null) {
                    flowOf(null)
                } else {
                    tuned(found.first).map { StoryModel(it, own = found.second) }
                }
            }
            .distinctUntilChanged()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun reader(story: StoryId): Flow<DraftingModel?> =
        combine(setup.readerModel, catalog.catalog) { id, catalog -> id?.let { catalog?.get(it) } }
            .distinctUntilChanged()
            .flatMapLatest { model -> if (model == null) writer(story).map { it?.drafting } else tuned(model) }
            .distinctUntilChanged()

    private fun tuned(model: AiModel): Flow<DraftingModel> = setup.tuning(model.id).map { DraftingModel(model, it) }
}
