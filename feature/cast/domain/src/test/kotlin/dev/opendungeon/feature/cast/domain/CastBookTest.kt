package dev.opendungeon.feature.cast.domain

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.testing.InMemoryStories
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Alex, a girl of sixteen, and Saga, who keeps a secret; the story keeps a card for the mill. */
class CastBookTest {

    private val alex = Character(
        CharacterId("alex"),
        name = "Alex",
        properties = listOf(Property("Age", "sixteen"), Property("Body", "a girl")),
    )
    private val saga = Character(CharacterId("saga"), name = "Saga", secret = Secret.Known("She set the fire."))
    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill")

    private val story = Story(
        id = StoryId("linden"),
        setup = StorySetup(protagonist = alex, cast = listOf(saga), lore = listOf(mill)),
        beats = listOf(Beat(BeatId("dawn"), Beat.Kind.Opening, "Dawn.")),
        title = "Linden Street",
    )

    private val stories = InMemoryStories(story)
    private val book = DefaultCastBook(stories, Counting())

    private class Counting : IdGenerator {
        private var next = 0

        override fun next(): String = "new-${++next}"
    }

    @Test
    fun `the people sheet lists you first, everyone's properties in short, and the lore`() = runTest {
        val sheet = book.people(story.id).first()

        assertEquals(
            PeopleSheet(
                story = story.id,
                title = "Linden Street",
                people = listOf(
                    PersonRow(alex.id, you = true, name = "Alex", role = null, summary = "sixteen · a girl"),
                    PersonRow(saga.id, you = false, name = "Saga", role = null, summary = null),
                ),
                lore = listOf(mill),
            ),
            sheet,
        )
    }

    @Test
    fun `a missing story or person has no sheet`() = runTest {
        assertNull(book.people(StoryId("gone")).first())
        assertNull(book.person(story.id, CharacterId("nobody")).first())
    }

    @Test
    fun `a person's sheet is their whole card, secret included`() = runTest {
        assertEquals(PersonSheet(story.id, saga.id, you = false, card = saga), book.person(story.id, saga.id).first())
        assertEquals(PersonSheet(story.id, alex.id, you = true, card = alex), book.person(story.id, alex.id).first())
    }

    @Test
    fun `an edited card is written over whole, as its text says`() = runTest {
        book.editCard(story.id, saga.id, "Name: Saga\nRole: the miller's daughter")

        val card = book.person(story.id, saga.id).first()?.card
        assertEquals(Character(saga.id, role = "the miller's daughter", name = "Saga"), card)
    }

    @Test
    fun `an edit that says nothing, or names nobody in the story, changes nothing`() = runTest {
        book.editCard(story.id, saga.id, "  \n ")
        book.editCard(story.id, CharacterId("nobody"), "Name: Nobody")

        assertEquals(story.setup, stories.stored(story.id)?.setup)
    }

    @Test
    fun `someone new joins the cast by name or role, and nobody joins with neither`() = runTest {
        assertEquals(Outcome.Success(CharacterId("new-1")), book.addPerson(story.id, " Oren ", ""))
        assertEquals(Outcome.Success(CharacterId("new-2")), book.addPerson(story.id, "", "the ferryman"))
        assertEquals(Outcome.Success(null), book.addPerson(story.id, " ", ""))
        assertEquals(Outcome.Success(null), book.addPerson(StoryId("gone"), "Oren", ""))

        val added = stories.stored(story.id)?.setup?.cast?.drop(1)
        assertEquals(
            listOf(
                Character(CharacterId("new-1"), name = "Oren"),
                Character(CharacterId("new-2"), role = "the ferryman"),
            ),
            added,
        )
    }
}
