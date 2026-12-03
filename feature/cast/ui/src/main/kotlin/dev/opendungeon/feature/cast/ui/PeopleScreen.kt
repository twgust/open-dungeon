package dev.opendungeon.feature.cast.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.OwnPill
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.designsystem.component.PaperSheet
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PersonRow
import dev.opendungeon.feature.cast.domain.Removed
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun PeopleRoute(
    story: StoryId,
    onPerson: (CharacterId) -> Unit,
    onLeave: () -> Unit,
    viewModel: PeopleViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failed = stringResource(R.string.cast_failed)
    val full = stringResource(R.string.cast_failed_full)
    val undoFailed = stringResource(R.string.cast_undo_failed)
    LaunchedEffect(viewModel, story) { viewModel.onIntent(PeopleIntent.Open(story)) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is PeopleEffect.OpenPerson -> onPerson(effect.person)
            PeopleEffect.Leave -> onLeave()
            is PeopleEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(if (effect.error == StorageError.Full) full else failed)
            }
            is PeopleEffect.ShowUndoFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(if (effect.error == StorageError.Full) full else undoFailed)
            }
        }
    }
    PeopleScreen(state, notices, viewModel::onIntent)
}

/**
 * Stateless: everyone in the story, the player's character first, then a way to bring someone new in; then the
 * story's places, things and lore, each card opening to write it.
 */
@Composable
internal fun PeopleScreen(
    state: PeopleUiState,
    notices: SnackbarHostState,
    onIntent: (PeopleIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onIntent(PeopleIntent.Back) }
    val colors = Paper.colors
    var adding by rememberSaveable { mutableStateOf(false) }
    // The card open, by id, so the sheet follows the card as it changes; NEW_CARD for one being written.
    var card by rememberSaveable { mutableStateOf<String?>(null) }
    Box(modifier.fillMaxSize().background(colors.paper).safeDrawingPadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GhostIconButton(PaperIcons.Back, stringResource(R.string.cast_back), onClick = {
                    onIntent(PeopleIntent.Back)
                })
            }
            val sheet = state.sheet
            when {
                state.missing -> Gone(stringResource(R.string.cast_missing_title))
                sheet != null -> LazyColumn(
                    contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 40.dp),
                ) {
                    item {
                        Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                stringResource(R.string.cast_people),
                                style = Paper.type.cardName.copy(fontSize = 34.sp, lineHeight = 1.1.em),
                                color = colors.ink,
                                modifier = Modifier.semantics { heading() },
                            )
                            sheet.title?.let { Text(it, style = Paper.type.button, color = colors.muted) }
                        }
                    }
                    items(sheet.people, key = { it.id.value }) { person ->
                        PersonEntry(person, onClick = { onIntent(PeopleIntent.OpenPerson(person.id)) })
                        HorizontalDivider(color = colors.divider)
                    }
                    item {
                        OwnPill(
                            stringResource(R.string.cast_add_person),
                            onClick = { adding = true },
                            modifier = Modifier.padding(top = 20.dp),
                        )
                    }
                    item {
                        Text(
                            stringResource(R.string.cast_lore),
                            style = Paper.type.cardName.copy(fontSize = 26.sp, lineHeight = 1.1.em),
                            color = colors.ink,
                            modifier = Modifier.padding(top = 40.dp, bottom = 6.dp).semantics { heading() },
                        )
                    }
                    items(sheet.lore, key = { "lore-" + it.id.value }) { lore ->
                        LoreEntry(
                            lore,
                            onClick = { card = lore.id.value },
                            onTakeOff = { onIntent(PeopleIntent.TakeOff(lore.id)) },
                        )
                        HorizontalDivider(color = colors.divider)
                    }
                    item {
                        OwnPill(
                            stringResource(R.string.cast_lore_add),
                            onClick = { card = NEW_CARD },
                            modifier = Modifier.padding(top = 20.dp),
                        )
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter)) {
            PaperNotices(notices)
            UndoBar(state.removed, onUndo = { onIntent(PeopleIntent.Undo) })
        }
    }
    card?.let { open ->
        OpenCard(open, state.sheet?.lore, onIntent, onClose = { card = null })
    }
    if (adding) {
        AddPersonSheet(
            onAdd = { name, role ->
                adding = false
                onIntent(PeopleIntent.AddPerson(name, role))
            },
            onDismiss = { adding = false },
        )
    }
}

