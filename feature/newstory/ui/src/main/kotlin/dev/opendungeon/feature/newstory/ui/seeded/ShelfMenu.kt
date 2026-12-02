package dev.opendungeon.feature.newstory.ui.seeded

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.domain.story.Register
import dev.opendungeon.feature.newstory.domain.seeded.ShelfOption
import dev.opendungeon.feature.newstory.ui.R

/**
 * The shelf seeds are dealt from, named in the top bar with a chevron that opens the rest. Choosing a shelf is
 * occasional next to filling the seed, so it takes no row of the page; seven shelves would not fit one row anyway,
 * and they never scroll sideways.
 */
@Composable
internal fun ShelfMenu(shelves: List<ShelfOption>, onPick: (Register?) -> Unit, modifier: Modifier = Modifier) {
    val picked = shelves.firstOrNull { it.picked } ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "shelf chevron")
    Box(modifier) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .clickable(role = Role.DropdownList) { open = true }
                .padding(start = 16.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(stringResource(picked.shelf.label), style = Paper.type.button, color = Paper.colors.ink)
            Icon(
                PaperIcons.Chevron,
                contentDescription = null,
                tint = Paper.colors.muted,
                modifier = Modifier.size(16.dp).rotate(turn),
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(16.dp),
            containerColor = Paper.colors.card,
        ) {
            shelves.forEach { option ->
                DropdownMenuItem(
                    text = {
                        Text(
                            stringResource(option.shelf.label),
                            style = Paper.type.button.copy(
                                fontWeight = if (option.picked) FontWeight.SemiBold else FontWeight.Normal,
                            ),
                            color = if (option.picked) Paper.colors.ink else Paper.colors.muted,
                        )
                    },
                    onClick = {
                        open = false
                        onPick(option.shelf)
                    },
                    modifier = Modifier.semantics { selected = option.picked },
                )
            }
        }
    }
}

@get:StringRes
private val Register?.label: Int
    get() = when (this) {
        null -> R.string.seeded_shelf_any
        Register.Everyday -> R.string.seeded_shelf_everyday
        Register.AfterDark -> R.string.seeded_shelf_after_dark
        Register.Dark -> R.string.seeded_shelf_dark
        Register.Fantastical -> R.string.seeded_shelf_fantastical
        Register.OtherWorlds -> R.string.seeded_shelf_other_worlds
        Register.Historical -> R.string.seeded_shelf_historical
    }
