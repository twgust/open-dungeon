package dev.opendungeon.domain.cover

import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StoryRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

/**
 * Paints the stories' covers. A painting runs for the app's whole life, not a screen's: leaving a story while its
 * cover is painted still keeps the cover, which is paid for either way. One story is painted once at a time, so a
 * second ask while one runs changes nothing.
 */
public interface CoverArtist {
    /** What is under way or went wrong, by story; a story whose last painting was kept is not here. */
    public val work: StateFlow<Map<StoryId, CoverWork>>

    /** Paints [story]'s cover when it has none. */
    public fun ensure(story: StoryId)

    /** Paints [story]'s cover anew, in place of the one it has. */
    public fun repaint(story: StoryId)
}

/** A cover being painted, or why the last painting is not there. */
public sealed interface CoverWork {
    public data object Painting : CoverWork

    public data class Failed(val failure: CoverFailure) : CoverWork
}

/** Why a cover is not there. */
public sealed interface CoverFailure {
    public val story: StoryId

    /** OpenRouter did not paint it, for [error]. */
    public data class Paint(override val story: StoryId, val error: DataError) : CoverFailure

    /** The painting could not be kept, or the story read. */
    public data class Storage(override val story: StoryId, val error: StorageError) : CoverFailure
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class DefaultCoverArtist internal constructor(
    private val scope: CoroutineScope,
    private val stories: StoryRepository,
    private val covers: CoverRepository,
    private val models: CoverModels,
    private val painter: CoverPainter,
    private val sentences: SentenceBuilder,
    private val clock: Clock,
) : CoverArtist {

    @Inject
    public constructor(
        stories: StoryRepository,
        covers: CoverRepository,
        models: CoverModels,
        painter: CoverPainter,
        sentences: SentenceBuilder,
        clock: Clock,
    ) : this(CoroutineScope(SupervisorJob() + Dispatchers.Default), stories, covers, models, painter, sentences, clock)

    private val mutableWork = MutableStateFlow(emptyMap<StoryId, CoverWork>())
    override val work: StateFlow<Map<StoryId, CoverWork>> = mutableWork.asStateFlow()

    override fun ensure(story: StoryId): Unit = start(story) { covers.cover(story).first() == null }

    override fun repaint(story: StoryId): Unit = start(story) { true }

    private fun start(story: StoryId, wanted: suspend () -> Boolean) {
        var claimed = false
        mutableWork.update { work ->
            claimed = work[story] != CoverWork.Painting
            if (claimed) work + (story to CoverWork.Painting) else work
        }
        if (!claimed) return
        scope.launch {
            var failure: CoverFailure? = null
            try {
                if (wanted()) failure = paint(story)
            } finally {
                mutableWork.update { work ->
                    failure?.let { work + (story to CoverWork.Failed(it)) } ?: (work - story)
                }
            }
        }
    }

    /** Paints [id]'s cover and keeps it; gives why not, when it could not. */
    private suspend fun paint(id: StoryId): CoverFailure? {
        val story = when (val read = stories.story(id)) {
            is Outcome.Failure -> return CoverFailure.Storage(id, read.error)
            is Outcome.Success -> read.value ?: return null
        }
        val image = when (val painted = painter.paint(models.chosen.first(), CoverPrompt.of(story, sentences))) {
            is Outcome.Failure -> return CoverFailure.Paint(id, painted.error)
            is Outcome.Success -> painted.value
        }
        return (covers.keep(id, image, clock.now()) as? Outcome.Failure)?.let { CoverFailure.Storage(id, it.error) }
    }
}
