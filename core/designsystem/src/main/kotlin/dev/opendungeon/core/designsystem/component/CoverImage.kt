package dev.opendungeon.core.designsystem.component

import android.graphics.BitmapFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import dev.opendungeon.core.designsystem.Paper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A story's cover, read from the encoded image at [file] off the main thread and faded in once read. Until then, and
 * when there is no [file] or it cannot be read, the cover's place is a plain sheet of the page's shade.
 */
@Composable
public fun CoverImage(file: String?, description: String?, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, file) {
        value = file?.let { path -> withContext(Dispatchers.IO) { BitmapFactory.decodeFile(path)?.asImageBitmap() } }
    }
    val shown by animateFloatAsState(if (image != null) 1f else 0f, tween(FADE_MS), label = "cover")
    Box(modifier.background(Paper.colors.divider.copy(alpha = EMPTY_ALPHA))) {
        image?.let {
            Image(
                it,
                contentDescription = description,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().alpha(shown),
            )
        }
    }
}

private const val FADE_MS = 600
private const val EMPTY_ALPHA = 0.5f
