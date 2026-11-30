package dev.opendungeon.domain.context

import dev.opendungeon.domain.ledger.Audience
import dev.opendungeon.domain.ledger.CreationFacts
import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Moment
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.Perception
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryTime
import dev.opendungeon.domain.ledger.testing.InMemoryLedgers
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AssembleNarrationTest {

    private val you = Character(CharacterId("alex"), name = "Alex", properties = listOf(Property("Body", "a boy")))
    private val helga =
        Character(CharacterId("helga"), name = "Helga Berg", secret = Secret.Sealed("She reads the post"))
    private val pip = Character(CharacterId("pip"), name = "Pip")
    private val id = StoryId("linden")
    private val ledgers = InMemoryLedgers()
    private val assemble = DefaultAssembleNarration(ledgers)

    /** [count] beats: an opening, then a turn and its answer in turn, each [length] characters or so. */
    private fun story(count: Int, length: Int = 10) = Story(
        id = id,
        setup = StorySetup(protagonist = you, cast = listOf(helga, pip)),
        beats = (1..count).map { n ->
            val kind = when {
                n == 1 -> Beat.Kind.Opening
                n % 2 == 0 -> Beat.Kind.Turn
                else -> Beat.Kind.Narration
            }
            Beat(BeatId("b$n"), kind, "Beat $n. ".padEnd(length, '.'))
        },
    )

    private fun beat(n: Int) = BeatId("b$n")

    /** Scenes for beats [from] through [to] of a story's model beats, as the reader leaves them. */
    private suspend fun read(through: Int, from: Int = 1, time: (Int) -> String? = { null }) {
        val ops = (from..through).filter { it == 1 || it % 2 == 1 }.map { n ->
            LedgerOp.Scene(OpId("scene-$n"), Source.Scraper(beat(n)), beat(n), time(n)?.let(::StoryTime), emptySet())
        }
        ledgers.append(id, ops)
    }

    private suspend fun establish(fact: Fact, knownBy: Set<CharacterId> = setOf(you.id)) {
        val beat = (fact.since as Moment.At).beat
        val source = Source.Scraper(beat)
        ledgers.append(
            id,
            listOf(LedgerOp.Establish(OpId("e-${fact.id.value}"), source, fact)) + knownBy.map { who ->
                val perception =
                    Perception(PerceptionId("p-${fact.id.value}-${who.value}"), fact.id, who, fact.since, How.Witnessed)
                LedgerOp.Perceive(OpId(perception.id.value), source, perception)
            },
        )
    }

    @Test
    fun `a short story is told whole, with nothing to remember`() = runTest {
        val context = assemble(story(3))

        assertEquals(story(3).beats, context.recent)
        assertFalse(context.earlierLeftOut)
        assertEquals(emptyList(), context.memory)
    }

    @Test
    fun `once the ledger has read a long story, only the latest exchanges are told`() = runTest {
        val long = story(21)
        read(through = 21)

        val context = assemble(long)

        assertEquals(long.beats.takeLast(Window.RECENT), context.recent)
        assertTrue(context.earlierLeftOut)
    }

    @Test
    fun `beats the ledger has not read yet are told, with the turn they answer`() = runTest {
        val long = story(21)
        read(through = 9)

        val context = assemble(long)

        assertEquals(beat(10), context.recent.first().id)
        assertEquals(long.beats.last(), context.recent.last())
    }

    @Test
    fun `the window never starts on an answer without its turn`() = runTest {
        val long = story(20)
        read(through = 19)

        val context = assemble(long)

        assertEquals(Beat.Kind.Turn, context.recent.first().kind)
    }

    @Test
    fun `an unread run longer than the budget is cut from the oldest end, keeping the newest`() = runTest {
        val long = story(40, length = 1_000)

        val context = assemble(long)

        assertEquals(ContextBudget.Default.window / 1_000, context.recent.size)
        assertEquals(long.beats.last(), context.recent.last())
    }

    @Test
    fun `facts are dated, replaced ones until they stopped holding, and properties now stay on the cards`() = runTest {
        val long = story(9)
        read(through = 9) { n -> if (n >= 5) "Sunday dawn" else "Thursday" }
        val girl = Fact(
            id = FactId("girl"),
            text = "a girl",
            about = setOf(you.id),
            property = "Body",
            since = Moment.At(beat(5)),
            replaces = CreationFacts.propertyId(you.id, "Body"),
            audience = Audience.Visible,
        )
        establish(girl)
        establish(
            Fact(FactId("fair"), "The fair opened", since = Moment.At(beat(3)), audience = Audience.Public),
            emptySet(),
        )

        val context = assemble(long)

        assertEquals("a girl", context.setup.protagonist?.property("Body")?.value)
        assertEquals(
            listOf(
                Memory(
                    "a boy",
                    setOf(you.id),
                    "Body",
                    When.Start,
                    When.At(StoryTime("Sunday dawn"), 4),
                    public = false,
                ),
                Memory("The fair opened", emptySet(), null, When.At(StoryTime("Thursday"), 6), null, public = true),
            ),
            context.memory,
        )
        assertEquals(StoryTime("Sunday dawn"), context.now)
    }

    @Test
    fun `what the player's character never learned stays out`() = runTest {
        read(through = 3)
        establish(
            Fact(FactId("plan"), "Helga plans to call the police", setOf(helga.id), since = Moment.At(beat(3))),
            setOf(helga.id),
        )

        val context = assemble(story(3))

        assertEquals(emptyList(), context.memory)
        assertFalse(context.memory.any { "post" in it.text })
    }

    @Test
    fun `a beat written again is told without what was read from the version turned down`() = runTest {
        read(through = 3)
        establish(Fact(FactId("key"), "Helga gave Alex the key", setOf(helga.id, you.id), since = Moment.At(beat(3))))

        assertEquals(1, assemble(story(3)).memory.size)
        val again = assemble(story(3), upTo = 2)

        assertEquals(emptyList(), again.memory)
        assertEquals(story(3).beats.take(2), again.recent)
    }

    @Test
    fun `someone met in play is in the setup the narrator is given, until a beat before they came`() = runTest {
        read(through = 3)
        val lina = CharacterId("lina")
        ledgers.append(id, listOf(LedgerOp.Meet(OpId("m"), Source.Scraper(beat(3)), beat(3), lina, "Lina", "a niece")))

        assertEquals(Character(lina, role = "a niece", name = "Lina"), assemble(story(3)).setup.cast.last())
        assertFalse(assemble(story(3), upTo = 2).setup.cast.any { it.id == lina })
    }

    @Test
    fun `over budget, facts about the people in the scene are kept first, then the newest`() = runTest {
        val long = story(21)
        read(through = 21)
        val words = "x".repeat(ContextBudget.Default.memory / 4)
        establish(Fact(FactId("old-pip"), "Pip $words", setOf(pip.id), since = Moment.At(beat(3))))
        establish(Fact(FactId("old"), "Old $words", since = Moment.At(beat(5))))
        establish(Fact(FactId("new"), "New $words", since = Moment.At(beat(7))))
        establish(Fact(FactId("newest"), "Newest $words", since = Moment.At(beat(9))))
        val pipInScene = long.copy(beats = long.beats.dropLast(1) + Beat(beat(21), Beat.Kind.Narration, "Pip waves."))

        val context = assemble(pipInScene)

        assertEquals(listOf("Pip", "New", "Newest"), context.memory.map { it.text.substringBefore(' ') })
        assertEquals(1, context.memoryLeftOut)
    }

    @Test
    fun `what the player's character has pinned is always kept, whatever the budget`() = runTest {
        val long = story(40, length = 1_000)
        read(through = 39)
        establish(Fact(FactId("pip"), "Pip keeps bees", setOf(pip.id), since = Moment.At(beat(3))))
        establish(Fact(FactId("fair"), "The fair is on Sunday", since = Moment.At(beat(5))))
        ledgers.append(id, listOf(LedgerOp.Pin(OpId("pin"), Source.Player, FactId("pip"), you.id, pinned = true)))

        val context = assemble(long, budget = ContextBudget(window = 4_000, memory = 0))

        assertEquals(listOf("Pip keeps bees"), context.memory.map { it.text })
        assertEquals(1, context.memoryLeftOut)
    }

    @Test
    fun `a small model's budget holds fewer beats and facts, and the newest beat always goes in`() = runTest {
        val long = story(40, length = 1_000)
        val small = ContextBudget(window = 4_000, memory = 0)
        read(through = 39)
        establish(Fact(FactId("pip"), "Pip keeps bees", setOf(pip.id), since = Moment.At(beat(3))))

        val context = assemble(long, budget = small)

        assertEquals(4, context.recent.size)
        assertTrue(context.memory.isEmpty())
        assertEquals(1, context.memoryLeftOut)
        assertEquals(1, assemble(long, budget = ContextBudget(window = 10, memory = 0)).recent.size)
    }
}