/** A name, a role or both for someone new; adding needs one of them. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPersonSheet(onAdd: (name: String, role: String) -> Unit, onDismiss: () -> Unit) {
    val colors = Paper.colors
    val name = rememberTextFieldState()
    val role = rememberTextFieldState()
    val ready = name.text.isNotBlank() || role.text.isNotBlank()
    PaperSheet(onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(stringResource(R.string.cast_add_person), style = Paper.type.cardName, color = colors.ink)
            Text(stringResource(R.string.cast_add_person_note), style = Paper.type.caption, color = colors.muted)
            Field(R.string.cast_line_name, R.string.cast_name_hint, name, ImeAction.Next)
            Field(R.string.cast_line_role, R.string.cast_role_hint, role, ImeAction.Done)
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                SheetButton(stringResource(R.string.cast_cancel), onClick = onDismiss)
                SheetButton(
                    stringResource(R.string.cast_add),
                    onClick = { onAdd(name.text.toString(), role.text.toString()) },
                    ink = true,
                    enabled = ready,
                )
            }
        }
    }
}

@Composable
private fun Field(
    @StringRes label: Int,
    @StringRes hint: Int,
    state: TextFieldState,
    action: ImeAction,
) {
    val name = stringResource(label)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(name, style = Paper.type.label, color = Paper.colors.muted)
        PaperField(
            state = state,
            label = name,
            placeholder = stringResource(hint),
            style = Paper.type.cardName,
            underlined = true,
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = action),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun PersonEntry(person: PersonRow, onClick: () -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                person.name ?: person.role ?: stringResource(R.string.cast_someone),
                style = Paper.type.cardName,
                color = colors.ink,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (person.you) Text(stringResource(R.string.cast_you), style = Paper.type.label, color = colors.muted)
        }
        person.role?.takeIf { person.name != null }?.let {
            Text(it, style = Paper.type.cardText, color = colors.lead)
        }
        person.summary?.let { Text(it, style = Paper.type.caption, color = colors.muted) }
    }
}

/**
 * The sheet of the card [open], or of a new one for [NEW_CARD], following the card as [lore] changes. A card taken
 * off meanwhile closes its sheet rather than turn into a new one.
 */
@Composable
private fun OpenCard(open: String, lore: List<LoreCard>?, onIntent: (PeopleIntent) -> Unit, onClose: () -> Unit) {
    val card = lore?.firstOrNull { it.id.value == open }
    val gone = lore != null && card == null && open != NEW_CARD
    LaunchedEffect(gone, onClose) { if (gone) onClose() }
    if (gone || (lore == null && open != NEW_CARD)) return
    val id = card?.id
    LoreSheet(
        card = card,
        onPut = { kind, name, description ->
            onClose()
            onIntent(PeopleIntent.PutLore(id, kind, name, description))
        },
        onTakeOff = {
            onClose()
            id?.let { onIntent(PeopleIntent.TakeOff(it)) }
        },
        onDismiss = onClose,
    )
}

/** The open card's key while a new one is being written: no card has an empty id. */
private const val NEW_CARD = ""

/** A page with nothing to show but why. */
@Composable
internal fun Gone(title: String) {
    Text(
        title,
        style = Paper.type.cardName.copy(fontSize = 30.sp, lineHeight = 1.1.em),
        color = Paper.colors.ink,
        modifier = Modifier.padding(horizontal = 32.dp, vertical = 40.dp).semantics { heading() },
    )
}
