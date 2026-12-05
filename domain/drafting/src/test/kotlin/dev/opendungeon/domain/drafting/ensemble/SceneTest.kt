package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Unsent
import kotlin.test.Test
import kotlin.test.assertEquals

class SceneTest {

    @Test
    fun `before any move the scene is the cast named in the latest beats`() {
        assertEquals(setOf(skippa.id), Scene.next(ensembleStory()))
    }

    @Test
    fun `the latest move's scene carries on`() {
        val story = ensembleStory(move(skippaMoves, Act.Say, "\"Mom.\"", scene = setOf(skippa.id, biscuit.id)))
        assertEquals(setOf(skippa.id, biscuit.id), Scene.next(story))
    }

    @Test
    fun `the player's scene wins, in the cast's order`() {
        val story = ensembleStory().copy(unsent = Unsent(scene = setOf(biscuit.id, skippa.id)))
        assertEquals(listOf(skippa.id, biscuit.id), Scene.next(story).toList())
    }
}
