package dev.opendungeon.feature.play.ui

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.withStyle

/**
 * A beat as the page shows it: what someone does, written between asterisks, in italics and without the asterisks;
 * everything else as written. An action still open at the end, as while it streams, is italic up to there.
 */
internal fun storyText(text: String): AnnotatedString = buildAnnotatedString {
    var acting = false
    text.split(ACTION).forEachIndexed { index, piece ->
        if (index > 0) acting = !acting
        if (acting) withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(piece) } else append(piece)
    }
}

/** The mark around an action. */
private const val ACTION = '*'
