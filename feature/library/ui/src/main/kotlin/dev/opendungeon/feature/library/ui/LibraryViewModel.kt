package dev.opendungeon.feature.library.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.feature.library.domain.KeeperNotice
import dev.opendungeon.feature.library.domain.Library
import dev.opendungeon.feature.library.domain.LibraryState
import dev.opendungeon.feature.library.domain.StoryKeeper
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * A translator: intents go to the library and the keeper as verbs, their state comes back as UI state, their failures
 * and notices as effects. Opening a story and starting one are navigation, so they go straight out as effects; so does
 * picking a backup file or an account, which are the system's to ask.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class LibraryViewModel(libraryFactory: Library.Factory, keeperFactory: StoryKeeper.Factory) :
    MviViewModel<LibraryUiState, LibraryIntent, LibraryEffect>(LibraryUiState(LibraryState())) {

    private val library = libraryFactory.create(viewModelScope)
    private val keeper = keeperFactory.create(viewModelScope)

    init {
        library.state.onEach { state -> reduce { copy(library = state) } }.launchIn(viewModelScope)
        keeper.state.onEach { state -> reduce { copy(sync = state) } }.launchIn(viewModelScope)
        library.failures.onEach { sendEffect(LibraryEffect.ShowFailure(it)) }.launchIn(viewModelScope)
        keeper.notices.onEach { sendEffect(it.toEffect()) }.launchIn(viewModelScope)
    }

    override fun onIntent(intent: LibraryIntent) = when (intent) {
        is LibraryIntent.Open -> sendEffect(LibraryEffect.OpenStory(intent.story))
        LibraryIntent.NewStory -> sendEffect(LibraryEffect.StartStory)
        is LibraryIntent.Edit -> library.edit(intent.story)
        is LibraryIntent.TypeTitle -> library.typeTitle(intent.text)
        LibraryIntent.SaveTitle -> library.saveTitle()
        LibraryIntent.CancelEdit -> library.cancelEdit()
        is LibraryIntent.Delete -> library.delete(intent.story)
        LibraryIntent.Undo -> library.undoDelete()
        LibraryIntent.BackUp -> sendEffect(LibraryEffect.ChooseBackupFile(keeper.backupName()))
        is LibraryIntent.BackUpTo -> keeper.backUp(intent.location)
        LibraryIntent.Restore -> sendEffect(LibraryEffect.ChooseBackupToRestore)
        is LibraryIntent.RestoreFrom -> keeper.restore(intent.location)
        LibraryIntent.Shown -> keeper.shown()
        LibraryIntent.SyncNow -> keeper.syncNow()
        LibraryIntent.SignIn -> sendEffect(LibraryEffect.ChooseAccount)
        is LibraryIntent.SignInWith -> keeper.signIn(intent.credential)
        LibraryIntent.SignOut -> keeper.signOut()
    }

    private fun KeeperNotice.toEffect(): LibraryEffect = when (this) {
        is KeeperNotice.Sync -> LibraryEffect.ShowSync(this)
        is KeeperNotice.Backup -> LibraryEffect.ShowBackup(this)
    }
}
