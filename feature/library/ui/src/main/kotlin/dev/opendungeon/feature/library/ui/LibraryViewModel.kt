package dev.opendungeon.feature.library.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.mvi.MviViewModel
import dev.opendungeon.domain.backup.BackUpStories
import dev.opendungeon.domain.backup.BackupError
import dev.opendungeon.feature.library.domain.Library
import dev.opendungeon.feature.library.domain.LibraryState
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.ZoneId
import kotlin.time.Clock

/**
 * A translator: intents go to the library as verbs, its state comes back as UI state, its failures as
 * effects. Opening a story and starting one are navigation, so they go straight out as effects; so does picking
 * a backup file, which is the system's to ask. Backing up and restoring go to [BackUpStories].
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class LibraryViewModel(libraryFactory: Library.Factory, private val backups: BackUpStories, private val clock: Clock) :
    MviViewModel<LibraryUiState, LibraryIntent, LibraryEffect>(LibraryUiState(LibraryState())) {

    private val library = libraryFactory.create(viewModelScope)

    init {
        library.state.onEach { state -> reduce { LibraryUiState(state) } }.launchIn(viewModelScope)
        library.failures.onEach { sendEffect(LibraryEffect.ShowFailure(it)) }.launchIn(viewModelScope)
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
        LibraryIntent.BackUp -> sendEffect(LibraryEffect.ChooseBackupFile(backupName()))
        is LibraryIntent.BackUpTo -> run {
            backups.backUp(intent.location).fold(BackupNotice::BackedUp)
        }
        LibraryIntent.Restore -> sendEffect(LibraryEffect.ChooseBackupToRestore)
        is LibraryIntent.RestoreFrom -> run {
            backups.restore(intent.location).fold(BackupNotice::Restored)
        }
    }

    /** One backup or restore at a time: a second tap while one runs is ignored, never run twice. */
    private var running: Job? = null

    private fun run(work: suspend () -> BackupNotice) {
        if (running?.isActive == true) return
        running = viewModelScope.launch { sendEffect(LibraryEffect.ShowBackup(work())) }
    }

    private fun <T> Outcome<T, BackupError>.fold(done: (T) -> BackupNotice): BackupNotice = when (this) {
        is Outcome.Success -> done(value)
        is Outcome.Failure -> BackupNotice.Failed(error)
    }

    /** "open-dungeon-2026-11-29.json": dated, so backups made on different days sit side by side. */
    private fun backupName(): String {
        val day = java.time.Instant.ofEpochMilli(clock.now().toEpochMilliseconds()).atZone(ZoneId.systemDefault())
        return "open-dungeon-${day.toLocalDate()}.json"
    }
}
