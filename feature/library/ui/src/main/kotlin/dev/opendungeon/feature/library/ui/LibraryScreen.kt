package dev.opendungeon.feature.library.ui

import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.auth.AccountPick
import dev.opendungeon.core.auth.AccountPicker
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.CoverImage
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.GhostTextButton
import dev.opendungeon.core.designsystem.component.InkButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.designsystem.component.UndoNotice
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.core.ui.rememberEditedText
import dev.opendungeon.core.ui.rememberNow
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.domain.story.StorySummary
import dev.opendungeon.domain.sync.SyncAccount
import dev.opendungeon.feature.library.domain.KeeperState
import dev.opendungeon.feature.library.domain.LibraryState
import dev.opendungeon.feature.library.domain.TitleEdit
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlin.time.Instant

@Composable
fun LibraryRoute(
    accountPicker: AccountPicker,
    onOpen: (StoryId) -> Unit,
    onNewStory: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: LibraryViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failures = failureMessages()
    val backups = backupMessages()
    val syncs = syncMessages()
    val context = LocalContext.current
    LaunchedEffect(viewModel) { viewModel.onIntent(LibraryIntent.Shown) }
    val backUp = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(BACKUP_TYPE)) { uri ->
        uri?.let { viewModel.onIntent(LibraryIntent.BackUpTo(it.toString())) }
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.onIntent(LibraryIntent.RestoreFrom(it.toString())) }
    }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is LibraryEffect.OpenStory -> onOpen(effect.story)
            LibraryEffect.StartStory -> onNewStory()
            is LibraryEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(failures.of(effect.failure))
            }
            is LibraryEffect.ChooseBackupFile -> backUp.launch(effect.name)
            // Some file managers label a JSON document as text, or as anything at all.
            LibraryEffect.ChooseBackupToRestore -> restore.launch(arrayOf(BACKUP_TYPE, "text/plain", "*/*"))
            is LibraryEffect.ShowBackup -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(backups.of(effect.outcome))
            }
            LibraryEffect.ChooseAccount -> when (val picked = accountPicker.pick(context)) {
                is AccountPick.Picked -> viewModel.onIntent(LibraryIntent.SignInWith(picked.credential))
                AccountPick.Cancelled -> Unit
                AccountPick.NoAccount -> notices.showSnackbar(syncs.noAccount)
                AccountPick.NotSetUp, is AccountPick.Failed -> notices.showSnackbar(syncs.signInFailed)
            }
            is LibraryEffect.ShowSync -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(syncs.of(effect.outcome))
            }
        }
    }
    LibraryScreen(state = state, notices = notices, onIntent = viewModel::onIntent, modifier = modifier)
}

/**
 * Stateless: the stories straight on the page, the one played last first, a hairline between them. Each
 * opens on a tap; its pen, or a long press, opens its title. Backing up and restoring follow the last story. New
 * story sits at the bottom, beside a deleted story's Undo.
 */
@Composable
internal fun LibraryScreen(
    state: LibraryUiState,
    notices: SnackbarHostState,
    onIntent: (LibraryIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val now = rememberNow()
    val library = state.library
    Box(modifier.fillMaxSize()) {
        // Reading the list takes a moment; an empty page is calmer than a flash of a spinner.
        if (!library.loading) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = BAR_ROOM)) {
                itemsIndexed(library.stories, key = { _, story -> story.id.value }) { index, story ->
                    val cover = library.covers[story.id]?.file
                    Column(Modifier.animateItem()) {
                        // The story played last leads, on its cover, once it has one.
                        if (index == 0 && cover != null) {
                            StoryHero(story, cover, now, onIntent)
                        } else {
                            StoryRow(story, cover, now, onIntent)
                            HorizontalDivider(color = Paper.colors.divider)
                        }
                    }
                }
                if (state.sync.account != SyncAccount.NotSetUp) {
                    item(key = SYNC_KEY) { Sync(state.sync, onIntent, Modifier.animateItem()) }
                }
                item(key = BACKUP_KEY) { Backups(library.stories.isNotEmpty(), onIntent, Modifier.animateItem()) }
            }
        }
        BottomBar(library.undo != null, onIntent, Modifier.align(Alignment.BottomCenter))
        PaperNotices(notices, Modifier.align(Alignment.BottomCenter).padding(bottom = BAR_ROOM))
    }
    library.editing?.let { TitleSheet(it, onIntent) }
}

