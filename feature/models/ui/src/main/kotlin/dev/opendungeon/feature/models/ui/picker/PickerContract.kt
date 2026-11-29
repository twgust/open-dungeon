package dev.opendungeon.feature.models.ui.picker

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.ModelSort
import dev.opendungeon.feature.models.domain.ModelPurpose

// The screen renders the picker's PickerState as it is; there is no UI state of its own.

sealed interface PickerIntent {
    /** The screen opened to choose for [purpose]. */
    data class Open(val purpose: ModelPurpose) : PickerIntent

    data class Search(val query: String) : PickerIntent

    data class SortBy(val sort: ModelSort?) : PickerIntent

    data class ToggleInput(val modality: String) : PickerIntent

    data object ToggleFreeOnly : PickerIntent

    data object ToggleTools : PickerIntent

    data class ToggleContext(val tokens: Int) : PickerIntent

    data object Refresh : PickerIntent

    data class Choose(val id: ModelId) : PickerIntent

    /** Go back to what the purpose falls back on. */
    data object UseFallback : PickerIntent

    /** Choose the model that reads beats, apart from the one that writes. */
    data object ChooseReader : PickerIntent
}

sealed interface PickerEffect {
    /** Tune the model just chosen. */
    data object OpenChosen : PickerEffect

    /** The choice is kept and there is nothing to tune here: back to where the player came from. */
    data object Leave : PickerEffect

    data object OpenReader : PickerEffect

    /** Something the player did could not be kept; the screen already shows it taken back. */
    data class ShowFailure(val error: DataError) : PickerEffect
}
