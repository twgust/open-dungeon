package dev.opendungeon.core.designsystem.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.opendungeon.core.designsystem.Paper
import kotlin.random.Random

/**
 * A faint grain over everything drawn under it, as if printed on paper. The grain is the ink's own colour in
 * scattered specks, so it darkens light paper and lifts dark paper alike, and it tiles from one small square drawn
 * once per ink.
 */
@Composable
public fun Modifier.paperGrain(): Modifier {
    val ink = Paper.colors.ink
    val brush = remember(ink) { ShaderBrush(ImageShader(grainTile(ink), TileMode.Repeated, TileMode.Repeated)) }
    return drawWithContent {
        drawContent()
        drawRect(brush = brush, alpha = GRAIN_ALPHA)
    }
}

/** A square of specks in [ink], each a random strength, the same every time so the page never shimmers. */
private fun grainTile(ink: Color): ImageBitmap {
    val random = Random(GRAIN_SEED)
    val rgb = ink.toArgb() and RGB_MASK
    val pixels = IntArray(GRAIN_TILE * GRAIN_TILE) { (random.nextInt(MAX_SPECK_ALPHA) shl ALPHA_SHIFT) or rgb }
    return android.graphics.Bitmap
        .createBitmap(pixels, GRAIN_TILE, GRAIN_TILE, android.graphics.Bitmap.Config.ARGB_8888)
        .asImageBitmap()
}

private const val GRAIN_TILE = 128
private const val GRAIN_SEED = 7
private const val GRAIN_ALPHA = 0.06f
private const val MAX_SPECK_ALPHA = 256
private const val ALPHA_SHIFT = 24
private const val RGB_MASK = 0x00FFFFFF
