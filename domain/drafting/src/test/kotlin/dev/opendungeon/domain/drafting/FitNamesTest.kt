package dev.opendungeon.domain.drafting

import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.generation.ChatMessage
import dev.opendungeon.domain.generation.GenerationError
import dev.opendungeon.domain.story.CastMember
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.DefaultSentenceBuilder
import dev.opendungeon.domain.story.Habit
import dev.opendungeon.domain.story.Phrase
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret
import dev.opendungeon.domain.story.Voice
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class FitNamesTest {

    private val draft = fullDraft.copy(
        genres = listOf(Phrase.Offered("Slice of life")),
        premise = Phrase.Offered("You inherit your aunt's failing café."),
    )

    private val kael = Character(
        id = CharacterId("p-1"),
        role = "barista",
        name = "Kael Voss",
        properties = listOf(Property("Gender", "man"), Property("Has", "Kael's old apron")),
        habits = listOf(Habit("Kael hums", "when the milk burns")),
        voice = Voice(examples = listOf("Kael Voss, at your service.")),
        secret = Secret.Sealed("Voss is not his real name; Kael Voss owes the landlord"),
    )
    private val ida =
        Character(
            id = CharacterId("p-2"),
            role = "regular",
            name = "Ida",
            properties = listOf(Property("Gender", "woman")),
        )
    private val elara =
        Character(
            id = CharacterId("p-3"),
            role = "baker",
            name = "Elara",
            properties = listOf(Property("Gender", "woman")),
        )

    private val marlow = Character(
        id = CharacterId("p-4"),
        role = "landlord",
        name = "Marlow Finch",
        properties = listOf(Property("Gender", "man")),
    )
    private val karen = CastMember(Character(CharacterId("m"), name = "Karen"), CastMember.Origin.Own, inStory = true)

    private fun renames(vararg names: Pair<Int, String>): Outcome<Any, GenerationError> =
        Outcome.Success(RenamesPayload(names.map { (person, name) -> RenamePayload(person, name) }))

    @Test
    fun `nobody with a fresh name costs a request`() = runTest {
        val generator = QueuedStructuredGenerator()

        val named = fitNames(generator)(listOf(ida), draft, englishNaming, drafter)

        assertEquals(Outcome.Success(listOf(ida)), named)
        assertEquals(emptyList(), generator.requests)
    }

    @Test
    fun `a worn name is replaced, everywhere the person's lines use it, and nobody else changes`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Tom Webb"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(kael, ida), draft, englishNaming, drafter),
        ).value

        assertEquals(
            listOf(
                kael.copy(
                    name = "Tom Webb",
                    properties = listOf(Property("Gender", "man"), Property("Has", "Tom's old apron")),
                    habits = listOf(Habit("Tom hums", "when the milk burns")),
                    voice = Voice(examples = listOf("Tom Webb, at your service.")),
                    secret = Secret.Sealed("Webb is not his real name; Tom Webb owes the landlord"),
                ),
                ida,
            ),
            named,
        )
        assertEquals(1, generator.requests.size)
    }

    @Test
    fun `the request goes to the drafting model, tuned, in the draft's session, with a described schema`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Tom Webb"))

        fitNames(generator)(listOf(kael), draft, englishNaming, drafter)

        val request = generator.requests.single()
        assertEquals(drafter.model, request.model)
        assertEquals(drafter.tuning, request.tuning)
        assertEquals("draft-7", request.sessionId)
        assertEquals(RenamesPayload.DESCRIPTIONS, request.descriptions)
        assertEquals(listOf(RenamesPayload.EXAMPLE), request.examples)
    }

    @Test
    fun `a worn or taken answer is turned down and asked for again`() = runTest {
        val taken = CastMember(Character(CharacterId("m"), name = "Lisa"), CastMember.Origin.Own, inStory = true)
        val generator = QueuedStructuredGenerator(
            renames(1 to "Lyra", 2 to "lisa"),
            renames(1 to "Sanna", 2 to "Petra"),
        )

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(elara, kael), draft.copy(cast = listOf(taken)), englishNaming, drafter),
        ).value

        assertEquals(listOf("Sanna", "Petra"), named.map { it.name })
        val retry = generator.requests[1].messages.filterIsInstance<ChatMessage.User>().single().text
        assertTrue("Turned down, so never use: Elara, Kael Voss, Lyra\n" in retry, retry)
        assertTrue("Already in the story: Lisa" in retry, retry)
    }

    @Test
    fun `two people are never given the same name`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Sanna", 2 to "Sanna"), renames(1 to "Petra"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(elara, kael), draft, englishNaming, drafter),
        ).value

        assertEquals(listOf("Sanna", "Petra"), named.map { it.name })
        val retry = generator.requests[1].messages.filterIsInstance<ChatMessage.User>().single().text
        assertTrue("1. Kael Voss, barista" in retry, retry)
        assertTrue("Already in the story: Sanna" in retry, retry)
    }

    @Test
    fun `someone the model keeps misnaming is given a name on offer`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Lyra"), renames(1 to "Marlowe"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(elara, kael), draft.copy(cast = listOf(karen)), englishNaming, drafter),
        ).value

        assertEquals(listOf("Lisa", "Gary Johnson"), named.map { it.name })
        assertEquals(FitNames.ATTEMPTS, generator.requests.size)
    }

    @Test
    fun `a tradition with nothing on offer leaves a model that keeps missing unusable`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Lyra"), renames(1 to "Kaelith"))

        assertEquals(
            Outcome.Failure(DraftingError.Unusable),
            fitNames(generator)(listOf(elara), draft, Naming(tradition("open"), NameSample.NONE), drafter),
        )
    }

    @Test
    fun `a name nobody in the setting carries is renamed, though no list calls it worn`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Gary Doyle"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(marlow, ida), draft, englishNaming, drafter),
        ).value

        assertEquals(listOf("Gary Doyle", "Ida"), named.map { it.name })
        val ask = generator.requests.single().messages.filterIsInstance<ChatMessage.User>().single().text
        assertTrue("Turned down, so never use: Marlow Finch\n" in ask, ask)
        assertTrue("- Men: Gary, James, Tom" in ask, ask)
    }

    @Test
    fun `an answer off the setting's names is turned down too`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Rowan Finch"), renames(1 to "James Webb"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(marlow), draft, englishNaming, drafter),
        ).value

        assertEquals(listOf("James Webb"), named.map { it.name })
        val retry = generator.requests[1].messages.filterIsInstance<ChatMessage.User>().single().text
        assertTrue("Turned down, so never use: Marlow Finch, Rowan Finch\n" in retry, retry)
    }

    @Test
    fun `someone who is not human keeps a name of their own`() = runTest {
        val generator = QueuedStructuredGenerator()
        val cat = Character(CharacterId("c"), name = "Mister Pockets", properties = listOf(Property("Species", "cat")))

        val named = fitNames(generator)(listOf(cat), draft, englishNaming, drafter)

        assertEquals(Outcome.Success(listOf(cat)), named)
        assertEquals(emptyList(), generator.requests)
    }

    @Test
    fun `an answer for someone not on the list is ignored`() = runTest {
        val generator = QueuedStructuredGenerator(renames(2 to "Sanna"), renames(1 to "Petra"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(generator)(listOf(elara), draft, englishNaming, drafter),
        ).value

        assertEquals(listOf("Petra"), named.map { it.name })
    }

    @Test
    fun `a worn name the player wrote is theirs and stays`() = runTest {
        val generator = QueuedStructuredGenerator(renames(1 to "Tom Webb"))

        val named = assertIs<Outcome.Success<List<Character>>>(
            fitNames(
                generator,
            )(listOf(elara, kael), draft, englishNaming, drafter, playerWords = listOf("my aunt Elara")),
        ).value

        assertEquals(listOf("Elara", "Tom Webb"), named.map { it.name })
    }

    @Test
    fun `a failed request keeps its reason`() = runTest {
        val generator = QueuedStructuredGenerator(Outcome.Failure(GenerationError.Refused))

        assertEquals(
            Outcome.Failure(DraftingError.Generation(GenerationError.Refused)),
            fitNames(generator)(listOf(kael), draft, englishNaming, drafter),
        )
    }

    @Test
    fun `a rename swaps whole words only, and keeps a title`() {
        val doctor = Character(
            id = CharacterId("d"),
            name = "Dr. Aris Thorne",
            habits = listOf(Habit("Thorne taps the Thornefield file")),
            wants = "To make Aris proud",
        )

        val renamed = doctor.renamed("Dr. Hanna Berg")

        assertEquals("Dr. Hanna Berg", renamed.name)
        assertEquals(listOf(Habit("Berg taps the Thornefield file")), renamed.habits)
        assertEquals("To make Aris proud", renamed.wants, "only the first and last words follow the rename")
    }

    @Test
    fun `the prompt for new names`() {
        val prompt = RenamePrompt(StoryBrief(DefaultSentenceBuilder()), NamingNotes(BundledNamingGuide()))

        assertGolden(
            "rename",
            prompt.messages(
                draft,
                englishNaming,
                listOf(kael, elara),
                turnedDown = listOf("Kael Voss", "Elara"),
                taken = listOf("Ida"),
            )
                .transcript(),
        )
    }

    @Test
    fun `no secret reaches the prompt for new names`() {
        val prompt = RenamePrompt(StoryBrief(DefaultSentenceBuilder()), NamingNotes(BundledNamingGuide()))

        val text = prompt.messages(draft, englishNaming, listOf(kael), listOf("Kael Voss"), emptyList()).transcript()

        assertTrue("landlord" !in text)
    }
}
