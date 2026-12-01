package dev.opendungeon.feature.play.domain

import dev.opendungeon.domain.cover.CoverArtist
import dev.opendungeon.domain.cover.CoverRepository
import dev.opendungeon.domain.cover.CoverWork
import dev.opendungeon.domain.story.StoryId
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** A story's cover as play shows it. The painting itself outlives play: leaving a story never wastes one. */
public interface StoryCover {
    /** [story]'s cover after every change, painting one first when it has none. */
    public fun follow(story: StoryId): Flow<CoverLine>

    /** Paints [story]'s cover anew. Ignored while one is painted. */
    public fun repaint(story: StoryId)
}

@Inject
@ContributesBinding(AppScope::class)
public class DefaultStoryCover(private val covers: CoverRepository, private val artist: CoverArtist) : StoryCover {
    override fun follow(story: StoryId): Flow<CoverLine> =
        combine(covers.cover(story), artist.work.map { it[story] }) { image, work ->
            CoverLine(image, painting = work == CoverWork.Painting, failed = work is CoverWork.Failed)
        }
            .distinctUntilChanged()
            .onStart { artist.ensure(story) }

    override fun repaint(story: StoryId): Unit = artist.repaint(story)
}
