package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons

/*
 * Rows of a page that lists what opens on its own page: each row is one tap, ends in ›, and shows only enough to
 * know it again. The whole of it waits behind the tap.
 */

/** A row that opens its own page: [content] at the start, › at the end, the whole row one tap. */
@Composable
public fun PageRow(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        content()
        Icon(PaperIcons.Open, contentDescription = null, tint = Paper.colors.faint, modifier = Modifier.size(18.dp))
    }
}

/** A name's first letter in a ring, so a list of names reads as people and things at a glance. */
@Composable
public fun InitialMark(name: String, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Box(
        modifier.size(38.dp).border(1.dp, colors.hairline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase(),
            style = Paper.type.pill.copy(fontSize = 18.sp),
            color = colors.lead,
        )
    }
}

/** The last row of such a list: a dashed ring with a plus, and what tapping it adds, said as the thing itself. */
@Composable
public fun AddRow(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(38.dp).dashedBorder(colors.dashed, CircleShape), contentAlignment = Alignment.Center) {
            Icon(PaperIcons.Plus, contentDescription = null, tint = colors.muted, modifier = Modifier.size(16.dp))
        }
        Text(label, style = Paper.type.own, color = colors.muted)
    }
}
