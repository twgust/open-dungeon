package dev.opendungeon.app

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import dev.opendungeon.core.auth.AccountPicker
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.ui.PeopleRoute
import dev.opendungeon.feature.cast.ui.PersonRoute
import dev.opendungeon.feature.connect.ui.ConnectRoute
import dev.opendungeon.feature.library.ui.LibraryRoute
import dev.opendungeon.feature.models.domain.ModelPurpose
import dev.opendungeon.feature.models.ui.picker.CoverPickerRoute
import dev.opendungeon.feature.models.ui.picker.ModelPickerRoute
import dev.opendungeon.feature.models.ui.trial.TryRoute
import dev.opendungeon.feature.models.ui.tuner.ModelTunerRoute
import dev.opendungeon.feature.newstory.ui.NewStoryRoute
import dev.opendungeon.feature.newstory.ui.choice.NewStoryChoiceRoute
import dev.opendungeon.feature.newstory.ui.seeded.SeededRoute
import dev.opendungeon.feature.play.ui.PlayRoute
import kotlinx.serialization.Serializable

/** The app's places. Keys are serializable, so the back stack survives the process being recreated. */
@Serializable
private data object Home : NavKey

@Serializable
private data object Models : NavKey

/** The choice of the model that reads beats into the ledger, apart from the one that writes. */
@Serializable
private data object ReaderModel : NavKey

/** The choice of the model one story is written with. */
@Serializable
private data class StoryModel(val story: String) : NavKey

@Serializable
private data object Tuning : NavKey

@Serializable
private data object Trial : NavKey

/** The choice between the two ways into a story. */
@Serializable
private data object NewStory : NavKey

/** Story creation step by step, resuming the open draft if there is one. */
@Serializable
private data object CustomStory : NavKey

/** Story creation from a seed. */
@Serializable
private data object SeededStory : NavKey

/** A story being played. Holds the id's text, since that is what survives the process. */
@Serializable
private data class Play(val story: String) : NavKey

/** The model that paints every story's cover. */
@Serializable
private data object CoverModel : NavKey

/** Everyone in a story, to inspect and to change. */
@Serializable
private data class People(val story: String) : NavKey

/** One person of a story, on their own page. */
@Serializable
private data class Person(val story: String, val person: String) : NavKey

/**
 * One back stack for the whole app. Each entry gets its own ViewModel store, so a screen's work, a
 * streaming reply included, ends when the screen leaves the stack. [accountPicker] asks the system for the
 * player's account over the screen that signs in.
 */
@Composable
internal fun AppScreens(accountPicker: AccountPicker) {
    val backStack = rememberNavBackStack(Home)
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.pop() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<Home> {
                ConnectRoute(
                    onModels = { backStack.add(Models) },
                    onTry = { backStack.add(Trial) },
                    onNewStory = { backStack.add(NewStory) },
                    library = { modifier ->
                        LibraryRoute(
                            accountPicker = accountPicker,
                            onOpen = { story -> backStack.add(Play(story.value)) },
                            onNewStory = { backStack.add(NewStory) },
                            modifier = modifier,
                        )
                    },
                )
            }
            entry<Models> {
                ModelPickerRoute(
                    onBack = backStack::pop,
                    onOpenTuning = { backStack.add(Tuning) },
                    onOpenReader = { backStack.add(ReaderModel) },
                )
            }
            entry<ReaderModel> {
                ModelPickerRoute(
                    purpose = ModelPurpose.Reading,
                    onBack = backStack::pop,
                    onOpenTuning = { backStack.add(Tuning) },
                    onOpenReader = {},
                )
            }
            entry<StoryModel> { key ->
                ModelPickerRoute(
                    purpose = ModelPurpose.Story(StoryId(key.story)),
                    onBack = backStack::pop,
                    onOpenTuning = { backStack.add(Tuning) },
                    onOpenReader = {},
                )
            }
            entry<CoverModel> { CoverPickerRoute(onBack = backStack::pop) }
            entry<Tuning> { ModelTunerRoute(onBack = backStack::pop, onTry = { backStack.add(Trial) }) }
            entry<Trial> { TryRoute(onLeave = backStack::pop) }
            entry<NewStory> {
                // The choice gives way to the path chosen, so back from either path goes home.
                NewStoryChoiceRoute(
                    onSeedPath = { backStack.replaceTop(SeededStory) },
                    onCustomPath = { backStack.replaceTop(CustomStory) },
                    onLeave = backStack::pop,
                )
            }
            entry<SeededStory> {
                SeededRoute(
                    onLeave = backStack::pop,
                    onModels = { backStack.add(Models) },
                    onBegin = { story -> backStack.replaceTop(Play(story.value)) },
                )
            }
            entry<CustomStory> {
                NewStoryRoute(
                    onLeave = backStack::pop,
                    onModels = { backStack.add(Models) },
                    // The draft is now a story, so back from play goes home, not to a draft that is gone.
                    onBegin = { story -> backStack.replaceTop(Play(story.value)) },
                )
            }
            entry<Play> { key ->
                PlayRoute(
                    story = StoryId(key.story),
                    onLeave = backStack::pop,
                    onModels = { backStack.add(Models) },
                    onStoryModel = { backStack.add(StoryModel(key.story)) },
                    onCoverModel = { backStack.add(CoverModel) },
                    onPeople = { backStack.add(People(key.story)) },
                )
            }
            entry<People> { key ->
                PeopleRoute(
                    story = StoryId(key.story),
                    onPerson = { person -> backStack.add(Person(key.story, person.value)) },
                    onLeave = backStack::pop,
                )
            }
            entry<Person> { key ->
                PersonRoute(story = StoryId(key.story), person = CharacterId(key.person), onLeave = backStack::pop)
            }
        },
    )
}

/** Puts [key] in place of the top screen, so back skips the screen it replaced. */
private fun NavBackStack<NavKey>.replaceTop(key: NavKey) {
    if (size > 1) removeAt(lastIndex)
    add(key)
}

/** Leaves the top screen; the first one stays, since leaving it is leaving the app. */
private fun NavBackStack<NavKey>.pop() {
    if (size > 1) removeAt(lastIndex)
}
