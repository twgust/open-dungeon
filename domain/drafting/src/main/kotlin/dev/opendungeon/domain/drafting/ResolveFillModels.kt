package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.ModelParameter
import dev.opendungeon.core.model.ModelPricing
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.openrouter.ModelCatalogRepository
import dev.opendungeon.domain.openrouter.ModelSetupRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.math.BigDecimal

/**
 * Which models take turns writing more words for a seed's blank. One model asked again and again for
 * something new circles the same few ideas; another model has other habits, so asks go round the turns.
 */
public interface ResolveFillModels {
    /**
     * The models in turn order, the drafting model first, each as the player tuned it. Empty while no model
     * drafts: words are written only once the player has chosen a model of their own.
     */
    public operator fun invoke(): Flow<List<DraftingModel>>
}

/**
 * The drafting model, then the reader the player chose if it is another, then a few of the models most used
 * on OpenRouter this week that suit a quick ask: they answer with a schema, are metered rather than free (free
 * ones are rate limited), cheap, unmoderated, and never made to think first. The ranking is read once, from
 * the device when it was fetched before; without it the turns are only the player's own models.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultResolveFillModels(
    private val drafter: ResolveDraftingModel,
    private val setup: ModelSetupRepository,
    private val catalog: ModelCatalogRepository,
) : ResolveFillModels {

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun invoke(): Flow<List<DraftingModel>> {
        val ranked = flow {
            emit(emptyList())
            (catalog.ranking(ModelSort.TopWeekly) as? Outcome.Success)?.let { emit(it.value) }
        }
        return combine(drafter(), setup.readerModel, catalog.catalog, ranked) { drafting, reader, catalog, ranked ->
            if (drafting == null) return@combine null
            val own = listOfNotNull(drafting.model, reader?.let { catalog?.get(it) }).distinctBy(AiModel::id)
            val taken = own.mapTo(HashSet(), AiModel::id)
            val popular = ranked.asSequence()
                .filter { it !in taken }
                .mapNotNull { catalog?.get(it) }
                .filter(::suitsQuickAsk)
                .take(POPULAR_TURNS)
                .toList()
            Turns(drafting, others = own.drop(1) + popular)
        }
            .distinctUntilChanged()
            .flatMapLatest { turns -> turns?.let { tuned(it.drafting, it.others) } ?: flowOf(emptyList()) }
            .distinctUntilChanged()
    }

    /** [drafting] as it is tuned now, then each of [others] as the player tuned it, if ever. */
    private fun tuned(drafting: DraftingModel, others: List<AiModel>): Flow<List<DraftingModel>> {
        val tunedOthers = others.map { model -> setup.tuning(model.id).map { DraftingModel(model, it) } }
        return if (tunedOthers.isEmpty()) flowOf(listOf(drafting)) else combine(tunedOthers) { listOf(drafting) + it }
    }

    private fun suitsQuickAsk(model: AiModel): Boolean {
        val pricing = model.pricing as? ModelPricing.Metered ?: return false
        return "text" in model.inputModalities &&
            "text" in model.outputModalities &&
            ModelParameter.Known.StructuredOutputs in model.supportedParameters &&
            pricing.completionPerToken <= MAX_COMPLETION_PRICE &&
            model.reasoning?.mandatory != true &&
            model.isModerated != true
    }

    /** The drafting model, as tuned, and the models that take turns after it, not yet tuned. */
    private data class Turns(val drafting: DraftingModel, val others: List<AiModel>)

    private companion object {
        /** How many popular models join the player's own in the turns. */
        const val POPULAR_TURNS = 3

        /** Five dollars a million tokens written: an ask for words costs a fraction of a cent. */
        val MAX_COMPLETION_PRICE: BigDecimal = BigDecimal("0.000005")
    }
}
