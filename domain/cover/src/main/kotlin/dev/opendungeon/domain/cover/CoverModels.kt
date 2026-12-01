package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import kotlinx.coroutines.flow.Flow

/** A model that paints: its [id], its [name] to show, and the [aspectRatios] it paints in, such as `3:4`. */
public data class ImageModel(val id: ModelId, val name: String, val aspectRatios: List<String>)

/** Which model paints the covers, and which ones could. */
public interface CoverModels {
    /** The model covers are painted with: the player's choice, or [DEFAULT] until they make one. */
    public val chosen: Flow<ModelId>

    public suspend fun choose(id: ModelId): Outcome<Unit, DataError>

    /** Every model OpenRouter paints with, as it lists them now. */
    public suspend fun offered(): Outcome<List<ImageModel>, DataError>

    public companion object {
        /** Paints well in many shapes, for a few cents a cover. */
        public val DEFAULT: ModelId = ModelId("bytedance-seed/seedream-4.5")
    }
}

/** Paints one cover. */
public fun interface CoverPainter {
    /**
     * Paints what [prompt] describes with [model], upright as a book's cover where the model can, and gives the
     * encoded image.
     */
    public suspend fun paint(model: ModelId, prompt: String): Outcome<ByteArray, DataError>
}
