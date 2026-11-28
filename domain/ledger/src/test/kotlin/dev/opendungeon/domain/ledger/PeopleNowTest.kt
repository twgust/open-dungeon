package dev.opendungeon.domain.ledger

import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PeopleNowTest {

    private val pip = Character(
        id = CharacterId("pip"),
        name = "Pip",
        role = "the emperor's cat",
        properties = listOf(Property("Species", "house cat"), Property("Age", "nine lives in")),
    )
    private val dawn = BeatId("dawn")
    private val story = Story(
        id = StoryId("throne"),
        setup = StorySetup(protagonist = Character(CharacterId("you"), name = "Ash"), cast = listOf(pip)),
        beats = listOf(Beat(dawn, Beat.Kind.Opening, "Pip is crowned.")),
    )

    @Test
    fun `people read as the ledger has them now, each label once, the rest of the card untouched`() = runTest {
        val crowned = Fact(
            id = FactId("crowned"),
            text = "Emperor of the Nine Moons",
            about = setOf(pip.id),
            property = "Title",
            since = Moment.At(dawn),
        )
        val older = Fact(
            id = FactId("older"),
            text = "eight lives in",
            about = setOf(pip.id),
            property = "Age",
            since = Moment.At(dawn),
            replaces = CreationFacts.propertyId(pip.id, "Age"),
        )
        val ledgers = InMemoryLedgers()
        ledgers.append(
            story.id,
            listOf(
                LedgerOp.Establish(OpId("1"), Source.Player, crowned),
                LedgerOp.Establish(OpId("2"), Source.Player, older),
            ),
        )

        val now = DefaultPeopleNow(ledgers)(story).setup.cast.single()

        assertEquals(
            listOf(
                Property("Species", "house cat"),
                Property("Title", "Emperor of the Nine Moons"),
                Property("Age", "eight lives in"),
            ),
            now.properties,
        )
        assertEquals(pip.copy(properties = now.properties), now)
    }
}
