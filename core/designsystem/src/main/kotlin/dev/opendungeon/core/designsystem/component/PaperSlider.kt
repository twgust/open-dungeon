package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper

/**
 * A hairline slider with a round thumb. [set] fills the thumb and the track behind it with ink; unset, the thumb is
 * hollow and the track bare, so a value left to someone else reads as such without a word. [steps] works as on any
 * slider: that many stops between the ends.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
public fun PaperSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    set: Boolean = true,
    steps: Int = 0,
) {
    val colors = Paper.colors
    val sliderColors = SliderDefaults.colors(
        activeTrackColor = if (set) colors.ink else colors.hairline,
        inactiveTrackColor = colors.hairline,
        activeTickColor = colors.hairline,
        inactiveTickColor = colors.hairline,
    )
    val state = remember(steps, valueRange) { SliderState(value, steps, valueRange) }
    SideEffect { state.value = value }
    Slider(
        state = state,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        modifier = modifier.height(TOUCH_HEIGHT),
        colors = sliderColors,
        thumb = {
            Box(
                Modifier
                    .size(THUMB)
                    .then(
                        if (set) {
                            Modifier.background(colors.ink, CircleShape)
                        } else {
                            Modifier.background(colors.card, CircleShape).border(2.dp, colors.faint, CircleShape)
                        },
                    ),
            )
        },
        track = { sliding ->
            SliderDefaults.Track(
                sliderState = sliding,
                colors = sliderColors,
                modifier = Modifier.height(TRACK),
                drawStopIndicator = null,
                thumbTrackGapSize = 0.dp,
            )
        },
    )
}

private val THUMB = 20.dp
private val TRACK = 2.dp
private val TOUCH_HEIGHT = 40.dp
