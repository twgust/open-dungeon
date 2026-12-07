package dev.opendungeon.feature.models.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.mapError
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.ModelCatalogRepository
import dev.opendungeon.domain.openrouter.ModelSetupRepository
import dev.opendungeon.domain.openrouter.StorytellingModels
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

/** A stored catalog older than this is fetched again when the picker opens. */
internal val CatalogMaxAge = 1.days

/**
 * Everything the player set lives in [local]; the list is derived from it, the stored catalog, the storytelling models
 * in it and the stored choices for the purpose, so a verb's effect shows as soon as [local] changes.
 */
@Suppress("TooManyFunctions") // The verbs of ModelPicker; everything else here is private.
internal class DefaultModelPicker(
    private val scope: CoroutineScope,
    private val catalog: ModelCatalogRepository,
    private val setup: ModelSetupRepository,
    private val stories: StoryRepository,
    private val storytelling: StorytellingModels,
    private val clock: Clock,
) : ModelPicker {

    /** A choice shown before it is stored: [id], or the fallback for `null`, for [purpose]. */
    private data class Pick(val purpose: ModelPurpose, val id: ModelId?)

    /** What is stored for a purpose: its own [chosen] model, and the model for [everyStory]. */
    private data class Stored(val chosen: ModelId?, val everyStory: ModelId? = null)

    private data class Local(
        val purpose: ModelPurpose = ModelPurpose.Writing,
        val filters: ModelFilters = ModelFilters(),
        val everyModel: Boolean = false,
        val sort: ModelSort? = null,
        /** The last sort whose ranking was at hand: where a failed sort goes back to. */
        val appliedSort: ModelSort? = null,
        val rankings: Map<ModelSort, List<ModelId>> = emptyMap(),
        /** The catalog fetch the [rankings] were made from. */
        val rankedAt: Instant? = null,
        val isRefreshing: Boolean = false,
        val refreshError: DataError? = null,
        val pending: Pick? = null,
    ) {
        val isSorting: Boolean get() = sort != null && sort !in rankings
    }

    private val local = MutableStateFlow(Local())

    private val eventChannel = Channel<PickerEvent>(Channel.BUFFERED)
    override val events: Flow<PickerEvent> = eventChannel.receiveAsFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val choices: Flow<Pair<ModelPurpose, Stored>> =
        local.map { it.purpose }.distinctUntilChanged().flatMapLatest { purpose ->
            storedFor(purpose).map { purpose to it }
        }

    /** The storytelling models of the stored catalog; `null` until they are first picked out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val storytellers: Flow<Set<ModelId>?> =
        catalog.catalog.mapLatest { stored -> stored?.let { storytelling.among(it) } }.onStart { emit(null) }

    override val state: StateFlow<PickerState> =
        combine(catalog.catalog, choices, local, storytellers) { stored, (purpose, choices), local, storytellers ->
            // Until the choices for a new purpose arrive, the last purpose's would show under its name.
            if (purpose == local.purpose) render(stored, storytellers, choices, local) else null
        }
            .filterNotNull()
            .stateIn(scope, SharingStarted.Eagerly, PickerState())

    private var rankingJob: Job? = null
    private var refreshJob: Job? = null

    init {
        // Rankings belong to one fetch of the catalog; a new fetch drops them and ranks the current sort again.
        catalog.catalog.map { it?.fetchedAt }.distinctUntilChanged().onEach { fetchedAt ->
            local.update { it.copy(rankings = emptyMap(), rankedAt = fetchedAt) }
            local.value.sort?.let(::rank)
        }.launchIn(scope)
        scope.launch {
            val stored = catalog.catalog.first()
            if (stored == null || clock.now() - stored.fetchedAt > CatalogMaxAge) refresh()
        }
    }

    override fun search(query: String) = local.update { it.copy(filters = it.filters.copy(query = query)) }

    override fun sortBy(sort: ModelSort?) {
        if (sort == local.value.sort) return
        rankingJob?.cancel()
        local.update {
            it.copy(
                sort = sort,
                appliedSort = if (sort == null ||
                    sort in it.rankings
                ) {
                    sort
                } else {
                    it.appliedSort
                },
            )
        }
        sort?.let(::rank)
    }

    override fun toggleInput(modality: String) = local.update {
        val inputs = it.filters.inputs
        it.copy(filters = it.filters.copy(inputs = if (modality in inputs) inputs - modality else inputs + modality))
    }

    override fun toggleEveryModel() = local.update { it.copy(everyModel = !it.everyModel) }

    override fun toggleFreeOnly() = local.update { it.copy(filters = it.filters.copy(freeOnly = !it.filters.freeOnly)) }

    override fun toggleTools() = local.update { it.copy(filters = it.filters.copy(tools = !it.filters.tools)) }

    override fun toggleContext(tokens: Int) = local.update {
        it.copy(filters = it.filters.copy(minContext = if (it.filters.minContext == tokens) null else tokens))
    }

    override fun refresh() {
        if (refreshJob?.isActive == true) return
        local.update { it.copy(isRefreshing = true, refreshError = null) }
        refreshJob = scope.launch {
            val result = catalog.refresh()
            val error = (result as? Outcome.Failure)?.error
            local.update { it.copy(isRefreshing = false, refreshError = error) }
            // With a catalog on screen, a failed refresh is only news; without one, the screen shows it.
            if (error != null && catalog.catalog.first() != null) eventChannel.send(PickerEvent.Failed(error))
        }
    }

    override fun pickFor(purpose: ModelPurpose) = local.update {
        if (it.purpose == purpose) it else it.copy(purpose = purpose, pending = null)
    }

    override fun choose(id: ModelId) = keep(id)

    override fun useFallback() {
        if (local.value.purpose != ModelPurpose.Writing) keep(null)
    }

    /** Shows [id] chosen for the purpose at once, and stores it; a failure takes it back. */
    private fun keep(id: ModelId?) {
        val pick = Pick(local.value.purpose, id)
        local.update { it.copy(pending = pick) }
        scope.launch {
            val result = store(pick)
            local.update { if (it.pending == pick) it.copy(pending = null) else it }
            eventChannel.send(
                when (result) {
                    is Outcome.Failure -> PickerEvent.Failed(result.error)
                    is Outcome.Success -> if (id == null) {
                        PickerEvent.FellBack
                    } else {
                        PickerEvent.Chosen(id, tunable = pick.purpose == ModelPurpose.Writing)
                    }
                },
            )
        }
    }

    private suspend fun store(pick: Pick): Outcome<Unit, DataError> = when (val purpose = pick.purpose) {
        ModelPurpose.Writing -> pick.id?.let { setup.choose(it) } ?: Outcome.Success(Unit)
        is ModelPurpose.Story -> stories.setModel(purpose.story, pick.id).mapError(DataError::Storage)
        ModelPurpose.Summary -> setup.chooseSummary(pick.id)
    }

    private fun storedFor(purpose: ModelPurpose): Flow<Stored> = when (purpose) {
        ModelPurpose.Writing -> setup.chosenModel.map { Stored(it) }
        is ModelPurpose.Story -> combine(stories.observe(purpose.story), setup.chosenModel) { story, every ->
            Stored(story?.model, everyStory = every)
        }
        ModelPurpose.Summary -> setup.summaryModel.map { Stored(it) }
    }

    /** Fetches [sort]'s ranking unless it is at hand. A failure puts the last working sort back. */
    private fun rank(sort: ModelSort) {
        if (sort in local.value.rankings) return
        val rankedAt = local.value.rankedAt
        rankingJob?.cancel()
        rankingJob = scope.launch {
            when (val result = catalog.ranking(sort)) {
                is Outcome.Success -> local.update {
                    if (it.rankedAt != rankedAt) return@update it
                    it.copy(
                        rankings = it.rankings + (sort to result.value),
                        appliedSort = if (it.sort == sort) sort else it.appliedSort,
                    )
                }
                is Outcome.Failure -> {
                    local.update { if (it.sort == sort) it.copy(sort = it.appliedSort) else it }
                    eventChannel.send(PickerEvent.Failed(result.error))
                }
            }
        }
    }

    private fun render(stored: Catalog?, storytellers: Set<ModelId>?, choices: Stored, local: Local): PickerState {
        val pending = local.pending?.takeIf { it.purpose == local.purpose }
        val chosen = if (pending != null) pending.id else choices.chosen
        val all = stored?.models.orEmpty()
        // The chosen model stays in sight even when it is not one of the storytellers.
        val pool = when {
            local.everyModel -> all
            storytellers == null -> null
            else -> all.filter { it.id in storytellers || it.id == chosen }
        }
        val status = when {
            stored != null && pool != null -> CatalogStatus.Ready
            stored == null && local.refreshError != null -> CatalogStatus.Missing(local.refreshError)
            else -> CatalogStatus.Loading
        }
        val shown = pool.orEmpty()
        val ranking = (if (local.isSorting) local.appliedSort else local.sort)?.let(local.rankings::get)
        val ordered = ranking?.let(shown::rankedBy) ?: shown.sortedWith(CheapestOutputFirst)
        return PickerState(
            purpose = local.purpose,
            catalog = status,
            models = ordered.matching(local.filters),
            total = shown.size,
            showsEveryModel = local.everyModel,
            filters = local.filters,
            sort = local.sort,
            isSorting = local.isSorting,
            isRefreshing = local.isRefreshing,
            chosen = chosen,
            fallback = when (local.purpose) {
                ModelPurpose.Writing -> null
                is ModelPurpose.Story -> Fallback.EveryStory(choices.everyStory?.let { stored?.get(it)?.name })
                ModelPurpose.Summary -> Fallback.StoryModel
            },
            inputModalities = shown.inputModalities(),
        )
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultModelPickerFactory(
    private val catalog: ModelCatalogRepository,
    private val setup: ModelSetupRepository,
    private val stories: StoryRepository,
    private val storytelling: StorytellingModels,
    private val clock: Clock,
) : ModelPicker.Factory {
    override fun create(scope: CoroutineScope): ModelPicker =
        DefaultModelPicker(scope, catalog, setup, stories, storytelling, clock)
}
