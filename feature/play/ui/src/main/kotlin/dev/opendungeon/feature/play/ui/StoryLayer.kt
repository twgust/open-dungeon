package dev.opendungeon.feature.play.ui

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.opendungeon.core.designsystem.Paper
import dev.opendungeon.core.designsystem.PaperIcons
import dev.opendungeon.core.designsystem.component.GhostIconButton
import dev.opendungeon.core.designsystem.component.PageRow
import dev.opendungeon.core.designsystem.component.PaperField
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.SetupRevision
import dev.opendungeon.domain.story.StorySetup

/**
 * The page the story overview is drawn on, given by whoever composes play: [parts] are the story's own words, set in
 * among what else the page holds; [onClose] leaves it.
 */
typealias StoryOverview = @Composable (parts: @Composable () -> Unit, onClose: () -> Unit) -> Unit

/** What the player does to the summary, from the So far page. */
internal class SoFarActions(
    val onRewrite: (PassageId, String) -> Unit,
    val onAdd: (String) -> Unit,
    val onResummarize: () -> Unit,
    val onCondense: () -> Unit,
)

/** The parts of a story under way that can be revised here, each one text. */
private enum class SetupPart { Instructions, Essentials }

/**
 * The story itself, over the play page: the [overview] with its AI instructions, plot essentials and what has happened
 * so far among the rest. A part opens on its own page, over the overview, to its words alone; nothing changes until it
 * is kept, and from then on every beat follows the revision.
 */
@Composable
internal fun StoryLayer(
    setup: SetupRevision,
    chronicle: List<Passage>,
    busy: Boolean,
    overview: StoryOverview,
    onKeep: (SetupRevision) -> Unit,
    actions: SoFarActions,
    onClose: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf<SetupPart?>(null) }
    var soFar by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        // The overview stays beneath an open part, so closing the part finds it as it was, scrolled where it was.
        overview(
            { Parts(setup, chronicle, onOpen = { open = it }, onSoFar = { soFar = true }) },
            onClose,
        )
        val part = open
        when {
            part != null -> PartPage(
                name = stringResource(part.label()),
                text = setup.textOf(part),
                maxLength = part.maxLength,
                onKeep = { text ->
                    onKeep(setup.with(part, text))
                    open = null
                },
                onBack = { open = null },
            )
            // Once open it stays, even while a summary written again starts out empty.
            soFar -> SoFarPage(chronicle, busy, actions, onBack = { soFar = false })
        }
    }
}

/** The story's own parts, each by name over its first lines; So far once there is something to tell. */
@Composable
private fun Parts(setup: SetupRevision, chronicle: List<Passage>, onOpen: (SetupPart) -> Unit, onSoFar: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        SetupPart.entries.forEach { part ->
            PartRow(stringResource(part.label()), setup.textOf(part), onClick = { onOpen(part) })
        }
        // Nothing to show until the first exchange is read: a part appears once it holds something.
        if (chronicle.isNotEmpty()) {
            PartRow(
                name = stringResource(R.string.play_so_far),
                text = chronicle.flatMap(Passage::lines).takeLast(PREVIEW_LINES).joinToString(" "),
                onClick = onSoFar,
            )
        }
    }
}

/** A part by name over its first lines, ending in the mark that it opens. */
@Composable
private fun PartRow(name: String, text: String, onClick: () -> Unit) {
    PageRow(onClick = onClick) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = Paper.type.label, color = Paper.colors.muted)
            if (text.isNotBlank()) {
                Text(
                    text,
                    style = Paper.type.cardText,
                    color = Paper.colors.lead,
                    maxLines = PREVIEW_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * A page of its own over everything, for one part's words: back and the part's name at the top, Keep at the other
 * end once something changed. Back leaves the words as they were.
 */
@Composable
internal fun PartPage(name: String, text: String, maxLength: Int, onKeep: (String) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val field = rememberTextFieldState(text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(focus) { focus.requestFocus() }
    val changed = field.text.toString() != text
    Column(
        Modifier
            .fillMaxSize()
            .background(Paper.colors.paper)
            .safeDrawingPadding()
            .imePadding(),
    ) {
        PageTop(name, onBack) {
            GhostIconButton(
                PaperIcons.Keep,
                stringResource(R.string.play_setup_keep),
                onClick = { onKeep(field.text.toString()) },
                enabled = changed,
                tint = Paper.colors.ink,
            )
        }
        PaperField(
            state = field,
            label = name,
            style = Paper.type.body.copy(lineHeight = 1.4.em),
            maxLength = maxLength,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(start = 28.dp, end = 28.dp, bottom = 20.dp)
                .focusRequester(focus),
        )
    }
}

/** The top of a page over the story: back, the page's [name] in the middle, and [end] at the other side. */
@Composable
internal fun PageTop(name: String, onBack: () -> Unit, end: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GhostIconButton(PaperIcons.Back, stringResource(R.string.play_back), onClick = onBack)
        Text(
            name.uppercase(),
            style = Paper.type.label,
            color = Paper.colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.weight(1f),
        )
        // The name stays centred whether or not there is anything at the end.
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { end() }
    }
}

private fun SetupPart.label(): Int = when (this) {
    SetupPart.Instructions -> R.string.play_setup_instructions
    SetupPart.Essentials -> R.string.play_setup_essentials
}

private val SetupPart.maxLength: Int
    get() = when (this) {
        SetupPart.Instructions -> StorySetup.MAX_INSTRUCTIONS_LENGTH
        SetupPart.Essentials -> StorySetup.MAX_ESSENTIALS_LENGTH
    }

private fun SetupRevision.textOf(part: SetupPart): String = when (part) {
    SetupPart.Instructions -> instructions
    SetupPart.Essentials -> essentials
}

private fun SetupRevision.with(part: SetupPart, text: String): SetupRevision = when (part) {
    SetupPart.Instructions -> copy(instructions = text)
    SetupPart.Essentials -> copy(essentials = text)
}

/** Two lines of a part on the overview: enough to know it again, the rest waits on its page. */
private const val PREVIEW_LINES = 2
