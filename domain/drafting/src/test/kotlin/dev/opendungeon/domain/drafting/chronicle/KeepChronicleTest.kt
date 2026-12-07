package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class KeepChronicleTest {

    private val read = Passage(
        PassageId("read"),
        listOf("Gus found Slippa."),
        played.beats.subList(1, 3).map { it.id },
        Passage.fingerprintOf(played.beats.subList(1, 3)),
    )
    private val own = read.copy(
        id = PassageId("own"),
        lines = listOf("Mine."),
        beats = listOf(played.beats[3].id),
        kept = true,
    )

    private fun keep(story: Story, block: suspend TestScope.(InMemoryStories) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val stories = InMemoryStories(story)
            val job = launch { DefaultKeepChronicle(stories)(story.id) }
            block(stories)
            job.cancel()
        }

    @Test
    fun `nothing is summarized unasked`() = keep(played) { stories ->
        stories.save(stories.stored(RABBIT)!!.let { it.copy(beats = it.beats + turn("t3")) })

        assertEquals(emptyList(), stories.stored(RABBIT)!!.chronicle.passages)
    }

    @Test
    fun `a rewound or reworded beat takes the lines read from it, the player's own stay while their beats do`() =
        keep(played.copy(chronicle = Chronicle(listOf(read, own)))) { stories ->
            val reworded = played.beats.mapIndexed { index, beat -> if (index == 2) beat.edited("A cat.") else beat }
            stories.save(stories.stored(RABBIT)!!.copy(beats = reworded))

            assertEquals(listOf(own), stories.stored(RABBIT)!!.chronicle.passages)

            stories.save(stories.stored(RABBIT)!!.copy(beats = played.beats.take(3)))

            assertEquals(emptyList(), stories.stored(RABBIT)!!.chronicle.passages)
        }

    @Test
    fun `passages telling a beat twice are set right`() {
        val (beats, told) = toldStory(exchanges = 3)
        val twice = told + told.map { it.copy(id = PassageId("${it.id.value}b")) }
        keep(story(*beats.toTypedArray(), chronicle = Chronicle(twice))) { stories ->
            assertEquals(told, stories.stored(RABBIT)!!.chronicle.passages)
        }
    }
}
