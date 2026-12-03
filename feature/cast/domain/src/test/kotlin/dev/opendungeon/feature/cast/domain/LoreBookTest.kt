package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** The story keeps a card for the mill on Linden Street. */
class LoreBookTest {

    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Where the river bends")
    private val story =
        Story(
            id = StoryId("linden"),
            setup = StorySetup(lore = listOf(mill)),
            beats = listOf(Beat(BeatId("dawn"), Beat.Kind.Opening, "Dawn.")),
        )

    private val stories = InMemoryStories(story)
    private val cards = DefaultLoreBook(stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    private val lore: List<LoreCard>? get() = stories.stored(story.id)?.setup?.lore

    @Test
    fun `a card is written in place of the one it names`() = runTest {
        val put = cards.putLore(story.id, mill.id, LoreKind.Place, "The Burnt Mill", "Ash by the river")

        assertEquals(Outcome.Success(mill.id), put)
        assertEquals(listOf(LoreCard(mill.id, LoreKind.Place, "The Burnt Mill", "Ash by the river")), lore)
    }

    @Test
    fun `a card naming none is new, after the others`() = runTest {
        val put = cards.putLore(story.id, null, LoreKind.Thing, "Grandpa's key", "")

        assertEquals(Outcome.Success(LoreId("new-1")), put)
        assertEquals(listOf(mill, LoreCard(LoreId("new-1"), LoreKind.Thing, "Grandpa's key")), lore)
    }

    @Test
    fun `a blank name, a gone card or a gone story keeps nothing`() = runTest {
        assertEquals(Outcome.Success(null), cards.putLore(story.id, null, LoreKind.Thing, "  ", "A key"))
        assertEquals(Outcome.Success(null), cards.putLore(story.id, LoreId("gone"), LoreKind.Thing, "Key", ""))
        assertEquals(Outcome.Success(null), cards.putLore(StoryId("gone"), null, LoreKind.Thing, "Key", ""))

        assertEquals(listOf(mill), lore)
    }
}
