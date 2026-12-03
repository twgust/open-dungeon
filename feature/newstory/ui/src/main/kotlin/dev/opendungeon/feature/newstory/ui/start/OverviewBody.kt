package dev.opendungeon.feature.newstory.ui.start

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.InkButton
import dev.opendungeon.core.designsystem.component.SheetButton
import dev.opendungeon.feature.newstory.domain.Beginning
import dev.opendungeon.feature.newstory.domain.CardSummary
import dev.opendungeon.feature.newstory.domain.StartState
import dev.opendungeon.feature.newstory.domain.TextPart
import dev.opendungeon.feature.newstory.ui.R

/**
 * The four parts of the story as cards, each showing what it holds, with Begin at the foot. Limits, which are set once
 * and rarely changed, wait behind the settings mark. While the opening is written it takes the parts' place.
 */
@Composable
internal fun OverviewBody(state: StartState, onIntent: (StartIntent) -> Unit) {
    val writing = state.beginning as? Beginning.Writing
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack = { onIntent(StartIntent.Back) }) {
            if (writing == null) {
                GhostIconButton(PaperIcons.Settings, stringResource(R.string.start_limits), onClick = {
                    onIntent(StartIntent.OpenLimits)
                })
            }
        }
        PageTitle(stringResource(R.string.choice_title))
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (writing != null) {
                Text(writing.text, style = Paper.type.story, color = Paper.colors.ink)
            } else {
                Parts(state, onIntent)
            }
        }
        Foot(state, writing != null, onIntent)
    }
}

@Composable
private fun ColumnScope.Parts(state: StartState, onIntent: (StartIntent) -> Unit) {
    val parts = state.parts
    PartCard(
        name = stringResource(R.string.part_instructions),
        tag = parts.instructions.preset ?: stringResource(R.string.preset_custom),
        text = parts.instructions.text,
        onClick = { onIntent(StartIntent.OpenPart(TextPart.Instructions)) },
    )
    PartCard(
        name = stringResource(R.string.part_authors_note),
        tag = parts.authorsNote.preset ?: stringResource(R.string.preset_custom),
        text = parts.authorsNote.text,
        onClick = { onIntent(StartIntent.OpenPart(TextPart.AuthorsNote)) },
    )
    PartCard(
        name = stringResource(R.string.part_essentials),
        tag = null,
        text = parts.essentials,
        onClick = { onIntent(StartIntent.OpenPart(TextPart.Essentials)) },
    )
    PartCard(
        name = stringResource(R.string.part_cards),
        tag = parts.cards.size.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.cards_count, it, it) },
        text = parts.cards.names(),
        onClick = { onIntent(StartIntent.OpenCards) },
    )
}

/** The cards by name, as one line to recognise them by. */
private fun List<CardSummary>.names(): String = map(CardSummary::name).filter(String::isNotBlank).joinToString(" · ")

/** One part as a card the whole of which opens it: its name, the preset it is when it is one, and its first lines. */
@Composable
private fun PartCard(name: String, tag: String?, text: String, onClick: () -> Unit) {
    val colors = Paper.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.hairline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tag?.let { Text(it.uppercase(), style = Paper.type.label, color = colors.muted) }
        Text(name, style = Paper.type.cardName, color = colors.ink)
        if (text.isNotBlank()) {
            Text(
                text,
                style = Paper.type.cardText,
                color = colors.inkSoft,
                maxLines = PREVIEW_LINES,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** What the opening is written with and Begin; while it is written, Stop. */
@Composable
private fun Foot(state: StartState, writing: Boolean, onIntent: (StartIntent) -> Unit) {
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        (state.beginning as? Beginning.Failed)?.let { failed ->
            Text(
                failureMessages().of(failed.error),
                style = Paper.type.caption,
                color = Paper.colors.lead,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        ModelLineText(model = state.writer, writing = writing, onChoose = { onIntent(StartIntent.ChooseModel) })
        if (writing) {
            SheetButton(stringResource(R.string.start_writing_stop), onClick = { onIntent(StartIntent.Back) })
        } else {
            InkButton(
                text = stringResource(R.string.start_begin),
                icon = PaperIcons.Wand,
                onClick = { onIntent(StartIntent.Begin) },
            )
        }
    }
}

private const val PREVIEW_LINES = 3
