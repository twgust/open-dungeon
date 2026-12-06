package dev.opendungeon.feature.play.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId

/**
 * What has happened so far, a line per event, oldest first, opened at the newest: where the story stands is what is
 * read first. Each passage is the lines one stretch of the story added; tapping one opens its lines in place, alone,
 * to correct, add to or clear. Lines folded from many passages are set in italics, as the story's older past.
 */
@Composable
internal fun SoFar(chronicle: List<Passage>, onRewrite: (PassageId, String) -> Unit) {
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val open = chronicle.firstOrNull { it.id.value == editing }
    if (open != null) {
        PartEditor(
            name = stringResource(R.string.play_so_far),
            text = open.lines.joinToString("\n"),
            maxLength = MAX_PASSAGE_LENGTH,
            onKeep = { text ->
                onRewrite(open.id, text)
                editing = null
            },
            onCancel = { editing = null },
        )
        return
    }
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState(initial = Int.MAX_VALUE))
            .padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.play_so_far),
            style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
            color = Paper.colors.ink,
            modifier = Modifier.padding(bottom = 6.dp).semantics { heading() },
        )
        chronicle.forEach { passage ->
            PassageLines(passage, onClick = { editing = passage.id.value })
        }
    }
}

/** A passage's lines, one under another; all of them open it. */
@Composable
private fun PassageLines(passage: Passage, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val style = if (passage.arc) Paper.type.body.copy(fontStyle = FontStyle.Italic) else Paper.type.body
        passage.lines.forEach { line ->
            Text(line, style = style, color = if (passage.arc) Paper.colors.inkSoft else Paper.colors.ink)
        }
    }
}

/** A few lines of events, with room to spare: a passage is one stretch of the story, not a chapter. */
private const val MAX_PASSAGE_LENGTH = Passage.MAX_LINE_LENGTH * 6
