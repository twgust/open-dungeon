package dev.opendungeon.feature.cast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.CardLine
import dev.opendungeon.core.designsystem.component.CharacterCard
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.core.designsystem.component.PaperNotices
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.story.CardText
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PersonSheet
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun PersonRoute(
    story: StoryId,
    person: CharacterId,
    onLeave: () -> Unit,
    viewModel: PersonViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notices = remember { SnackbarHostState() }
    val failed = stringResource(R.string.cast_failed)
    val full = stringResource(R.string.cast_failed_full)
    LaunchedEffect(viewModel, story, person) { viewModel.onIntent(PersonIntent.Open(story, person)) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            PersonEffect.Leave -> onLeave()
            is PersonEffect.ShowFailure -> {
                notices.currentSnackbarData?.dismiss()
                notices.showSnackbar(if (effect.error == StorageError.Full) full else failed)
            }
        }
    }
    PersonScreen(state, notices, viewModel::onIntent)
}

/** Stateless: one person's card, as the player wrote it, to read and to write over. */
@Composable
internal fun PersonScreen(
    state: PersonUiState,
    notices: SnackbarHostState,
    onIntent: (PersonIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onIntent(PersonIntent.Back) }
    val colors = Paper.colors
    Box(modifier.fillMaxSize().background(colors.paper).safeDrawingPadding().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GhostIconButton(
                    PaperIcons.Back,
                    stringResource(R.string.cast_back),
                    onClick = { onIntent(PersonIntent.Back) },
                )
            }
            val sheet = state.sheet
            when {
                state.missing -> Gone(stringResource(R.string.cast_missing_person))
                sheet != null -> PersonPage(sheet, onIntent)
            }
        }
        PaperNotices(notices, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun PersonPage(sheet: PersonSheet, onIntent: (PersonIntent) -> Unit) {
    val colors = Paper.colors
    Column(
        Modifier.fillMaxSize().verticalScroll(
            rememberScrollState(),
        ).padding(start = 24.dp, end = 24.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (sheet.you) Text(stringResource(R.string.cast_you), style = Paper.type.label, color = colors.muted)
            Text(
                sheet.card.name ?: sheet.card.role ?: stringResource(R.string.cast_someone),
                style = Paper.type.cardName.copy(fontSize = 34.sp, lineHeight = 1.1.em),
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            sheet.card.role?.takeIf { sheet.card.name != null }?.let {
                Text(it, style = Paper.type.cardText.copy(fontSize = 18.sp), color = colors.lead)
            }
        }
        Card(sheet, onSave = { onIntent(PersonIntent.SaveCard(it)) })
    }
}

/**
 * The card as the player wrote it, a labelled line for everything it says, or, while the pen is down, the same lines
 * as one text to write over, as a card is written when a story is set up.
 */
@Composable
private fun Card(sheet: PersonSheet, onSave: (String) -> Unit) {
    var editing by rememberSaveable(sheet.id.value) { mutableStateOf(false) }
    val written = CardText.of(sheet.card)
    val text = rememberTextFieldState(written)
    CharacterCard(
        label = stringResource(R.string.cast_card),
        editing = editing,
        onToggleEdit = {
            if (editing) {
                onSave(text.text.toString())
            } else {
                text.setTextAndPlaceCursorAtEnd(written)
            }
            editing = !editing
        },
        editLabel = stringResource(R.string.cast_edit_card),
        doneLabel = stringResource(R.string.cast_done),
        modifier = Modifier.fillMaxWidth(),
    ) {
        if (editing) {
            PaperField(
                state = text,
                label = stringResource(R.string.cast_card),
                style = Paper.type.cardText,
                maxLength = CardText.MAX_LENGTH,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().padding(end = 14.dp),
            )
        } else {
            CardLines(written)
        }
    }
}

/** Each "Label: value" line of a card, the label set apart; an unlabelled line as it is. */
@Composable
private fun CardLines(written: String) {
    Column(Modifier.padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        written.lines().filter(String::isNotBlank).forEach { line ->
            val label = line.substringBefore(':', missingDelimiterValue = "")
            if (label.isEmpty()) {
                Text(line, style = Paper.type.cardText, color = Paper.colors.ink)
            } else {
                CardLine(label, labelWidth = LABEL_WIDTH) {
                    Text(line.substringAfter(':').trim(), style = Paper.type.cardText, color = Paper.colors.ink)
                }
            }
        }
    }
}

private val LABEL_WIDTH = 78.dp
