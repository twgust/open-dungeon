package dev.opendungeon.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper

/** One tab of [PaperTabs]: a word, or a mark that stands for one. */
@Immutable
public sealed interface PaperTab {
    public val selected: Boolean

    public data class Words(val text: String, override val selected: Boolean) : PaperTab

    public data class Mark(val icon: ImageVector, val description: String, override val selected: Boolean) : PaperTab
}

/**
 * Tabs that are always all in sight: they wrap onto a second line rather than scroll, centred over a hairline, the
 * picked one underlined in ink.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
public fun PaperTabs(tabs: List<PaperTab>, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = Paper.colors
    Column(modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, tab -> Tab(tab, onClick = { onSelect(index) }) }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
    }
}

@Composable
private fun Tab(tab: PaperTab, onClick: () -> Unit) {
    val colors = Paper.colors
    val tint = if (tab.selected) colors.ink else colors.muted
    Column(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .selectable(selected = tab.selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Bottom,
    ) {
        Box(Modifier.heightIn(min = 38.dp), contentAlignment = Alignment.Center) {
            when (tab) {
                is PaperTab.Words -> Text(tab.text, style = Paper.type.button, color = tint)
                is PaperTab.Mark -> Icon(
                    tab.icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp).semantics { contentDescription = tab.description },
                )
            }
        }
        Box(
            Modifier
                .width(UNDERLINE_WIDTH.dp)
                .height(2.dp)
                .background(if (tab.selected) colors.ink else Color.Transparent, RoundedCornerShape(1.dp)),
        )
        Box(Modifier.height(8.dp))
    }
}

private const val UNDERLINE_WIDTH = 20
