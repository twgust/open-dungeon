package dev.opendungeon.feature.newstory.ui.step

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.opendungeon.domain.story.CreationStep
import dev.opendungeon.feature.newstory.ui.stepCopy

/**
 * Where a step takes words of the player's own: [label] names the pen and the line it opens, [hint] fills the empty
 * line, and [onUse] takes the words. A change of [key] means the words would be for something else.
 */
internal class OwnWords(
    val label: String,
    val hint: String?,
    val key: Any,
    val onUse: (String) -> Unit,
    val maxLength: Int? = null,
)

/** A step's own words, named as the step names them. */
@Composable
internal fun ownWords(step: CreationStep, onUse: (String) -> Unit): OwnWords {
    val copy = stepCopy(step)
    return OwnWords(
        label = stringResource(copy.ownLabel),
        hint = copy.ownHint?.let { stringResource(it) },
        key = step,
        onUse = onUse,
    )
}
