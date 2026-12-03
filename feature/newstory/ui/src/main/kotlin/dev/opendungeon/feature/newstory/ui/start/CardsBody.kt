package dev.opendungeon.feature.newstory.ui.start

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.domain.story.CardTemplate
import dev.opendungeon.feature.newstory.domain.CardSummary
import dev.opendungeon.feature.newstory.domain.StartScreen
import dev.opendungeon.feature.newstory.ui.R

/** The story cards, each opening to be edited, and the plus that starts a new one from a blank template. */
@Composable
internal fun CardsBody(screen: StartScreen.Cards, onIntent: (StartIntent) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopRow(onBack = { onIntent(StartIntent.Back) }) {
            NewCardButton(screen.templates, onIntent)
        }
        PageTitle(stringResource(R.string.part_cards))
        LazyColumn(
            Modifier.weight(1f).navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(screen.cards, key = { it.ref.toString() }) { card ->
                CardRow(card, onClick = { onIntent(StartIntent.EditCard(card.ref)) })
            }
        }
    }
}

/** The plus, and the templates it offers. */
@Composable
private fun NewCardButton(templates: List<CardTemplate.Kind>, onIntent: (StartIntent) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        GhostIconButton(
            PaperIcons.Plus,
            stringResource(R.string.cards_new),
            onClick = { open = true },
            tint = Paper.colors.ink,
            iconSize = 24,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Paper.colors.card) {
            templates.forEach { kind ->
                DropdownMenuItem(
                    text = { Text(stringResource(kind.labelRes()), style = Paper.type.body, color = Paper.colors.ink) },
                    onClick = {
                        open = false
                        onIntent(StartIntent.NewCard(kind))
                    },
                )
            }
        }
    }
}

/** One card: what it is of, its name, and the first thing it says. */
@Composable
private fun CardRow(card: CardSummary, onClick: () -> Unit) {
    val colors = Paper.colors
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.card)
            .border(1.dp, colors.hairline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(card.kind.labelRes()).uppercase(), style = Paper.type.label, color = colors.muted)
        Text(card.name, style = Paper.type.cardName, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        card.line?.let {
            Text(
                it,
                style = Paper.type.cardText,
                color = colors.inkSoft,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
