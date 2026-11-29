package dev.opendungeon.feature.cast.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.SealedSecret
import dev.opendungeon.feature.cast.domain.CheckLine
import dev.opendungeon.feature.cast.domain.KnownLine
import dev.opendungeon.feature.cast.domain.Learning
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.Surprise
import dev.opendungeon.feature.cast.domain.UnawareLine

/**
 * What they know at the scrubbed point, and how they came to: what waits to be checked first, then what would
 * surprise them, what they know, and what has happened that they do not.
 */
@Composable
internal fun KnowsTab(sheet: PersonSheet, onIntent: (PersonIntent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (sheet.checks.isNotEmpty()) {
            Section(stringResource(R.string.cast_checks_heading)) {
                sheet.checks.forEach { Check(it, onIntent) }
            }
        }
        if (sheet.surprises.isNotEmpty()) {
            Section(stringResource(R.string.cast_surprises_heading)) {
                sheet.surprises.forEach { SurpriseEntry(it) }
            }
        }
        Section(stringResource(R.string.cast_knows_heading)) {
            if (sheet.knows.isEmpty()) {
                Text(stringResource(R.string.cast_knows_empty), style = Paper.type.caption, color = Paper.colors.muted)
            }
            sheet.knows.forEach { Known(it, onIntent) }
        }
        if (sheet.unaware.isNotEmpty()) {
            Section(stringResource(R.string.cast_unaware_heading)) {
                sheet.unaware.forEach { Unaware(it, onIntent) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        Text(
            title,
            style = Paper.type.label,
            color = Paper.colors.muted,
            modifier = Modifier.padding(bottom = 6.dp).semantics { heading() },
        )
        content()
    }
}

@Composable
private fun Check(check: CheckLine, onIntent: (PersonIntent) -> Unit) {
    val colors = Paper.colors
    Entry {
        when (check) {
            is CheckLine.Unsure -> {
                Words(check.text)
                Text(
                    listOf(stringResource(R.string.cast_unsure), sinceLabel(check.since)).joinToString("  ·  "),
                    style = Paper.type.caption,
                    color = colors.muted,
                )
                Actions {
                    GhostTextButton(
                        stringResource(R.string.cast_confirm),
                        onClick = { onIntent(PersonIntent.Confirm(check.perception)) },
                        emphasised = true,
                    )
                    GhostTextButton(
                        stringResource(R.string.cast_reject),
                        onClick = { onIntent(PersonIntent.NeverKnew(check.fact, check.perception)) },
                    )
                }
            }
            is CheckLine.Detached -> {
                check.what?.let { Text(it, style = Paper.type.cardText, color = colors.ink) }
                Text(stringResource(R.string.cast_detached), style = Paper.type.caption, color = colors.muted)
                Actions {
                    GhostTextButton(
                        stringResource(R.string.cast_dismiss),
                        onClick = { onIntent(PersonIntent.Dismiss(check.op)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SurpriseEntry(surprise: Surprise) {
    val text =
        surprise.theyThink?.let { stringResource(R.string.cast_surprise_thinks, surprise.label, surprise.now, it) }
            ?: stringResource(R.string.cast_surprise, surprise.label, surprise.now)
    Entry { Text(text, style = Paper.type.cardText, color = Paper.colors.ink) }
}

@Composable
private fun Known(line: KnownLine, onIntent: (PersonIntent) -> Unit) {
    val colors = Paper.colors
    val details = listOfNotNull(
        line.about,
        howLabel(line.how),
        sinceLabel(line.since),
        stringResource(R.string.cast_unsure_mark).takeIf { line.unsure },
        stringResource(R.string.cast_outdated).takeIf { line.outdated },
        stringResource(R.string.cast_stale).takeIf { line.stale },
    )
    val forget = line.perception?.let { perception ->
        RemoveWay(
            stringResource(R.string.cast_never_knew),
            stringResource(R.string.cast_forget_note),
            onRemove = { onIntent(PersonIntent.NeverKnew(line.fact, perception)) },
        )
    }
    val neverSo = RemoveWay(
        stringResource(R.string.cast_never_so),
        stringResource(R.string.cast_never_so_note),
        onRemove = { onIntent(PersonIntent.NeverSo(line.fact)) },
    )
    // A spoiler's words are not the player's to see, so neither is a way to take it out.
    val remove: (@Composable () -> Unit)? = line.text?.let { text ->
        { RemoveChoice(text, listOfNotNull(forget, neverSo)) }
    }
    Entry(trailing = remove) {
        Words(line.text, gone = line.outdated)
        Text(details.joinToString("  ·  "), style = Paper.type.caption, color = colors.muted)
    }
}

@Composable
private fun Unaware(line: UnawareLine, onIntent: (PersonIntent) -> Unit) {
    val remove: (@Composable () -> Unit)? = line.text?.let { text ->
        { RemoveButton(text, onRemove = { onIntent(PersonIntent.NeverSo(line.fact)) }) }
    }
    Entry(trailing = remove) {
        Words(line.text)
        Text(sinceLabel(line.since), style = Paper.type.caption, color = Paper.colors.muted)
        Actions {
            GhostTextButton(
                stringResource(R.string.cast_knew_all_along),
                onClick = { onIntent(PersonIntent.KnewAllAlong(line.fact)) },
            )
            GhostTextButton(
                stringResource(R.string.cast_learns_now),
                onClick = { onIntent(PersonIntent.LearnsNow(line.fact)) },
                emphasised = true,
            )
        }
    }
}

/** A line's words, or the sealed bar while they are a spoiler; struck through once it no longer holds. */
@Composable
private fun Words(text: String?, gone: Boolean = false) {
    if (text == null) {
        SealedSecret(stringResource(R.string.cast_spoiler), Modifier.padding(top = 6.dp, bottom = 4.dp))
    } else {
        Text(
            text,
            style = Paper.type.cardText.copy(
                textDecoration = if (gone) TextDecoration.LineThrough else null,
                fontStyle = if (gone) FontStyle.Italic else null,
            ),
            color = if (gone) Paper.colors.muted else Paper.colors.ink,
        )
    }
}

/** One line of the tab, with [trailing] at its end when it has one: the way to remove it. */
@Composable
private fun Entry(trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Top) {
            Column(
                Modifier.weight(1f).padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) { content() }
            trailing?.invoke()
        }
        HorizontalDivider(color = Paper.colors.divider)
    }
}

@Composable
private fun Actions(content: @Composable () -> Unit) {
    Row(
        Modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun howLabel(how: Learning): String = when (how) {
    Learning.Public -> stringResource(R.string.cast_how_public)
    Learning.FromTheStart -> stringResource(R.string.cast_how_start)
    Learning.Witnessed -> stringResource(R.string.cast_how_witnessed)
    Learning.Saw -> stringResource(R.string.cast_how_saw)
    is Learning.Told -> how.by?.let { stringResource(R.string.cast_how_told_by, it) }
        ?: stringResource(R.string.cast_how_told)
}
