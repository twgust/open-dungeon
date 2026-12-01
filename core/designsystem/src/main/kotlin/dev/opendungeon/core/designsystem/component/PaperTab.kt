package dev.opendungeon.core.designsystem.component

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

/** One tab of [PaperTabs]: a word, or a mark that stands for one. */
@Immutable
public sealed interface PaperTab {
    public val selected: Boolean

    public data class Words(val text: String, override val selected: Boolean) : PaperTab

    public data class Mark(val icon: ImageVector, val description: String, override val selected: Boolean) : PaperTab
}
