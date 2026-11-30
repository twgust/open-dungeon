package dev.opendungeon.feature.cast.ui

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CardText
import dev.opendungeon.feature.cast.domain.CastBook
import dev.opendungeon.feature.cast.domain.Knowledge
import dev.opendungeon.feature.cast.domain.KnownSince
import dev.opendungeon.feature.cast.domain.LoreBook
import dev.opendungeon.feature.cast.domain.NewKnowledge
import dev.opendungeon.feature.cast.domain.PeopleSheet
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.RemovalFailure
import dev.opendungeon.feature.cast.domain.Removals
import dev.opendungeon.feature.cast.domain.Removed
import dev.opendungeon.feature.cast.domain.ShownSecret
import dev.opendungeon.feature.cast.domain.StoryClock
import dev.opendungeon.feature.cast.domain.TimeMark
import dev.opendungeon.feature.cast.domain.Verb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CastViewModelsTest {

    /** Answers every question with [shown] and records each question and change it is asked. */
    private class RecordingBook :
        CastBook,
        LoreBook {
        val asked = mutableListOf<String>()
        val changes = mutableListOf<String>()
        val shown = MutableStateFlow<PersonSheet?>(null)
        val people = MutableStateFlow<PeopleSheet?>(null)
        var outcome: Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override fun people(story: StoryId): Flow<PeopleSheet?> = people.also { asked += "people(${story.value})" }

        override fun person(story: StoryId, person: CharacterId, at: Int?, authorView: Boolean): Flow<PersonSheet?> {
            asked += "person(${story.value}, ${person.value}, $at, $authorView)"
            return shown.map { it?.copy(authorView = authorView) }
        }

        override suspend fun editCard(story: StoryId, person: CharacterId, text: CardText) =
            record("editCard(${person.value}, ${text.name})")

        override suspend fun setProperty(
            story: StoryId,
            person: CharacterId,
            label: String,
            value: String,
            verb: Verb,
        ) = record("setProperty(${person.value}, $label, $value, $verb)")

        override suspend fun knewAllAlong(story: StoryId, person: CharacterId, fact: FactId) =
            record("knewAllAlong(${person.value}, ${fact.value})")

        override suspend fun learnsNow(story: StoryId, person: CharacterId, fact: FactId) =
            record("learnsNow(${person.value}, ${fact.value})")

        override suspend fun confirm(story: StoryId, perception: PerceptionId) = record("confirm(${perception.value})")

        override suspend fun dismiss(story: StoryId, op: OpId) = record("dismiss(${op.value})")

        override suspend fun addKnowledge(story: StoryId, person: CharacterId, knowledge: NewKnowledge) =
            record("addKnowledge(${person.value}, ${knowledge.text}, ${knowledge.untrue}, ${knowledge.since})")

        override suspend fun pin(story: StoryId, person: CharacterId, fact: FactId, pinned: Boolean) =
            record("pin(${person.value}, ${fact.value}, $pinned)")

        override suspend fun addPerson(
            story: StoryId,
            name: String,
            role: String,
        ): Outcome<CharacterId?, StorageError> {
            changes += "addPerson(${story.value}, $name, $role)"
            return when (val result = outcome) {
                is Outcome.Success -> Outcome.Success(CharacterId("lina").takeIf { name.isNotBlank() })
                is Outcome.Failure -> result
            }
        }

        override suspend fun putLore(
            story: StoryId,
            lore: LoreId?,
            kind: LoreKind,
            name: String,
            description: String,
        ): Outcome<LoreId?, StorageError> {
            changes += "putLore(${lore?.value}, $kind, $name, $description)"
            return when (val result = outcome) {
                is Outcome.Success -> Outcome.Success(lore ?: LoreId("new"))
                is Outcome.Failure -> result
            }
        }

        override suspend fun noteLore(story: StoryId, lore: LoreId, text: String, verb: Verb) =
            record("noteLore(${lore.value}, $text, $verb)")

        private fun record(change: String): Outcome<Unit, StorageError> {
            changes += change
            return outcome
        }
    }

    /** Records each removal and undo in [changes], and offers back what a test sets. */
    private class RecordingRemovals(private val changes: MutableList<String>) :
        Removals,
        Removals.Factory {
        override val offered = MutableStateFlow<Removed?>(null)
        override val failures = MutableSharedFlow<RemovalFailure>(extraBufferCapacity = 4)

        override fun create(scope: CoroutineScope): Removals = this

        override fun neverSo(story: StoryId, fact: FactId) {
            changes += "neverSo(${story.value}, ${fact.value})"
        }

        override fun neverKnew(story: StoryId, fact: FactId, perception: PerceptionId) {
            changes += "neverKnew(${story.value}, ${fact.value}, ${perception.value})"
        }

        override fun takeOff(story: StoryId, lore: LoreId) {
            changes += "takeOff(${story.value}, ${lore.value})"
        }

        override fun undo() {
            changes += "undo"
        }
    }

    private val book = RecordingBook()
    private val removals = RecordingRemovals(book.changes)
    private val story = StoryId("salt")
    private val pip = CharacterId("pip")

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `opening asks for the person now, as the player, and only once`() {
        val viewModel = PersonViewModel(book, removals)

        viewModel.onIntent(PersonIntent.Open(story, pip))
        viewModel.onIntent(PersonIntent.Open(story, pip))

        assertEquals(listOf("person(salt, pip, null, false)"), book.asked)
    }

    @Test
    fun `scrubbing and the author's view ask the book again, and the sheet follows`() {
        val viewModel = PersonViewModel(book, removals)
        viewModel.onIntent(PersonIntent.Open(story, pip))
        book.shown.value = sheet()

        viewModel.onIntent(PersonIntent.Scrub(1))
        viewModel.onIntent(PersonIntent.ToggleAuthorView)

        assertEquals(
            listOf("person(salt, pip, null, false)", "person(salt, pip, 1, false)", "person(salt, pip, 1, true)"),
            book.asked,
        )
        val state = viewModel.state.value
        assertEquals(1, state.at)
        assertTrue(state.authorView)
        assertEquals(true, state.sheet?.authorView)
    }

    @Test
    fun `a tab is the screen's own choice and asks nothing`() {
        val viewModel = PersonViewModel(book, removals)
        viewModel.onIntent(PersonIntent.Open(story, pip))

        viewModel.onIntent(PersonIntent.SelectTab(PersonTab.Knows))

        assertEquals(PersonTab.Knows, viewModel.state.value.tab)
        assertEquals(1, book.asked.size)
    }

    @Test
    fun `a person who is gone shows as missing`() {
        val viewModel = PersonViewModel(book, removals)
        viewModel.onIntent(PersonIntent.Open(story, pip))

        assertTrue(viewModel.state.value.missing)
        assertNull(viewModel.state.value.sheet)
    }

    @Test
    fun `changes reach the book for the open person, one each`() {
        val viewModel = PersonViewModel(book, removals)
        viewModel.onIntent(PersonIntent.Open(story, pip))

        listOf(
            PersonIntent.SaveCard(CardText(name = "Pip")),
            PersonIntent.SetProperty("Species", "a cat", Verb.FromNowOn),
            PersonIntent.NeverSo(FactId("f1")),
            PersonIntent.NeverKnew(FactId("f4"), PerceptionId("p1")),
            PersonIntent.KnewAllAlong(FactId("f2")),
            PersonIntent.LearnsNow(FactId("f3")),
            PersonIntent.Confirm(PerceptionId("p2")),
            PersonIntent.Dismiss(OpId("o1")),
            PersonIntent.AddKnowledge(NewKnowledge("A lie", null, untrue = true, KnownSince.Now, pinned = false)),
            PersonIntent.Pin(FactId("f5"), pinned = true),
        ).forEach(viewModel::onIntent)

        assertEquals(
            listOf(
                "editCard(pip, Pip)",
                "setProperty(pip, Species, a cat, FromNowOn)",
                "neverSo(salt, f1)",
                "neverKnew(salt, f4, p1)",
                "knewAllAlong(pip, f2)",
                "learnsNow(pip, f3)",
                "confirm(p2)",
                "dismiss(o1)",
                "addKnowledge(pip, A lie, true, Now)",
                "pin(pip, f5, true)",
            ),
            book.changes,
        )
    }

    @Test
    fun `a change before anyone is open does nothing`() {
        val viewModel = PersonViewModel(book, removals)

        viewModel.onIntent(PersonIntent.NeverSo(FactId("f1")))
        viewModel.onIntent(PersonIntent.SetProperty("Species", "a cat", Verb.FromNowOn))

        assertTrue(book.changes.isEmpty())
    }

    @Test
    fun `a change that is not kept says so, and whether the phone is full`() = runTest {
        val viewModel = PersonViewModel(book, removals)
        viewModel.onIntent(PersonIntent.Open(story, pip))

        viewModel.effects.test {
            book.outcome = Outcome.Failure(StorageError.Full)
            viewModel.onIntent(PersonIntent.KnewAllAlong(FactId("f1")))
            assertEquals(PersonEffect.ShowFailure(StorageError.Full), awaitItem())

            val broken = StorageError.Failed(IllegalStateException("disk"))
            book.outcome = Outcome.Failure(broken)
            viewModel.onIntent(PersonIntent.Confirm(PerceptionId("p1")))
            assertEquals(PersonEffect.ShowFailure(broken), awaitItem())

            viewModel.onIntent(PersonIntent.Back)
            assertEquals(PersonEffect.Leave, awaitItem())
        }
    }

    @Test
    fun `the people list follows one story and opens a person`() = runTest {
        val viewModel = PeopleViewModel(book, book, removals)

        viewModel.onIntent(PeopleIntent.Open(story))
        viewModel.onIntent(PeopleIntent.Open(story))
        assertEquals(listOf("people(salt)"), book.asked)
        assertTrue(viewModel.state.value.missing)

        book.people.value = PeopleSheet(story, title = "Salt", people = emptyList(), checks = 2)
        assertEquals(2, viewModel.state.value.sheet?.checks)

        viewModel.effects.test {
            viewModel.onIntent(PeopleIntent.OpenPerson(pip))
            assertEquals(PeopleEffect.OpenPerson(pip), awaitItem())
            viewModel.onIntent(PeopleIntent.Back)
            assertEquals(PeopleEffect.Leave, awaitItem())
        }
    }

    @Test
    fun `adding someone goes to the book and opens them, and a failure is shown`() = runTest {
        val viewModel = PeopleViewModel(book, book, removals)
        viewModel.onIntent(PeopleIntent.Open(story))

        viewModel.effects.test {
            viewModel.onIntent(PeopleIntent.AddPerson("Lina", ""))
            assertEquals(PeopleEffect.OpenPerson(CharacterId("lina")), awaitItem())

            viewModel.onIntent(PeopleIntent.AddPerson("", ""))
            book.outcome = Outcome.Failure(StorageError.Full)
            viewModel.onIntent(PeopleIntent.AddPerson("Lina", ""))
            assertEquals(PeopleEffect.ShowFailure(StorageError.Full), awaitItem())
        }
        assertEquals(listOf("addPerson(salt, Lina, )", "addPerson(salt, , )", "addPerson(salt, Lina, )"), book.changes)
    }

    @Test
    fun `lore cards are written and noted through the book, taken off through the removals`() = runTest {
        val viewModel = PeopleViewModel(book, book, removals)
        val mill = LoreId("mill")
        viewModel.onIntent(PeopleIntent.TakeOff(mill))
        viewModel.onIntent(PeopleIntent.Open(story))

        viewModel.effects.test {
            viewModel.onIntent(PeopleIntent.PutLore(null, LoreKind.Place, "The Old Mill", ""))
            viewModel.onIntent(PeopleIntent.NoteLore(mill, "It burned", Verb.FromNowOn))
            viewModel.onIntent(PeopleIntent.NeverSo(FactId("burned")))
            viewModel.onIntent(PeopleIntent.TakeOff(mill))
            viewModel.onIntent(PeopleIntent.Undo)
            expectNoEvents()
            book.outcome = Outcome.Failure(StorageError.Full)
            viewModel.onIntent(PeopleIntent.NoteLore(mill, "It burned", Verb.FromNowOn))
            assertEquals(PeopleEffect.ShowFailure(StorageError.Full), awaitItem())
        }
        assertEquals(
            listOf(
                "putLore(null, Place, The Old Mill, )",
                "noteLore(mill, It burned, FromNowOn)",
                "neverSo(salt, burned)",
                "takeOff(salt, mill)",
                "undo",
                "noteLore(mill, It burned, FromNowOn)",
            ),
            book.changes,
            "nothing is taken off before a story is open",
        )
    }

    @Test
    fun `what was just removed is offered back on both screens, and a failure says which kind`() = runTest {
        val person = PersonViewModel(book, removals)
        val people = PeopleViewModel(book, book, removals)

        removals.offered.value = Removed.Knowing("Pip")
        assertEquals(Removed.Knowing("Pip"), person.state.value.removed)
        assertEquals(Removed.Knowing("Pip"), people.state.value.removed)

        person.effects.test {
            removals.failures.emit(RemovalFailure.Remove(StorageError.Full))
            assertEquals(PersonEffect.ShowFailure(StorageError.Full), awaitItem())
            removals.failures.emit(RemovalFailure.Undo(StorageError.Full))
            assertEquals(PersonEffect.ShowUndoFailure(StorageError.Full), awaitItem())
        }
        person.onIntent(PersonIntent.Undo)
        assertEquals(listOf("undo"), book.changes)

        removals.offered.value = null
        assertNull(person.state.value.removed)
    }

    private fun sheet() = PersonSheet(
        story = story,
        id = pip,
        you = false,
        card = Character(pip, role = "the emperor's cat", name = "Pip"),
        secret = ShownSecret.None,
        time = StoryClock(listOf(TimeMark(0, null), TimeMark(1, "dusk")), at = 1),
        now = emptyList(),
        suggestedLabels = emptyList(),
        knows = Knowledge.None,
        aboutChoices = emptyList(),
        canBelieve = true,
        unaware = emptyList(),
        surprises = emptyList(),
        checks = emptyList(),
        authorView = false,
    )
}
