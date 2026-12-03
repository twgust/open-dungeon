package dev.opendungeon.domain.cover

import kotlin.test.Test
import kotlin.test.assertTrue

class CoverPromptTest {

    @Test
    fun `tells the story by its plot essentials, and keeps its title out of the picture`() {
        val prompt = CoverPrompt.of(story("salt", essentials = "The tide brings a letter.", title = "The Salt Key"))

        assertTrue("The story: The tide brings a letter." in prompt)
        assertTrue("must not appear" in prompt && "The Salt Key" in prompt)
        assertTrue("No text" in prompt)
    }
}
