package dev.opendungeon.domain.drafting.ensemble

import dev.opendungeon.domain.story.Act
import dev.opendungeon.domain.story.Actor
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals

class PerceivedTest {

    private val said = move(Actor.Player, Act.Say, "Quiet.", scene = setOf(skippa.id))
    private val thought = move(Actor.Player, Act.Think, "She'll never know.", scene = setOf(skippa.id, biscuit.id))
    private val barks = move(biscuitMoves, Act.Do, "Biscuit barks.", scene = setOf(biscuit.id))
    private val story = ensembleStory(said, thought, barks)

    @Test
    fun `a character perceives the moves made while they were in the scene, and never a thought`() {
        assertEquals(listOf("open", said.id.value), Perceived.by(skippa.id, story.beats).map { it.id.value })
        assertEquals(listOf("open", barks.id.value), Perceived.by(biscuit.id, story.beats).map { it.id.value })
    }

    @Test
    fun `a beat from before moves were recorded was everyone's, but a thought turn never was`() {
        val old = Beat(BeatId("t"), Beat.Kind.Turn, "I wonder.", TurnMode.Think)
        assertEquals(emptyList(), Perceived.by(skippa.id, listOf(old)))
        assertEquals(emptyList(), Perceived.byNarrator(listOf(old)))
    }

    @Test
    fun `the narrator perceives everything but thoughts`() {
        assertEquals(story.beats - thought, Perceived.byNarrator(story.beats))
    }
}
