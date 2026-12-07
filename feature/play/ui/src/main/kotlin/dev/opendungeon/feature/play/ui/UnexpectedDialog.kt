package dev.opendungeon.feature.play.ui

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.SheetButton
import kotlinx.coroutines.launch

/**
 * A bug, said plainly and never as a crash: what failed, in the words of the error itself and where in the app it
 * was thrown, with the whole trace a tap away to paste into a bug report.
 */
@Composable
internal fun UnexpectedDialog(cause: Throwable, onDismiss: () -> Unit) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val label = stringResource(R.string.play_unexpected_title)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Paper.colors.card,
        title = { Text(label, style = Paper.type.cardName, color = Paper.colors.ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.play_unexpected_note), style = Paper.type.body, color = Paper.colors.ink)
                Text(cause.summary(), style = Paper.type.label, color = Paper.colors.muted)
            }
        },
        confirmButton = {
            SheetButton(stringResource(R.string.play_unexpected_close), onClick = onDismiss, ink = true)
        },
        dismissButton = {
            SheetButton(
                stringResource(R.string.play_unexpected_copy),
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(label, cause.stackTraceToString())))
                    }
                },
            )
        },
    )
}

/** The error and its deepest cause, each by type and message, and the first place in the app's own code it passed. */
private fun Throwable.summary(): String {
    val root = generateSequence(this) { it.cause }.last()
    val where = generateSequence(this) { it.cause }
        .flatMap { it.stackTrace.asSequence() }
        .firstOrNull { it.className.startsWith(APP_PACKAGE) }
    return listOfNotNull(
        describe(),
        root.takeIf { it !== this }?.describe(),
        where?.let { "at ${it.className.substringAfterLast('.')}.${it.methodName}(${it.fileName}:${it.lineNumber})" },
    ).joinToString("\n")
}

private fun Throwable.describe(): String = listOfNotNull(this::class.simpleName, message).joinToString(": ")

private const val APP_PACKAGE = "dev.opendungeon."
