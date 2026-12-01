package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper

/**
 * Controls floating over the foot of a page that scrolls under them to the screen's edge. The page fades into the
 * paper behind them instead of being cut off, so nothing reads as a bar. A page under a dock ends with
 * [FloatingDockRoom], so its last line can scroll clear of the controls.
 */
@Composable
public fun FloatingDock(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val paper = Paper.colors.paper
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to paper.copy(alpha = 0f), SOLID_FROM to paper))
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = FADE.dp, bottom = 12.dp)
            .heightIn(min = 64.dp),
        content = content,
    )
}

/** The room a page leaves at its end for a [FloatingDock] and the system bar under it. */
@Composable
public fun FloatingDockRoom(modifier: Modifier = Modifier, height: Dp = DOCK_ROOM.dp) {
    Spacer(modifier.navigationBarsPadding().height(height))
}

private const val FADE = 40
private const val SOLID_FROM = 0.45f
private const val DOCK_ROOM = 128
