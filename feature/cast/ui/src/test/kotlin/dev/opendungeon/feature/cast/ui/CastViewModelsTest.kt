package dev.opendungeon.feature.cast.ui

import app.cash.turbine.test
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.CastBook
import dev.opendungeon.feature.cast.domain.LoreBook
import dev.opendungeon.feature.cast.domain.PeopleSheet
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.opendungeon.feature.cast.domain.RemovalFailure
import dev.opendungeon.feature.cast.domain.Removals
import dev.opendungeon.feature.cast.domain.Removed
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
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

    /** Answers every question with what a test sets and records each question and change it is asked. */
    private class RecordingBook :
        CastBook,
        LoreBook {
        val asked = mutableListOf<String>()
        val changes = mutableListOf<String>()
        val shown = MutableStateFlow<PersonSheet?>(null)
        val people = MutableStateFlow<PeopleSheet?>(null)
        var outcome: Outcome<Unit, StorageError> = Outcome.Success(Unit)

        override fun people(story: StoryId): Flow<PeopleSheet?> = people.also { asked += "people(${story.value})" }

        override fun person(story: StoryId, person: CharacterId): Flow<PersonSheet?> =
            shown.also { asked += "person(${story.value}, ${person.value})" }

        override suspend fun editCard(story: StoryId, person: CharacterId, text: String): Outcome<Unit, StorageError> {
            changes += "editCard(${person.value}, $text)"
            return outcome
        }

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
    }

    /** Records each removal and undo in [changes], and offers back what a test sets. */
    private class RecordingRemovals(private val changes: MutableList<String>) :
        Removals,
        Removals.Factory {
        override val offered = MutableStateFlow<Removed?>(null)
        override val failures = MutableSharedFlow<RemovalFailure>(extraBufferCapacity = 4)

        override fun create(scope: CoroutineScope): Removals = this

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
    fun `opening asks for the person once, and the sheet follows the book`() {
        val viewModel = PersonViewModel(book)

        viewModel.onIntent(PersonIntent.Open(story, pip))
        viewModel.onIntent(PersonIntent.Open(story, pip))
        assertEquals(listOf("person(salt, pip)"), book.asked)
        assertTrue(viewModel.state.value.missing)
        assertNull(viewModel.state.value.sheet)

        val sheet = PersonSheet(story, pip, you = false, card = Character(pip, name = "Pip"))
        book.shown.value = sheet
        assertEquals(PersonUiState(sheet = sheet), viewModel.state.value)
    }

    @Test
    fun `a saved card reaches the book for the open person, and not before anyone is open`() {
        val viewModel = PersonViewModel(book)

        viewModel.onIntent(PersonIntent.SaveCard("Name: Nobody"))
        viewModel.onIntent(PersonIntent.Open(story, pip))
        viewModel.onIntent(PersonIntent.SaveCard("Name: Pip"))

        assertEquals(listOf("editCard(pip, Name: Pip)"), book.changes)
    }

    @Test
    fun `a card that is not kept says so, and back leaves`() = runTest {
        val viewModel = PersonViewModel(book)
        viewModel.onIntent(PersonIntent.Open(story, pip))

        viewModel.effects.test {
            book.outcome = Outcome.Failure(StorageError.Full)
            viewModel.onIntent(PersonIntent.SaveCard("Name: Pip"))
            assertEquals(PersonEffect.ShowFailure(StorageError.Full), awaitItem())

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

        val sheet = PeopleSheet(story, title = "Salt", people = emptyList())
        book.people.value = sheet
        assertEquals(sheet, viewModel.state.value.sheet)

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
    fun `lore cards are written through the book and taken off through the removals`() = runTest {
        val viewModel = PeopleViewModel(book, book, removals)
        val mill = LoreId("mill")
        viewModel.onIntent(PeopleIntent.TakeOff(mill))
        viewModel.onIntent(PeopleIntent.Open(story))

        viewModel.effects.test {
            viewModel.onIntent(PeopleIntent.PutLore(null, LoreKind.Place, "The Old Mill", ""))
            viewModel.onIntent(PeopleIntent.TakeOff(mill))
            viewModel.onIntent(PeopleIntent.Undo)
            expectNoEvents()
            book.outcome = Outcome.Failure(StorageError.Full)
            viewModel.onIntent(PeopleIntent.PutLore(mill, LoreKind.Place, "The Mill", ""))
            assertEquals(PeopleEffect.ShowFailure(StorageError.Full), awaitItem())
        }
        assertEquals(
            listOf(
                "putLore(null, Place, The Old Mill, )",
                "takeOff(salt, mill)",
                "undo",
                "putLore(mill, Place, The Mill, )",
            ),
            book.changes,
            "nothing is taken off before a story is open",
        )
    }

    @Test
    fun `what was just removed is offered back, and a failure says which kind`() = runTest {
        val people = PeopleViewModel(book, book, removals)

        removals.offered.value = Removed.Card("The Old Mill")
        assertEquals(Removed.Card("The Old Mill"), people.state.value.removed)

        people.effects.test {
            removals.failures.emit(RemovalFailure.Remove(StorageError.Full))
            assertEquals(PeopleEffect.ShowFailure(StorageError.Full), awaitItem())
            removals.failures.emit(RemovalFailure.Undo(StorageError.Full))
            assertEquals(PeopleEffect.ShowUndoFailure(StorageError.Full), awaitItem())
        }

        removals.offered.value = null
        assertNull(people.state.value.removed)
    }
}
