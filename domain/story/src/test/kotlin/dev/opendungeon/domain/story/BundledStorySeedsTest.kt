package dev.opendungeon.domain.story

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BundledStorySeedsTest {

    private val seeds = BundledStorySeeds().all

    @Test
    fun `no two seeds share an id, nor any of their parts`() {
        val ids = seeds.flatMap { seed ->
            val story = seed.story
            listOf(story.id.value) + story.beats.map { it.id.value } + story.setup.people.map { it.id.value } +
                story.setup.lore.map { it.id.value }
        }
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `every seed begins at its opening, with every part whole`() = seeds.forEach { seed ->
        val story = seed.story
        assertEquals(listOf(Beat.Kind.Opening), story.beats.map(Beat::kind))
        assertTrue(story.beats.single().text.length <= Story.MAX_BEAT_LENGTH)
        assertTrue(story.setup.instructions.length < StorySetup.MAX_INSTRUCTIONS_LENGTH)
        assertTrue(story.setup.essentials.length < StorySetup.MAX_ESSENTIALS_LENGTH)
        assertTrue(story.style.note.orEmpty().length < StoryStyle.MAX_NOTE_LENGTH)
        story.setup.people.forEach { assertTrue(CardText.of(it).length <= CardText.MAX_LENGTH, "${it.name}") }
        story.setup.lore.forEach {
            assertTrue(it.description.orEmpty().length <= LoreCard.MAX_DESCRIPTION_LENGTH, it.name)
        }
    }

    @Test
    fun `Skippa bunny is played as Gus, with Skippa beside him`() {
        val setup = SkippaBunny.SEED.story.setup
        assertEquals("Gus", setup.protagonist?.name)
        assertEquals(listOf("Skippa", "Biscuit"), setup.cast.map { it.name })
        assertEquals(listOf("House"), setup.lore.map { it.name })
        assertTrue(SkippaBunny.SEED.story.beats.single().text.endsWith("Skippa suddenly-"))
    }
}