/** Backing every story up to a file the player keeps, and restoring from one, at the foot of the list. */
@Composable
private fun Backups(anything: Boolean, onIntent: (LibraryIntent) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (anything) {
            GhostTextButton(stringResource(R.string.library_back_up), onClick = { onIntent(LibraryIntent.BackUp) })
        }
        GhostTextButton(stringResource(R.string.library_restore), onClick = { onIntent(LibraryIntent.Restore) })
    }
}

/** Syncing with the player's cloud account: who it is with, and syncing now or signing out; or signing in. */
@Composable
private fun Sync(sync: KeeperState, onIntent: (LibraryIntent) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
        when (val account = sync.account) {
            SyncAccount.NotSetUp -> Unit
            SyncAccount.SignedOut -> GhostTextButton(
                stringResource(R.string.library_sync_sign_in),
                onClick = { onIntent(LibraryIntent.SignIn) },
                enabled = !sync.syncing,
            )
            is SyncAccount.SignedIn -> {
                Text(
                    account.user.email?.let { stringResource(R.string.library_sync_as, it) }
                        ?: stringResource(R.string.library_sync_as_someone),
                    style = Paper.type.caption,
                    color = Paper.colors.muted,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    GhostTextButton(
                        stringResource(if (sync.syncing) R.string.library_sync_running else R.string.library_sync_now),
                        onClick = { onIntent(LibraryIntent.SyncNow) },
                        enabled = !sync.syncing,
                    )
                    GhostTextButton(
                        stringResource(R.string.library_sync_sign_out),
                        onClick = { onIntent(LibraryIntent.SignOut) },
                        enabled = !sync.syncing,
                    )
                }
            }
        }
    }
}

/**
 * The story played last, on its cover: the picture the whole width, its title and when it was played set over the
 * picture's darkened foot, its pen in the corner.
 */
@Composable
private fun StoryHero(story: StorySummary, cover: String, now: Instant, onIntent: (LibraryIntent) -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .padding(top = 8.dp, bottom = 16.dp)
            .fillMaxWidth()
            .aspectRatio(HERO_RATIO)
            .clip(shape)
            .opens(story, onIntent),
    ) {
        CoverImage(cover, description = null, modifier = Modifier.fillMaxSize())
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f))),
        )
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = 56.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val title = story.title
            Text(
                text = title ?: stringResource(R.string.library_untitled),
                style = titleStyle().copy(
                    fontSize = 32.sp,
                    fontStyle = if (title == null) FontStyle.Italic else FontStyle.Normal,
                ),
                color = OnCover,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(story.meta(now), style = Paper.type.caption, color = OnCover.copy(alpha = 0.75f), maxLines = 1)
        }
        GhostIconButton(
            PaperIcons.Pen,
            stringResource(R.string.library_edit_story),
            onClick = { onIntent(LibraryIntent.Edit(story.id)) },
            iconSize = 18,
            tint = OnCover,
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp),
        )
    }
}

/** A tap opens the story; a long press opens its title. */
@Composable
private fun Modifier.opens(story: StorySummary, onIntent: (LibraryIntent) -> Unit): Modifier = combinedClickable(
    role = Role.Button,
    onLongClickLabel = stringResource(R.string.library_edit_story),
    onLongClick = { onIntent(LibraryIntent.Edit(story.id)) },
    onClick = { onIntent(LibraryIntent.Open(story.id)) },
)

