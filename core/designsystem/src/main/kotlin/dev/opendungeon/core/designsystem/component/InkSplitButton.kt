package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons

/**
 * The ink pill for the page's main act, with a second, narrower part at its end that opens other ways to do it. The
 * act shows its [icon], its [text], or both, and keeps one line whatever the text size, so the pill never breaks a
 * word in two. [description] names the act for those who cannot see it.
 */
@Composable
public fun InkSplitButton(
    description: String,
    onClick: () -> Unit,
    moreDescription: String,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    text: String? = null,
) {
    val colors = Paper.colors
    Row(
        modifier = modifier.heightIn(min = 52.dp).clip(CircleShape).background(colors.ink),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = description }
                .padding(
                    start = if (icon == null ||
                        text == null
                    ) {
                        22.dp
                    } else {
                        18.dp
                    },
                    end = if (text == null) 18.dp else 14.dp,
                ),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            icon?.let { Icon(it, contentDescription = null, tint = colors.onInk, modifier = Modifier.size(ICON_DP.dp)) }
            if (text != null) {
                Text(
                    text,
                    style = TextStyle(
                        fontFamily = Paper.type.pill.fontFamily,
                        fontSize = 21.sp,
                        fontStyle = FontStyle.Italic,
                    ),
                    color = colors.onInk,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(Modifier.width(1.dp).height(24.dp).background(colors.onInk.copy(alpha = DIVIDER_ALPHA)))
        Box(
            Modifier
                .heightIn(min = 52.dp)
                .width(46.dp)
                .clickable(role = Role.Button, onClick = onMore)
                .semantics { contentDescription = moreDescription },
            contentAlignment = Alignment.Center,
        ) {
            Icon(PaperIcons.Chevron, contentDescription = null, tint = colors.onInk, modifier = Modifier.size(18.dp))
        }
    }
}

private const val DIVIDER_ALPHA = 0.3f
private const val ICON_DP = 20
