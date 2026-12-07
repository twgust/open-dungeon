package dev.opendungeon.feature.cast.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.AddRow
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.InitialMark
import dev.opendungeon.core.designsystem.component.PageRow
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
import dev.zacsweers.metrox.viewmodel.metroViewModel

/**
 * The story on one page: [parts], the story's own words that play owns, over everyone in it and its places, things
 * and lore. Every row opens on its own page or sheet; a person opens through [onPerson]. Back leaves through [onBack].
 */
@Composable
fun StoryOverviewRoute(
    story: StoryId,
    parts: @Composable () -> Unit,
    onPerson: (CharacterId) -> Unit,
    onBack: () -> Unit,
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
            PeopleEffect.Leave -> onBack()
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
    StoryOverviewScreen(state, parts, notices, viewModel::onIntent)
}

/**
 * Stateless: the story's title over [parts], then everyone in the story, the player's character first, and its
 * places, things and lore, a line each. A person opens on their own page, a card on its sheet; the last row of each
 * list brings in one more.
 */
@Composable
internal fun StoryOverviewScreen(
    state: PeopleUiState,
    parts: @Composable () -> Unit,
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
                    contentPadding = PaddingValues(start = 28.dp, end = 20.dp, bottom = 40.dp),
                ) {
                    item {
                        Text(
                            sheet.title ?: stringResource(R.string.cast_story),
                            style = Paper.type.cardName.copy(fontSize = 34.sp, lineHeight = 1.1.em),
                            color = colors.ink,
                            modifier = Modifier.padding(end = 8.dp, bottom = 10.dp).semantics { heading() },
                        )
                    }
                    item { parts() }
                    item { SectionLabel(R.string.cast_people) }
                    items(sheet.people, key = { it.id.value }) { person ->
                        PersonLine(person, onClick = { onIntent(PeopleIntent.OpenPerson(person.id)) })
                    }
                    item { AddRow(stringResource(R.string.cast_someone_new), onClick = { adding = true }) }
                    item { SectionLabel(R.string.cast_lore) }
                    items(sheet.lore, key = { "lore-" + it.id.value }) { lore ->
                        LoreLine(lore, onClick = { card = lore.id.value })
                    }
                    item { AddRow(stringResource(R.string.cast_lore_new), onClick = { card = NEW_CARD }) }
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

/** The small capitals over one list of the page. */
@Composable
private fun SectionLabel(
    @StringRes name: Int,
) {
    Text(
        stringResource(name),
        style = Paper.type.label,
        color = Paper.colors.muted,
        modifier = Modifier.padding(top = 26.dp, bottom = 2.dp).semantics { heading() },
    )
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

/** Someone in the story by name, and what they are to it, on one line: the rest waits on their page. */
@Composable
private fun PersonLine(person: PersonRow, onClick: () -> Unit) {
    val name = person.name ?: person.role ?: stringResource(R.string.cast_someone)
    Line(
        name = name,
        mark = person.you.takeIf { it }?.let { stringResource(R.string.cast_you) },
        under = person.role?.takeIf { person.name != null },
        onClick = onClick,
    )
}

/** A card by name and what it is, its description's start under it: the rest waits on its sheet. */
@Composable
private fun LoreLine(card: LoreCard, onClick: () -> Unit) {
    Line(
        name = card.name,
        mark = stringResource(card.kind.label).uppercase(),
        under = card.description,
        onClick = onClick,
    )
}

/** One row of the page's lists: a name's initial, the name with its [mark], and one line [under] it. */
@Composable
private fun Line(name: String, mark: String?, under: String?, onClick: () -> Unit) {
    val colors = Paper.colors
    PageRow(onClick = onClick) {
        InitialMark(name)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    name,
                    style = Paper.type.pill,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                mark?.let { Text(it, style = Paper.type.label, color = colors.muted) }
            }
            under?.let {
                Text(
                    it,
                    style = Paper.type.caption,
                    color = colors.faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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
        onPut = { kind, name, about ->
            onClose()
            onIntent(PeopleIntent.PutLore(id, kind, name, about))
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
