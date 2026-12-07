package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.domain.drafting.ResolveStoryModels
import dev.opendungeon.domain.openrouter.ModelCatalogRepository
import dev.opendungeon.domain.openrouter.ModelSetupRepository
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** The model that keeps a story's chronicle, and whether it was [chosen] for that or is the story's own. */
public data class SummaryModel(val model: AiModel, val chosen: Boolean)

/** Decides which model keeps a story's chronicle. */
public fun interface ResolveSummaryModel {
    /**
     * The model that keeps [story]'s chronicle: the one chosen for summaries, while the catalog offers it, else the
     * model that writes the story. `null` while neither can. Emits again when any of those choices changes.
     */
    public operator fun invoke(story: StoryId): Flow<SummaryModel?>
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultResolveSummaryModel(
    private val writers: ResolveStoryModels,
    private val setup: ModelSetupRepository,
    private val catalog: ModelCatalogRepository,
) : ResolveSummaryModel {

    override fun invoke(story: StoryId): Flow<SummaryModel?> {
        val chosen = combine(setup.summaryModel, catalog.catalog) { id, catalog -> id?.let { catalog?.get(it) } }
        val writer = writers.writer(story).map { it?.drafting?.model }
        return combine(chosen, writer) { chosen, writer ->
            chosen?.let { SummaryModel(it, chosen = true) } ?: writer?.let { SummaryModel(it, chosen = false) }
        }.distinctUntilChanged()
    }
}
