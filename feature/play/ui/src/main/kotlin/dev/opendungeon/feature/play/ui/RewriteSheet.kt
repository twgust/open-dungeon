package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.ui.rememberEditedText
import dev.opendungeon.feature.play.domain.ComposerState

/**
 * Writing the last beat again, on its own sheet: one optional direction, followed like a guide, then Rewrite. Left
 * empty, the beat is written again as it is. Dismissing the sheet keeps nothing of it.
 */
@Composable
internal fun RewriteSheet(composer: ComposerState, canRewrite: Boolean, onIntent: (PlayIntent) -> Unit) {
    val colors = Paper.colors
    val text = rememberEditedText(composer.text) { onIntent(PlayIntent.TypeNote(it)) }
    val focus = remember { FocusRequester() }
    var focused by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!focused) {
            focus.requestFocus()
            focused = true
        }
    }
    PaperSheet(onDismiss = { onIntent(PlayIntent.Cancel) }) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.play_reason_label),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.play_reason_help), style = Paper.type.caption, color = colors.muted)
            PaperField(
                state = text,
                label = stringResource(R.string.play_reason_label),
                placeholder = stringResource(R.string.play_reason_hint),
                style = Paper.type.story,
                maxLength = composer.maxLength,
                underlined = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .heightIn(min = 48.dp, max = FIELD_MAX_HEIGHT.dp)
                    .focusRequester(focus),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.play_cancel), onClick = { onIntent(PlayIntent.Cancel) })
                SheetButton(
                    stringResource(R.string.play_rewrite),
                    onClick = { onIntent(PlayIntent.Submit) },
                    ink = true,
                    enabled = canRewrite,
                )
            }
        }
    }
}

/** A few lines of direction, then it scrolls. */
private const val FIELD_MAX_HEIGHT = 160
