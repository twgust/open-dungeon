package dev.opendungeon.feature.newstory.ui.start

import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.newstory.domain.CardRef
import dev.opendungeon.feature.newstory.domain.StartState
import dev.opendungeon.feature.newstory.domain.TextPart

sealed interface StartUiState {
    /** The draft is being read. */
    data object Loading : StartUiState

    data class Ready(val start: StartState) : StartUiState

    /** The draft could not be read or made; nothing can be set up until it can. */
    data class Unreadable(val error: StorageError) : StartUiState
}

/** What the player did, one for each verb of setting up, and choosing the model, which is another screen's. */
sealed interface StartIntent {
    data object Open : StartIntent

    data class OpenPart(val part: TextPart) : StartIntent

    data object OpenCards : StartIntent

    data object OpenLimits : StartIntent

    data object Back : StartIntent

    data class Pick(val preset: PresetId) : StartIntent

    data object Edit : StartIntent

    data class EditCard(val card: CardRef) : StartIntent

    data class NewCard(val kind: CardTemplate.Kind) : StartIntent

    data class Type(val text: String) : StartIntent

    data object Save : StartIntent

    data object Cancel : StartIntent

    data class Discard(val confirmed: Boolean) : StartIntent

    data object DeleteCard : StartIntent

    data class Rename(val preset: PresetId) : StartIntent

    data class TypeName(val name: String) : StartIntent

    data class FinishRename(val confirmed: Boolean) : StartIntent

    data class DeletePreset(val preset: PresetId) : StartIntent

    data object Undo : StartIntent

    data object DismissNotice : StartIntent

    data class SetLimits(val limits: ContentLimits) : StartIntent

    data object Begin : StartIntent

    data object ChooseModel : StartIntent
}

sealed interface StartEffect {
    data object Leave : StartEffect

    data class Begin(val story: StoryId) : StartEffect

    data object OpenModels : StartEffect
}
