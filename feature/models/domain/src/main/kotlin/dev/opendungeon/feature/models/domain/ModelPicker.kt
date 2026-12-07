package dev.opendungeon.feature.models.domain

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Finding and choosing a model in the stored catalog, for one [ModelPurpose]. The list starts out at the models worth
 * writing stories with, cheapest output first, and can open up to every model. Searching, filtering and sorting change
 * the list at once; a sort OpenRouter has not ranked yet is fetched, and taken back if the fetch fails.
 */
public interface ModelPicker {

    public val state: StateFlow<PickerState>

    public val events: Flow<PickerEvent>

    public fun search(query: String)

    /** Sorts by OpenRouter's [sort], or cheapest output first for `null`. */
    public fun sortBy(sort: ModelSort?)

    /** Shows only models that read [modality] as input, or stops filtering by it. */
    public fun toggleInput(modality: String)

    /** Opens the list up to every model in the catalog, or narrows it back to the ones worth writing stories with. */
    public fun toggleEveryModel()

    public fun toggleFreeOnly()

    public fun toggleTools()

    /** Shows only models with at least [tokens] of context, or stops filtering by context when it already does. */
    public fun toggleContext(tokens: Int)

    /** Fetches the catalog again. Ignored while a refresh runs. */
    public fun refresh()

    /** Chooses for [purpose] from now on; the picker starts out choosing [ModelPurpose.Writing]. */
    public fun pickFor(purpose: ModelPurpose)

    /** Makes [id] the model for the purpose. */
    public fun choose(id: ModelId)

    /** Takes back the purpose's own choice, so it falls back on [PickerState.fallback]. Ignored without one. */
    public fun useFallback()

    public fun interface Factory {
        public fun create(scope: CoroutineScope): ModelPicker
    }
}

/** What a model is chosen for. */
public sealed interface ModelPurpose {
    /** Writing every story that has no model of its own, and drafting new ones. */
    public data object Writing : ModelPurpose

    /** Writing [story] alone. */
    public data class Story(val story: StoryId) : ModelPurpose

    /** Keeping every story's summary. */
    public data object Summary : ModelPurpose
}

/** What a purpose falls back on while nothing is chosen for it. */
public sealed interface Fallback {
    /** The model chosen for every story, by [name]; `null` while none is chosen or it is no longer offered. */
    public data class EveryStory(val name: String?) : Fallback

    /** The model that writes the story the summary is of, whichever that is. */
    public data object StoryModel : Fallback
}

public data class PickerState(
    val purpose: ModelPurpose = ModelPurpose.Writing,
    val catalog: CatalogStatus = CatalogStatus.Loading,
    /** The models that pass the filters, in the chosen order. */
    val models: List<AiModel> = emptyList(),
    /** How many models there are before filtering: every model in the catalog, or the storytelling ones. */
    val total: Int = 0,
    /**
     * Every model in the catalog is listed, not only the ones worth writing stories with. The model chosen for the
     * purpose is listed either way.
     */
    val showsEveryModel: Boolean = false,
    val filters: ModelFilters = ModelFilters(),
    /** OpenRouter's order, or `null` for cheapest output first. */
    val sort: ModelSort? = null,
    /** True while OpenRouter ranks the models for [sort]; the list keeps its last order meanwhile. */
    val isSorting: Boolean = false,
    val isRefreshing: Boolean = false,
    /** The purpose's own choice; `null` while it falls back on [fallback], or before the first choice. */
    val chosen: ModelId? = null,
    /** What the purpose falls back on, offered first in the list; `null` for writing, which falls back on nothing. */
    val fallback: Fallback? = null,
    /** Input modalities other than text that some model in the catalog reads, to filter by. */
    val inputModalities: List<String> = emptyList(),
)

public sealed interface CatalogStatus {
    /** No catalog is stored yet and one is being fetched, or the storytelling models in it are being picked out. */
    public data object Loading : CatalogStatus

    /** No catalog is stored and fetching one failed. */
    public data class Missing(val error: DataError) : CatalogStatus

    public data object Ready : CatalogStatus
}

public data class ModelFilters(
    val query: String = "",
    val inputs: Set<String> = emptySet(),
    val freeOnly: Boolean = false,
    val minContext: Int? = null,
    val tools: Boolean = false,
) {
    public companion object {
        /** The context floors offered: 32K, 128K and 1M tokens. */
        public val ContextFloors: List<Int> = listOf(32_000, 128_000, 1_000_000)
    }
}

public sealed interface PickerEvent {
    /**
     * The choice is stored. [tunable] when the tuning screen tunes it: that screen tunes the model chosen for
     * writing, so a choice for another purpose is tuned by choosing it for writing too.
     */
    public data class Chosen(val id: ModelId, val tunable: Boolean) : PickerEvent

    /** The purpose's own choice is taken back; it falls back on [PickerState.fallback]. */
    public data object FellBack : PickerEvent

    /** Something the player did could not be kept; the state already shows it taken back. */
    public data class Failed(val error: DataError) : PickerEvent
}
