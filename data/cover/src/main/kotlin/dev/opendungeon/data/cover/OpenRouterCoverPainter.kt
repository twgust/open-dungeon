package dev.opendungeon.data.cover

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.opendungeon.core.credentials.ApiKeyStore
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.network.OpenRouterApi
import dev.opendungeon.core.network.dto.ImageRequestDto
import dev.opendungeon.core.network.toDataError
import dev.opendungeon.domain.cover.CoverPainter
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.roundToInt

/**
 * Paints a cover with OpenRouter's Images API, upright in the first of [UPRIGHT] the model takes, and keeps it as a
 * WebP no taller than [MAX_HEIGHT]: small enough for a cloud record, sharp enough for a phone.
 */
@Inject
@ContributesBinding(AppScope::class)
public class OpenRouterCoverPainter(
    private val api: OpenRouterApi,
    private val keys: ApiKeyStore,
    private val models: OpenRouterCoverModels,
) : CoverPainter {

    override suspend fun paint(model: ModelId, prompt: String): Outcome<ByteArray, DataError> {
        val key = keys.apiKey.first() ?: return Outcome.Failure(DataError.MissingApiKey)
        val ratios = models.aspectRatios(model)
        val request = ImageRequestDto(
            model = model.value,
            prompt = prompt,
            aspectRatio = UPRIGHT.firstOrNull { it in ratios },
            outputFormat = null,
        )
        val response = when (val painted = api.generateImage(key, request)) {
            is Outcome.Failure -> return Outcome.Failure(painted.error.toDataError())
            is Outcome.Success -> painted.value
        }
        val encoded = response.data.firstNotNullOfOrNull { it.base64 }
            ?: return Outcome.Failure(DataError.UnexpectedResponse)
        return withContext(Dispatchers.Default) {
            val bytes = try {
                Base64.getMimeDecoder().decode(encoded)
            } catch (_: IllegalArgumentException) {
                return@withContext Outcome.Failure(DataError.UnexpectedResponse)
            }
            val image = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: return@withContext Outcome.Failure(DataError.UnexpectedResponse)
            Outcome.Success(image.fitted().webp())
        }
    }

    private fun Bitmap.fitted(): Bitmap {
        if (height <= MAX_HEIGHT) return this
        val scale = MAX_HEIGHT.toFloat() / height
        return Bitmap.createScaledBitmap(this, (width * scale).roundToInt(), MAX_HEIGHT, true)
    }

    private fun Bitmap.webp(): ByteArray = ByteArrayOutputStream().use { out ->
        compress(Bitmap.CompressFormat.WEBP_LOSSY, QUALITY, out)
        out.toByteArray()
    }

    private companion object {
        /** A book's shape first, then the nearest upright ones. */
        val UPRIGHT = listOf("2:3", "3:4", "4:5", "9:16")
        const val MAX_HEIGHT = 1200
        const val QUALITY = 82
    }
}
