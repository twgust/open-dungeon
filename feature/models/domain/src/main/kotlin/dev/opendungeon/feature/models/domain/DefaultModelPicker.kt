package dev.opendungeon.feature.models.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.openrouter.Catalog
import dev.opendungeon.domain.openrouter.ModelCatalogRepository
import dev.opendungeon.domain.openrouter.ModelSetupRepository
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
import kotlinx.coroutines.flow.onEach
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
 * Everything the player set lives in [local]; the list is derived from it, the stored catalog and the
 * stored choices for the purpose, so a verb's effect shows as soon as [local] changes.
 */
@Suppress("TooManyFunctions") // The verbs of ModelPicker; everything else here is private.
internal class DefaultModelPicker(
    private val scope: CoroutineScope,
    private val catalog: ModelCatalogRepository,
    private val setup: ModelSetupRepository,
    private val stories: StoryRepository,
    private val clock: Clock,
) : ModelPicker {

    /** A choice shown before it is stored: [id], or the fallback for `null`, for [purpose]. */
    private data class Pick(val purpose: ModelPurpose, val id: ModelId?)

    /** What is stored for a purpose: its own [chosen] model, the model for [everyStory], and the [reader]. */
    private data class Stored(val chosen: ModelId?, val everyStory: ModelId? = null, val reader: ModelId? = null)

    private data class Local(
        val purpose: ModelPurpose = ModelPurpose.Writing,
        val filters: ModelFilters = ModelFilters(),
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

    override val state: StateFlow<PickerState> =
        combine(catalog.catalog, choices, local) { stored, (purpose, choices), local ->
            // Until the choices for a new purpose arrive, the last purpose's would show under its name.
            if (purpose == local.purpose) render(stored, choices, local) else null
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
        ModelPurpose.Reading -> setup.chooseReader(pick.id)
        is ModelPurpose.Story -> when (val saved = stories.setModel(purpose.story, pick.id)) {
            is Outcome.Success -> Outcome.Success(Unit)
            is Outcome.Failure -> Outcome.Failure(DataError.Storage)
        }
    }

    private fun storedFor(purpose: ModelPurpose): Flow<Stored> = when (purpose) {
        ModelPurpose.Writing -> combine(setup.chosenModel, setup.readerModel) { chosen, reader ->
            Stored(chosen, reader = reader)
        }
        ModelPurpose.Reading -> setup.readerModel.map { Stored(it) }
        is ModelPurpose.Story -> combine(stories.observe(purpose.story), setup.chosenModel) { story, every ->
            Stored(story?.model, everyStory = every)
        }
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

    private fun render(stored: Catalog?, choices: Stored, local: Local): PickerState {
        val status = when {
            stored != null -> CatalogStatus.Ready
            local.refreshError != null -> CatalogStatus.Missing(local.refreshError)
            else -> CatalogStatus.Loading
        }
        val all = stored?.models.orEmpty()
        val order = (if (local.isSorting) local.appliedSort else local.sort)?.let(local.rankings::get)
        val ordered = order?.let(all::rankedBy) ?: all
        val pending = local.pending?.takeIf { it.purpose == local.purpose }
        return PickerState(
            purpose = local.purpose,
            catalog = status,
            models = ordered.matching(local.filters),
            total = all.size,
            filters = local.filters,
            sort = local.sort,
            isSorting = local.isSorting,
            isRefreshing = local.isRefreshing,
            chosen = if (pending != null) pending.id else choices.chosen,
            fallback = when (local.purpose) {
                ModelPurpose.Writing -> null
                ModelPurpose.Reading -> Fallback.Writer
                is ModelPurpose.Story -> Fallback.EveryStory(choices.everyStory?.let { stored?.get(it)?.name })
            },
            reader = choices.reader?.let { stored?.get(it)?.name ?: it.value },
            inputModalities = all.inputModalities(),
        )
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultModelPickerFactory(
    private val catalog: ModelCatalogRepository,
    private val setup: ModelSetupRepository,
    private val stories: StoryRepository,
    private val clock: Clock,
) : ModelPicker.Factory {
    override fun create(scope: CoroutineScope): ModelPicker = DefaultModelPicker(scope, catalog, setup, stories, clock)
}
