package dev.opendungeon.domain.cover

import dev.opendungeon.domain.story.Story

/**
 * What a cover is asked to show: the story as its plot essentials and opening tell it, in one house style, so every
 * cover on the shelf belongs to the same set. A cover shows the story's mood, never words: a title painted in would
 * clash with the one set over it, and could not follow a rename.
 */
public object CoverPrompt {
    public fun of(story: Story): String = buildString {
        append(STYLE)
        story.setup.essentials.takeIf(String::isNotEmpty)?.let { append("\n\nThe story: ").append(it.take(MAX_TOLD)) }
        append("\n\nHow it begins: ").append(story.beats.first().text.take(MAX_TOLD))
        story.title?.let { append("\nIts title, which must not appear in the image: ").append(it) }
    }

    /** What of each part of the story a cover is told: enough for one image, not the whole of it. */
    private const val MAX_TOLD = 1_200

    private const val STYLE =
        "A book cover illustration, painted, atmospheric and quiet: one strong image of a place or a moment " +
            "from the story, muted warm colours, soft light, visible brush texture and a little paper grain. " +
            "Upright, with calm space in its lower third. No text, letters, titles, logos, borders or frames. " +
            "Nothing explicit or gory."
}