@Composable
private fun StoryRow(story: StorySummary, cover: String?, now: Instant, onIntent: (LibraryIntent) -> Unit) {
    val colors = Paper.colors
    Row(
        Modifier
            .fillMaxWidth()
            .opens(story, onIntent)
            .padding(start = 4.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CoverImage(
            cover,
            description = null,
            modifier = Modifier.size(width = 48.dp, height = 72.dp).clip(RoundedCornerShape(6.dp)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = story.title
            Text(
                text = title ?: stringResource(R.string.library_untitled),
                style = titleStyle().copy(fontStyle = if (title == null) FontStyle.Italic else FontStyle.Normal),
                color = if (title == null) colors.placeholder else colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.animateContentSize(),
            )
            Text(story.meta(now), style = Paper.type.caption, color = colors.muted, maxLines = 1)
        }
        GhostIconButton(
            PaperIcons.Pen,
            stringResource(R.string.library_edit_story),
            onClick = { onIntent(LibraryIntent.Edit(story.id)) },
            iconSize = 18,
        )
    }
}

/** "Gothic, salt-punk · 2 hours ago", or the time alone for a story with no genre. */
@Composable
private fun StorySummary.meta(now: Instant): String {
    val played = DateUtils.getRelativeTimeSpanString(
        playedAt.toEpochMilliseconds(),
        now.toEpochMilliseconds(),
        DateUtils.MINUTE_IN_MILLIS,
    ).toString()
    val genres = genres.joinToString(", ") { it.text }
    return if (genres.isEmpty()) played else "$genres · $played"
}

@Composable
private fun BottomBar(undoOffered: Boolean, onIntent: (LibraryIntent) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .background(Paper.colors.paper)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UndoNotice(
            message = stringResource(R.string.library_deleted).takeIf { undoOffered },
            undo = stringResource(R.string.library_undo),
            onUndo = { onIntent(LibraryIntent.Undo) },
        )
        Spacer(Modifier.weight(1f))
        InkButton(stringResource(R.string.library_new_story), onClick = { onIntent(LibraryIntent.NewStory) })
    }
}

/**
 * The story's title on a sheet from the bottom, written straight on it, with the way to delete the story.
 * Dismissing the sheet keeps nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TitleSheet(edit: TitleEdit, onIntent: (LibraryIntent) -> Unit) {
    val colors = Paper.colors
    val focus = remember { FocusRequester() }
    PaperSheet(onDismiss = { onIntent(LibraryIntent.CancelEdit) }) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.library_title_label), style = Paper.type.label, color = colors.muted)
            val text = rememberEditedText(edit.text) { onIntent(LibraryIntent.TypeTitle(it)) }
            PaperField(
                state = text,
                label = stringResource(R.string.library_title_label),
                placeholder = stringResource(R.string.library_untitled),
                style = titleStyle(),
                underlined = true,
                singleLine = true,
                maxLength = edit.maxLength,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                onKeyboardAction = { onIntent(LibraryIntent.SaveTitle) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GhostTextButton(
                    stringResource(R.string.library_delete_story),
                    onClick = { onIntent(LibraryIntent.Delete(edit.story)) },
                )
                Spacer(Modifier.weight(1f))
                SheetButton(stringResource(R.string.library_cancel), onClick = { onIntent(LibraryIntent.CancelEdit) })
                SheetButton(
                    stringResource(R.string.library_save),
                    onClick = { onIntent(LibraryIntent.SaveTitle) },
                    ink = true,
                    enabled = edit.canSave,
                )
            }
        }
    }
    LaunchedFocus(focus)
}

/** Puts the caret in the title as the sheet opens, so renaming is one tap and typing. */
@Composable
private fun LaunchedFocus(focus: FocusRequester) {
    LaunchedEffect(focus) {
        // The field is attached a frame after the sheet is composed.
        withFrameNanos { }
        focus.requestFocus()
    }
}

/** Ink for words set over a cover, light on every theme, since the cover's foot is darkened. */
private val OnCover = Color(0xFFF6F1E7)

private const val HERO_RATIO = 4f / 5f

@Composable
private fun titleStyle(): TextStyle = Paper.type.cardName.copy(fontSize = 25.sp, lineHeight = 1.15.em)

/** Room under the list for the bottom bar, so the last story is never hidden behind New story. */
private val BAR_ROOM = 84.dp

private const val BACKUP_KEY = "backups"
private const val SYNC_KEY = "sync"

/** What a backup is written as, and offered first when picking one to restore. */
private const val BACKUP_TYPE = "application/json"
