package dev.opendungeon.feature.newstory.ui.step

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.FloatingDock
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.domain.story.CreationStep
import dev.opendungeon.feature.newstory.ui.R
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

/**
 * The wizard's controls, floating over the page's foot: the pen for the player's own words at the start, [center]
 * (the die, or Stop) in the middle and [end] (next, or Begin) at the end. The pen opens a line to write on in place of
 * the controls, one way of answering at a time; "Use" hands the words over and closes it.
 */
@Composable
internal fun WizardDock(
    own: OwnWords?,
    modifier: Modifier = Modifier,
    center: @Composable BoxScope.() -> Unit = {},
    end: @Composable BoxScope.() -> Unit = {},
) {
    var writing by rememberSaveable(own?.key) { mutableStateOf(false) }
    FloatingDock(modifier) {
        AnimatedContent(
            targetState = writing && own != null,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            contentAlignment = Alignment.Center,
            label = "wizard dock",
            modifier = Modifier.fillMaxWidth().align(Alignment.Center),
        ) { open ->
            if (open && own != null) {
                OwnWordsLine(own, onClose = { writing = false })
            } else {
                Box(Modifier.fillMaxWidth()) {
                    own?.let {
                        GhostIconButton(
                            PaperIcons.Pen,
                            it.label,
                            onClick = { writing = true },
                            tint = Paper.colors.inkSoft,
                            modifier = Modifier.align(Alignment.CenterStart),
                        )
                    }
                    center()
                    end()
                }
            }
        }
    }
}

@Composable
private fun OwnWordsLine(own: OwnWords, onClose: () -> Unit) {
    val words = rememberTextFieldState()
    LaunchedEffect(own.key) { words.clearText() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val use = {
        if (words.text.isNotBlank()) {
            own.onUse(words.text.toString())
            words.clearText()
            onClose()
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PaperField(
            state = words,
            label = own.label,
            placeholder = own.hint,
            style = Paper.type.body.copy(fontSize = 21.sp),
            underlined = true,
            singleLine = true,
            maxLength = own.maxLength,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = use,
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        GhostIconButton(PaperIcons.Close, stringResource(R.string.wizard_own_cancel), onClick = onClose, iconSize = 16)
        GhostTextButton(
            stringResource(R.string.wizard_own_use),
            onClick = use,
            emphasised = true,
            enabled = words.text.isNotBlank(),
        )
    }
}
