package dev.opendungeon.feature.models.domain

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.cover.CoverModels
import dev.opendungeon.domain.cover.ImageModel
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Choosing the model that paints every story's cover, from those OpenRouter paints with. */
public interface CoverPicker {
    public val state: StateFlow<CoverPickerState>

    public val events: Flow<CoverPickerEvent>

    /** Asks OpenRouter again for the models it paints with. Ignored while it is asked. */
    public fun refresh()

    /** Paints every cover from now on with [id]; a choice that cannot be kept is taken back. */
    public fun choose(id: ModelId)

    public fun interface Factory {
        public fun create(scope: CoroutineScope): CoverPicker
    }
}

public data class CoverPickerState(
    /** The models that paint, as OpenRouter lists them; empty while they are asked for or could not be. */
    val models: List<ImageModel> = emptyList(),
    /** The model covers are painted with, once known. */
    val chosen: ModelId? = null,
    val loading: Boolean = true,
    /** Why the models could not be listed, until they are asked for again. */
    val failed: DataError? = null,
)

public sealed interface CoverPickerEvent {
    public data class Chosen(val id: ModelId) : CoverPickerEvent

    public data class Failed(val error: DataError) : CoverPickerEvent
}

internal class DefaultCoverPicker(private val scope: CoroutineScope, private val models: CoverModels) : CoverPicker {

    private val mutableState = MutableStateFlow(CoverPickerState())
    override val state: StateFlow<CoverPickerState> = mutableState.asStateFlow()

    private val eventChannel = Channel<CoverPickerEvent>(Channel.BUFFERED)
    override val events: Flow<CoverPickerEvent> = eventChannel.receiveAsFlow()

    init {
        models.chosen.onEach { id -> mutableState.update { it.copy(chosen = id) } }.launchIn(scope)
        list()
    }

    override fun refresh() {
        if (mutableState.value.loading) return
        mutableState.update { it.copy(loading = true, failed = null) }
        list()
    }

    override fun choose(id: ModelId) {
        val before = mutableState.value.chosen
        mutableState.update { it.copy(chosen = id) }
        scope.launch {
            when (val kept = models.choose(id)) {
                is Outcome.Success -> eventChannel.send(CoverPickerEvent.Chosen(id))
                is Outcome.Failure -> {
                    mutableState.update { if (it.chosen == id) it.copy(chosen = before) else it }
                    eventChannel.send(CoverPickerEvent.Failed(kept.error))
                }
            }
        }
    }

    private fun list() {
        scope.launch {
            val offered = models.offered()
            mutableState.update { now ->
                when (offered) {
                    is Outcome.Success -> now.copy(models = offered.value, loading = false, failed = null)
                    is Outcome.Failure -> now.copy(loading = false, failed = offered.error)
                }
            }
        }
    }
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultCoverPickerFactory(private val models: CoverModels) : CoverPicker.Factory {
    override fun create(scope: CoroutineScope): CoverPicker = DefaultCoverPicker(scope, models)
}
