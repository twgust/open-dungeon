package dev.opendungeon.data.backup

import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.ContentLimits
import dev.opendungeon.domain.story.LoreKind
import dev.opendungeon.domain.story.StoryStyle
import dev.opendungeon.domain.story.TurnMode

/**
 * The fixed names a backup writes for each enum value, so renaming a Kotlin constant never changes a backup. An
 * unknown name reads as the safest value, as the database's do.
 */
internal object ArchiveNames {
    const val DEFAULT_DESIRE = "unspoken"
    const val DEFAULT_VIOLENCE = "offstage"

    val desires = Names(
        ContentLimits.Desire.Unspoken to DEFAULT_DESIRE,
        ContentLimits.Desire.Close to "close",
        ContentLimits.Desire.AllTheWay to "all_the_way",
        fallback = ContentLimits.Desire.Unspoken,
    )

    val violences = Names(
        ContentLimits.Violence.Offstage to DEFAULT_VIOLENCE,
        ContentLimits.Violence.Felt to "felt",
        ContentLimits.Violence.Shown to "shown",
        fallback = ContentLimits.Violence.Offstage,
    )

    val kinds = Names(
        Beat.Kind.Opening to "opening",
        Beat.Kind.Turn to "turn",
        Beat.Kind.Narration to "narration",
        fallback = Beat.Kind.Narration,
    )

    val modes = Names(
        TurnMode.Do to "do",
        TurnMode.Say to "say",
        TurnMode.Think to "think",
        TurnMode.Story to "story",
        fallback = TurnMode.Do,
    )

    val lengths = Names(
        StoryStyle.Length.Short to "short",
        StoryStyle.Length.Medium to "medium",
        StoryStyle.Length.Long to "long",
        fallback = StoryStyle.Length.Medium,
    )

    val dialogues = Names(
        StoryStyle.Dialogue.Sparse to "sparse",
        StoryStyle.Dialogue.Balanced to "balanced",
        StoryStyle.Dialogue.Rich to "rich",
        fallback = StoryStyle.Dialogue.Balanced,
    )

    val paces = Names(
        StoryStyle.Pace.Slow to "slow",
        StoryStyle.Pace.Steady to "steady",
        StoryStyle.Pace.Brisk to "brisk",
        fallback = StoryStyle.Pace.Steady,
    )

    val lore = Names(
        LoreKind.Place to "place",
        LoreKind.Thing to "thing",
        LoreKind.Group to "group",
        LoreKind.Lore to "lore",
        fallback = LoreKind.Lore,
    )

    const val GUIDE = "guide"
    const val REASON = "reason"
    const val EDIT = "edit"
}

/** Each value of an enum and its fixed name, both ways; a name it does not know reads as [fallback]. */
internal class Names<E : Enum<E>>(vararg pairs: Pair<E, String>, private val fallback: E) {
    private val names = pairs.toMap()
    private val values = pairs.associate { (value, name) -> name to value }

    init {
        require(names.size == pairs.size && values.size == pairs.size) { "Each value has one name of its own" }
    }

    fun of(value: E): String = names.getValue(value)

    fun read(name: String?): E = name?.let(values::get) ?: fallback
}
