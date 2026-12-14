package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.BeatId
import dev.opendungeon.domain.story.BuiltInPresets
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Chronicle
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySetup
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AssembleContextTest {

    private val assemble = DefaultAssembleContext()

    private val you = Character(CharacterId("you"), name = "Alex", properties = listOf(Property("Age", "sixteen")))
    private val maren = Character(
        CharacterId("maren"),
        role = "reliquary keeper",
        name = "Maren Kask",
        wants = "To buy back the relic her brother sold",
        secret = Secret.Sealed("She forged the relic herself"),
    )
    private val oren = Character(CharacterId("oren"), role = "the ferryman", name = "Oren", triggers = "ferry,boat")
    private val mill = LoreCard(LoreId("mill"), LoreKind.Place, "The Old Mill", "Burned down the summer Mom left")

    private val story = Story(
        id = StoryId("salt"),
        setup = StorySetup(
            instructions = "You narrate a gothic heist.",
            essentials = "A salt-war border town. You owe the wardens a cargo you sank.",
            protagonist = you,
            cast = listOf(maren, oren),
            lore = listOf(mill),
        ),
        beats = listOf(
            Beat(BeatId("b1"), Beat.Kind.Opening, "Rain falls on the salt flats and does not wash them."),
            Beat(BeatId("b2"), Beat.Kind.Turn, "I knock on the reliquary door", TurnMode.Do),
            Beat(BeatId("b3"), Beat.Kind.Narration, "Maren opens it a crack. \"We're closed.\""),
            Beat(BeatId("b4"), Beat.Kind.Turn, "I need passage across before dawn.", TurnMode.Say),
        ),
        style = StoryStyle(note = "Tense, terse, wet."),
    )

    private fun user(messages: List<ChatMessage>): String = (messages.last() as ChatMessage.User).text

    @Test
    fun `the request for the next beat`() {
        assertGolden("beat-next", assemble(story, story.beats.size, BeatAsk.Next(), 8_000).transcript())
    }

    @Test
    fun `what the player asks of one beat ends the request, after the last action, as out-of-character guidance`() {
        val written = story.copy(beats = story.beats + Beat(BeatId("b5"), Beat.Kind.Narration, "She laughs."))
        val ask = BeatAsk.Again(guide = "Maren lies.", reason = "Make it shorter.", lead = BeatLead.SomethingHappens)

        assertGolden("beat-again", assemble(written, story.beats.size, ask, 8_000).transcript())
    }

    @Test
    fun `a direction stays in the story before the beat written under it, as a note typed into the story would`() {
        val guide = "Maren is afraid of you."
        val guided = story.copy(
            beats = story.beats +
                Beat(BeatId("b5"), Beat.Kind.Narration, "She looks past you.", guide = guide) +
                Beat(BeatId("b6"), Beat.Kind.Narration, "\"Go,\" she breathes.", guide = guide),
        )

        val sent = user(assemble(guided, guided.beats.size, BeatAsk.Next(), 8_000))
        val inPlace = "before dawn.\"\n\n[OOC GUIDANCE: $guide]\n\nShe looks past you.\n\n"
        assertTrue(inPlace in sent, sent)
        assertEquals(1, Regex("afraid").findAll(sent).count(), "Beats written one after another under it get it once")
        assertTrue(sent.endsWith("\"Go,\" she breathes."), sent)
    }

    @Test
    fun `every beat is paced to the story's length in the author's note, after the standing note`() {
        val long = story.copy(style = story.style.copy(length = StoryStyle.Length.Long))

        val onTurn = user(assemble(long, 4, BeatAsk.Next(), 8_000))
        val note = "[Author's note: Tense, terse, wet. Each reply is one short moment of about 145 words. It starts " +
            "after the last line, which has already happened, and gets to the dialogue or event right away.]\n\n> You say,"
        assertTrue(note in onTurn, onTurn)
    }

    @Test
    fun `a story with nothing set up still makes a request, from the default instructions`() {
        val bare = Story(StoryId("bare"), StorySetup(), listOf(Beat(BeatId("b1"), Beat.Kind.Opening, "Rain.")))

        assertGolden("beat-bare", assemble(bare, 1, BeatAsk.Next(), 8_000).transcript())
        assertEquals(
            BuiltInPresets.DEFAULT_INSTRUCTIONS.text,
            (assemble(bare, 1, BeatAsk.Next(), 8_000).first() as ChatMessage.System).text,
        )
    }

    @Test
    fun `the last action ends the request once, and continuing ends on what a model wrote last`() {
        val onTurn = user(assemble(story, 4, BeatAsk.Next(), 8_000))
        val ending = "right away.]\n\n> You say, \"I need passage across before dawn.\""
        assertTrue(onTurn.endsWith(ending), onTurn)
        assertEquals(1, Regex("passage across").findAll(onTurn).count())

        val onNarration = user(assemble(story, 3, BeatAsk.Next(), 8_000))
        assertTrue(onNarration.endsWith("right away.]\n\nMaren opens it a crack. \"We're closed.\""))
    }

    @Test
    fun `the story is as many whole actions back from the newest as fit, never one skipped for an older`() {
        val long = story.copy(
            beats = listOf(Beat(BeatId("b0"), Beat.Kind.Opening, "Old. ".repeat(1_000))) + story.beats.drop(1),
            setup = StorySetup(),
            style = StoryStyle(),
        )
        val tight = user(assemble(long, 4, BeatAsk.Next(), 1_000))
        assertTrue("Recent Story:\n> You knock on the reliquary door.\n\nMaren opens" in tight, tight)
        assertFalse("Old." in tight)

        val roomy = user(assemble(long, 4, BeatAsk.Next(), 8_000))
        assertTrue("Recent Story:\nOld. Old." in roomy)
    }

    @Test
    fun `the summary tells what the story sent leaves out, before it, and nothing the story sent tells`() {
        val old = Beat(BeatId("b0"), Beat.Kind.Opening, "Old. ".repeat(1_000))
        val long = story.copy(beats = listOf(old) + story.beats.drop(1), setup = StorySetup(), style = StoryStyle())

        fun told(vararg beats: Beat, line: String) =
            Passage(PassageId(line), listOf(line), beats.map(Beat::id), Passage.fingerprintOf(beats.toList()))
        val chronicle = Chronicle(
            listOf(
                told(old, line = "Salt ruined the town."),
                told(long.beats[1], long.beats[2], line = "Maren refused."),
            ),
        )
        val summarized = long.copy(chronicle = chronicle)

        val tight = user(assemble(summarized, 4, BeatAsk.Next(), 1_000))
        assertTrue("Story Summary:\n- Salt ruined the town.\n\nRecent Story:\n> You knock" in tight, tight)
        assertFalse("Maren refused." in tight, "its beats were sent word for word")

        val roomy = user(assemble(summarized, 4, BeatAsk.Next(), 8_000))
        assertFalse("Story Summary:" in roomy, "the whole story fits")
    }

    @Test
    fun `lines out of date with their beats are never sent`() {
        val old = Beat(BeatId("b0"), Beat.Kind.Opening, "Old. ".repeat(1_000))
        val long = story.copy(beats = listOf(old) + story.beats.drop(1), setup = StorySetup(), style = StoryStyle())
        val stale = Passage(PassageId("p"), listOf("Salt ruined the town."), listOf(old.id), "not what it reads")

        val tight = user(assemble(long.copy(chronicle = Chronicle(listOf(stale))), 4, BeatAsk.Next(), 1_000))

        assertFalse("Story Summary:" in tight, tight)
    }

    @Test
    fun `a card comes in once its trigger is said lately, by name unless the player wrote triggers`() {
        val lore = StoryCards.section(story.setup, actions(story), budget = 400)

        assertEquals(
            "World Lore:\nName: Maren Kask\nRole: reliquary keeper\nWants: To buy back the relic her brother sold\n" +
                "Secret: She forged the relic herself",
            lore,
        )
        val sailing = actions(story) + "> You ask about the boat."
        assertTrue("Name: Oren" in StoryCards.section(story.setup, sailing, budget = 400).orEmpty())
        val pastTheMill = actions(story) + "The old mill smokes."
        assertTrue("The Old Mill: Burned down" in StoryCards.section(story.setup, pastTheMill, budget = 400).orEmpty())
    }

    @Test
    fun `triggers match as written, spaces and all, anywhere in a word`() {
        val setup = StorySetup(
            lore = listOf(
                LoreCard(LoreId("cat"), LoreKind.Thing, "Cat", "A cat.", triggers = "cat "),
                LoreCard(LoreId("boat"), LoreKind.Thing, "Boat", "A boat.", triggers = "boat"),
            ),
        )

        assertEquals("World Lore:\nBoat: A boat.", StoryCards.section(setup, listOf("Two boats and a catalog."), 400))
        assertEquals("World Lore:\nCat: A cat.", StoryCards.section(setup, listOf("The cat sleeps."), 400))
    }

    @Test
    fun `only the latest actions are read for triggers, more as the cards have more room`() {
        val actions = listOf("The boat sinks.", "One.", "Two.", "Three.", "Four.")

        assertNull(StoryCards.section(story.setup, actions, budget = 500), "four actions while the room is small")
        assertTrue("Name: Oren" in StoryCards.section(story.setup, actions, budget = 600).orEmpty(), "six past 500")
    }

    @Test
    fun `cards said most lately come first, then the most said, and one that does not fit leaves room for the next`() {
        val setup = StorySetup(
            lore = listOf(
                LoreCard(LoreId("a"), LoreKind.Thing, "Anchor", "An anchor."),
                LoreCard(LoreId("b"), LoreKind.Thing, "Bell", "A bell."),
                LoreCard(LoreId("c"), LoreKind.Thing, "Chain", "A chain. ".repeat(40).trim()),
                LoreCard(LoreId("d"), LoreKind.Thing, "Drum", "A drum."),
            ),
        )
        val actions = listOf("Anchor, anchor, bell.", "A drum and a chain.", "The bell rings.")

        assertEquals(
            "World Lore:\nBell: A bell.\n\nDrum: A drum.\n\nAnchor: An anchor.",
            StoryCards.section(setup, actions, budget = 20),
        )
    }

    @Test
    fun `past the share for parts sent every beat, the note stays, the essentials are cut and the instructions go`() {
        val crowded = story.copy(
            setup = story.setup.copy(
                essentials = (1..120).joinToString("\n") { "Line $it of what always holds." },
                protagonist = null,
            ),
        )

        val messages = assemble(crowded, 4, BeatAsk.Next(), 1_000)

        val text = user(messages)
        assertEquals(1, messages.size, "no system prompt was left room")
        assertTrue(text.startsWith("Line 1 of what always holds.\nLine 2"))
        assertFalse("Line 120" in text)
        assertTrue("[Author's note: Tense, terse, wet. Each reply" in text)
        assertTrue(ContextRules.tokens(text) <= 1_000)
    }

    private fun actions(story: Story): List<String> = story.beats.map(ActionText::of)
}
