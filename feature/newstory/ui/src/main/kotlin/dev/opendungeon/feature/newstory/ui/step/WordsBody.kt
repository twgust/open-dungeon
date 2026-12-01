package dev.opendungeon.feature.newstory.ui.step

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.ChoicePill
import dev.opendungeon.core.designsystem.component.FloatingDockRoom
import dev.opendungeon.core.designsystem.component.PaperTab
import dev.opendungeon.core.designsystem.component.PaperTabs
import dev.opendungeon.feature.newstory.domain.Option
import dev.opendungeon.feature.newstory.domain.OptionGroup
import dev.opendungeon.feature.newstory.ui.R
import dev.opendungeon.feature.newstory.ui.WizardIntent

/** The pills in grouped lists are smaller than a lone row's, since a group can hold a dozen. */
internal val GroupedPill: TextStyle @Composable get() = Paper.type.pill.copy(fontSize = 18.sp)

/**
 * A step whose pills come in groups. [header] and the groups' names stay pinned at the top as tabs, so every group is
 * in sight without scrolling, and only the shown group's pills scroll beneath them, to the screen's foot. The tabs
 * name the groups this story calls for; the rest wait behind "More", which swaps the tabs for theirs. The player's
 * own words, in a group with no name, show over every group. [above] leads the pills, such as a dealt card.
 *
 * Which group is shown is only where the player is looking, kept for as long as [key]'s step is on screen: which
 * groups are open, and what a pick does, is the step's to decide.
 */
@Composable
internal fun GroupedStage(
    groups: List<OptionGroup>,
    key: Any,
    onIntent: (WizardIntent) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable ColumnScope.() -> Unit,
    above: @Composable ColumnScope.() -> Unit = {},
    below: @Composable ColumnScope.() -> Unit = {},
) {
    var looking by rememberSaveable(key) { mutableStateOf<String?>(null) }
    var more by rememberSaveable(key) { mutableStateOf(false) }
    val shelf = remember(groups) { GroupShelf(groups) }
    val shown = shelf.shown(looking)
    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 24.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = header,
        )
        if (shelf.named.size > 1) {
            val back = stringResource(R.string.wizard_story_groups)
            val moreLabel = stringResource(R.string.wizard_more_groups)
            val tabs = if (more) shelf.foldedTabs(shown, back) else shelf.openTabs(shown, moreLabel)
            PaperTabs(tabs, onSelect = { index ->
                when {
                    more && index == 0 -> {
                        more = false
                        looking = shelf.open.firstOrNull()?.label
                    }
                    more -> looking = shelf.folded[index - 1].label
                    index < shelf.open.size -> looking = shelf.open[index].label
                    else -> {
                        more = true
                        looking = shelf.folded.first().label
                    }
                }
            })
        }
        key(shown?.label) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                above()
                shelf.own.forEach { PillRow(it.options, onIntent, style = GroupedPill) }
                shown?.let { PillRow(it.options, onIntent, style = GroupedPill) }
                below()
                FloatingDockRoom()
            }
        }
    }
}

/** A step's groups sorted for tabs: the player's own words, the open groups and the folded ones. */
private class GroupShelf(groups: List<OptionGroup>) {
    val own: List<OptionGroup> = groups.filter { it.label == null }
    val named: List<OptionGroup> = groups.filter { it.label != null }
    val open: List<OptionGroup> = named.filter(OptionGroup::open)
    val folded: List<OptionGroup> = named.filterNot(OptionGroup::open)

    /** The group the player is [looking] at, else the first with a pick, else the first the story calls for. */
    fun shown(looking: String?): OptionGroup? = named.firstOrNull { it.label == looking }
        ?: named.firstOrNull { group -> group.options.any(Option::picked) }
        ?: open.firstOrNull()
        ?: named.firstOrNull()

    fun openTabs(shown: OptionGroup?, more: String): List<PaperTab> =
        open.map { PaperTab.Words(it.label.orEmpty(), selected = it == shown) } +
            if (folded.isEmpty()) emptyList() else listOf(PaperTab.Words(more, selected = shown in folded))

    fun foldedTabs(shown: OptionGroup?, back: String): List<PaperTab> =
        listOf(PaperTab.Mark(PaperIcons.Back, back, selected = false)) +
            folded.map { PaperTab.Words(it.label.orEmpty(), selected = it == shown) }
}

/** Pills centred and wrapping, the player's own words in italics. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PillRow(
    options: List<Option>,
    onIntent: (WizardIntent) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = Paper.type.pill,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        options.forEach { option ->
            ChoicePill(
                text = option.text,
                picked = option.picked,
                onClick = { onIntent(WizardIntent.Pick(option.choice)) },
                style = if (option.own) style.copy(fontStyle = FontStyle.Italic) else style,
            )
        }
    }
}
