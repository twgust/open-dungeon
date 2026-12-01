package dev.opendungeon.domain.cover.testing

import dev.opendungeon.domain.cover.CoverArtist
import dev.opendungeon.domain.cover.CoverWork
import dev.opendungeon.domain.story.StoryId
import kotlinx.coroutines.flow.MutableStateFlow

/** An artist that paints nothing: it notes what it was asked, and its [work] is whatever a test sets. */
public class FakeCoverArtist : CoverArtist {
    override val work: MutableStateFlow<Map<StoryId, CoverWork>> = MutableStateFlow(emptyMap())

    /** Each ask, as `ensure(story)` or `repaint(story)`, oldest first. */
    public val asked: MutableList<String> = mutableListOf()

    override fun ensure(story: StoryId) {
        asked += "ensure(${story.value})"
    }

    override fun repaint(story: StoryId) {
        asked += "repaint(${story.value})"
    }
}
