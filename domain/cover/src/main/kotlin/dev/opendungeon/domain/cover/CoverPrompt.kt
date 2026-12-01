package dev.opendungeon.domain.cover

import dev.opendungeon.domain.story.SentenceBuilder
import dev.opendungeon.domain.story.Story

/**
 * What a cover is asked to show: the story as its sentence tells it and its premise, in one house style, so every
 * cover on the shelf belongs to the same set. A cover shows the story's mood, never words: a title painted in would
 * clash with the one set over it, and could not follow a rename.
 */
public object CoverPrompt {
    public fun of(story: Story, sentences: SentenceBuilder): String = buildString {
        append(STYLE)
        append("\n\nThe story: ")
        append(sentences.whole(story.setup).text)
        story.setup.premise?.let { append(' ').append(it.text.trim()) }
        story.title?.let { append("\nIts title, which must not appear in the image: ").append(it) }
    }

    private const val STYLE =
        "A book cover illustration, painted, atmospheric and quiet: one strong image of a place or a moment " +
            "from the story, muted warm colours, soft light, visible brush texture and a little paper grain. " +
            "Upright, with calm space in its lower third. No text, letters, titles, logos, borders or frames. " +
            "Nothing explicit or gory."
}
