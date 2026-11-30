package dev.opendungeon.feature.cast.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.feature.cast.domain.KnowledgeGroup
import dev.opendungeon.feature.cast.domain.Subject

/*
 * What someone knows, one group per whom or what it is about, in the order and folding the sheet decided: a tap on
 * a group's head opens or folds it, and a long group shows its lead until asked for the rest.
 */

/** One group: its head, then its properties as label and value, then what happened, the lead first. */
@Composable
internal fun KnownGroup(group: KnowledgeGroup, onIntent: (PersonIntent) -> Unit) {
    val key = group.subject.key()
    var open by rememberSaveable(key) { mutableStateOf(!group.folded) }
    var whole by rememberSaveable(key) { mutableStateOf(false) }
    val title = group.subject.title()
    Column(Modifier.fillMaxWidth()) {
        GroupHead(group, title, open, onToggle = { open = !open })
        if (open) {
            val shown = if (whole) group.lines else group.lines.take(group.lead)
            val properties = group.properties.filter { it in shown }
            val happenings = group.happenings.filter { it in shown }
            properties.forEach { Known(it, onIntent, label = it.property) }
            if (properties.isNotEmpty() && happenings.isNotEmpty()) {
                Text(
                    stringResource(R.string.cast_what_happened),
                    style = Paper.type.label.copy(fontSize = 9.sp),
                    color = Paper.colors.muted,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                )
            }
            happenings.forEach { Known(it, onIntent) }
            val waiting = group.lines.size - group.lead
            if (waiting > 0) {
                GhostTextButton(
                    if (whole) {
                        stringResource(R.string.cast_group_fewer)
                    } else {
                        stringResource(R.string.cast_group_more, waiting)
                    },
                    onClick = { whole = !whole },
                )
            }
        }
    }
}

@Composable
private fun GroupHead(group: KnowledgeGroup, title: String, open: Boolean, onToggle: () -> Unit) {
    val colors = Paper.colors
    val action = if (open) {
        stringResource(R.string.cast_group_close, title)
    } else {
        stringResource(R.string.cast_group_open, title)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = action, onClick = onToggle)
            .padding(top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            title,
            style = Paper.type.cardName.copy(fontSize = 21.sp),
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        group.subject.mark()?.let { Text(it, style = Paper.type.label, color = colors.lead) }
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.cast_group_count, group.lines.size),
            style = Paper.type.caption,
            color = colors.muted,
        )
        Icon(
            PaperIcons.Chevron,
            contentDescription = null,
            tint = colors.muted,
            modifier = Modifier.size(16.dp).rotate(if (open) 0f else -90f),
        )
    }
}

@Composable
private fun Subject.title(): String = when (this) {
    is Subject.Person -> name ?: stringResource(R.string.cast_someone)
    is Subject.Lore -> name
    Subject.World -> stringResource(R.string.cast_group_world)
}

/** "you" beside the player's character, "own" beside the person themselves. */
@Composable
private fun Subject.mark(): String? = when {
    this !is Subject.Person -> null
    you -> stringResource(R.string.cast_group_you)
    self -> stringResource(R.string.cast_group_own)
    else -> null
}

/** What a group is remembered by while the screen lives, open or folded. */
private fun Subject.key(): String = when (this) {
    is Subject.Person -> "person:${id.value}"
    is Subject.Lore -> "lore:${id.value}"
    Subject.World -> "world"
}
