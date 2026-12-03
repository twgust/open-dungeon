package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.domain.drafting.SentContext
import java.text.NumberFormat

/**
 * What the narrator was sent for the latest beat, word for word, as AI Dungeon's View Context shows it: its
 * instructions, set apart, then the text it carries on from, and how much of the story's context they took. The text
 * can be selected, to set beside AI Dungeon's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContextSheet(sent: SentContext, onDismiss: () -> Unit) {
    val colors = Paper.colors
    val numbers = NumberFormat.getIntegerInstance()
    PaperSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.play_context),
                style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                stringResource(R.string.play_context_tokens, numbers.format(sent.tokens), numbers.format(sent.budget)),
                style = Paper.type.label,
                color = colors.muted,
            )
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    sent.instructions?.let {
                        Text(it, style = Paper.type.cardText, color = colors.muted)
                        HorizontalDivider(color = colors.hairline)
                    }
                    Text(sent.text, style = Paper.type.cardText, color = colors.ink)
                }
            }
        }
    }
}
