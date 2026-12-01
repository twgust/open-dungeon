package dev.opendungeon.feature.newstory.ui.seeded

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.opendungeon.core.designsystem.component.PaperTab
import dev.opendungeon.core.designsystem.component.PaperTabs
import dev.opendungeon.domain.story.Register
import dev.opendungeon.feature.newstory.domain.seeded.ShelfOption
import dev.opendungeon.feature.newstory.ui.R

/** The shelves to deal seeds from, as tabs over the seed: all in sight at once, wrapping rather than scrolling. */
@Composable
internal fun ShelfRow(shelves: List<ShelfOption>, onPick: (Register?) -> Unit, modifier: Modifier = Modifier) {
    val tabs = shelves.map { option -> PaperTab.Words(stringResource(option.shelf.label), selected = option.picked) }
    PaperTabs(tabs, onSelect = { index -> onPick(shelves[index].shelf) }, modifier = modifier)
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
