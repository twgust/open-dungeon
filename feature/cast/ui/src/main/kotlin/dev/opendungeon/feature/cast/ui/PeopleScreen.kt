package dev.opendungeon.feature.cast.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.ui.CollectEffects
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.StoryId
import dev.opendungeon.feature.cast.domain.PersonRow
import dev.zacsweers.metrox.viewmodel.metroViewModel

@Composable
fun PeopleRoute(
    story: StoryId,
    onPerson: (CharacterId) -> Unit,
    onLeave: () -> Unit,
    viewModel: PeopleViewModel = metroViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, story) { viewModel.onIntent(PeopleIntent.Open(story)) }
    CollectEffects(viewModel.effects) { effect ->
        when (effect) {
            is PeopleEffect.OpenPerson -> onPerson(effect.person)
            PeopleEffect.Leave -> onLeave()
        }
    }
    PeopleScreen(state, viewModel::onIntent)
}

/** Stateless: everyone in the story, the player's character first, each with what is true of them now. */
@Composable
internal fun PeopleScreen(state: PeopleUiState, onIntent: (PeopleIntent) -> Unit, modifier: Modifier = Modifier) {
    BackHandler { onIntent(PeopleIntent.Back) }
    val colors = Paper.colors
    Column(modifier.fillMaxSize().background(colors.paper).safeDrawingPadding()) {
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
            sheet != null -> LazyColumn(contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 40.dp)) {
                item {
                    Column(Modifier.padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            stringResource(R.string.cast_people),
                            style = Paper.type.cardName.copy(fontSize = 34.sp, lineHeight = 1.1.em),
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        sheet.title?.let { Text(it, style = Paper.type.button, color = colors.muted) }
                        if (sheet.checks > 0) {
                            Text(
                                stringResource(R.string.cast_checks, sheet.checks),
                                style = Paper.type.caption,
                                color = colors.ink,
                            )
                        }
                    }
                }
                items(sheet.people, key = { it.id.value }) { person ->
                    PersonEntry(person, onClick = { onIntent(PeopleIntent.OpenPerson(person.id)) })
                    HorizontalDivider(color = colors.divider)
                }
            }
        }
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
        val details = listOfNotNull(
            person.summary,
            stringResource(R.string.cast_changed, person.changed).takeIf { person.changed > 0 },
        )
        if (details.isNotEmpty()) {
            Text(details.joinToString("  ·  "), style = Paper.type.caption, color = colors.muted)
        }
    }
}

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
