package dev.opendungeon.data.models

import dev.opendungeon.core.database.model.CatalogRankEntity
import dev.opendungeon.core.database.model.RankingDao
import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.ModelCategory
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.data.openrouter.RemoteModelCatalog
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.StorytellingModels
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * The [StoryFamilies], and whatever was most used for roleplay on OpenRouter over the past week. Only models that write
 * nothing but text count: one that paints or films is not a storyteller here.
 *
 * The roleplay shortlist is stored beside the catalog's rankings, so it is fetched once per catalog fetch and dropped
 * with it.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultStorytellingModels(private val rankingDao: RankingDao, private val remote: RemoteModelCatalog) :
    StorytellingModels {

    override suspend fun among(catalog: Catalog): Set<ModelId> {
        val mostUsed = roleplayShortlist()
        return catalog.models
            .filter { model ->
                model.writesOnlyText &&
                    (model.id in mostUsed || StoryFamilies.any { it.includes(model.id) })
            }
            .mapTo(linkedSetOf(), AiModel::id)
    }

    /** Empty while it can be neither read nor fetched; nothing is stored then, so the next call asks again. */
    private suspend fun roleplayShortlist(): Set<ModelId> {
        val stored = (storage { rankingDao.ranking(ROLEPLAY) } as? Outcome.Success)?.value.orEmpty()
        if (stored.isNotEmpty()) return stored.mapTo(hashSetOf(), ::ModelId)
        val fetched = (remote.fetchCategory(ModelCategory.Roleplay) as? Outcome.Success)?.value ?: return emptySet()
        storage {
            rankingDao.replaceRanking(
                ROLEPLAY,
                fetched.mapIndexed { position, id -> CatalogRankEntity(ROLEPLAY, position, id.value) },
            )
        }
        return fetched.toSet()
    }

    private val AiModel.writesOnlyText: Boolean get() = outputModalities == setOf(TEXT)

    private companion object {
        /** Where the shortlist is stored among the rankings; no sort's wire name has a colon. */
        const val ROLEPLAY = "category:roleplay"
        const val TEXT = "text"
    }
}
