package dev.opendungeon.domain.cover

import dev.opendungeon.domain.story.DefaultSentenceBuilder
import kotlin.test.Test
import kotlin.test.assertTrue

class CoverPromptTest {

    @Test
    fun `tells the story and its premise, and keeps its title out of the picture`() {
        val prompt = CoverPrompt.of(
            story("salt", premise = "The tide brings a letter.", title = "The Salt Key"),
            DefaultSentenceBuilder(),
        )

        assertTrue("slice of life" in prompt.lowercase())
        assertTrue("The tide brings a letter." in prompt)
        assertTrue("must not appear" in prompt && "The Salt Key" in prompt)
        assertTrue("No text" in prompt)
    }
}
