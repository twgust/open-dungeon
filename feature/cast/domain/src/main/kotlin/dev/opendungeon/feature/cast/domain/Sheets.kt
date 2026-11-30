package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.OpId
import dev.opendungeon.domain.ledger.PerceptionId
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.LoreCard
import dev.opendungeon.domain.story.LoreId
import dev.opendungeon.domain.story.StoryId

/*
 * What the people screens show, already decided: every rule about what may be seen, what can be changed and
 * how is applied here, so a screen only lays it out. Nothing a player has not learned is ever in a sheet's text
 * unless the sheet is in the author's view.
 */

/** Everyone in a story, the player's character first, and the places, things and lore it keeps cards for. */
public data class PeopleSheet(
    val story: StoryId,
    val title: String?,
    val people: List<PersonRow>,
    /** How many things in the story's ledger wait for the player to check. */
    val checks: Int,
    /** In the order the player added them. */
    val lore: List<LoreRow> = emptyList(),
)

/** A lore card with what the story has made true of it, as far as the player's character knows. */
public data class LoreRow(
    val card: LoreCard,
    /** Oldest first, those no longer true included and marked. What the player has not learned is left out. */
    val facts: List<LoreFact>,
)

/** Something the ledger holds of a lore card. */
public data class LoreFact(
    val fact: FactId,
    val text: String,
    val since: TimeMark,
    /** When it stopped holding; `null` while it holds. */
    val until: TimeMark?,
    val by: Author,
)

/** One person on the people list. */
public data class PersonRow(
    val id: CharacterId,
    val you: Boolean,
    val name: String?,
    val role: String?,
    /** What is true of them now, values only and in their order: "sixteen · a girl". */
    val summary: String?,
    /** How many of their properties the story changed since it began. */
    val changed: Int,
    /** Met in play and not yet kept: the story brought them in, and they have no card of their own until one is written. */
    val met: Boolean = false,
)

/** One person as the person screen shows them, at one point of the story. */
public data class PersonSheet(
    val story: StoryId,
    val id: CharacterId,
    val you: Boolean,
    /** The card as the author wrote it, to show and to edit. How they started is in [now], not here. */
    val card: Character,
    val secret: ShownSecret,
    val time: StoryClock,
    /** What is true of them at [time]'s point, in the order first set. */
    val now: List<PropertyLine>,
    /** Labels a new property might take, those they already have left out. */
    val suggestedLabels: List<String>,
    /** What they know at [time]'s point, grouped by whom or what it is about and weighted to browse. */
    val knows: Knowledge,
    /** Whom or what something added to what they know can be about: people first, then cards. */
    val aboutChoices: List<Subject>,
    /** Whether something added to what they know may be a belief that is not so: never for the player's character. */
    val canBelieve: Boolean,
    /** What has happened by [time]'s point that they do not know. Only for others than the player's character. */
    val unaware: List<UnawareLine>,
    /** What changed about the player's character since they last shared a scene, as they would find it. */
    val surprises: List<Surprise>,
    val checks: List<CheckLine>,
    val authorView: Boolean,
)

/** A secret as the sheet may show it: its words only when the player knows it or the author looks. */
public sealed interface ShownSecret {
    public data object None : ShownSecret

    /** It is there, and its words are kept from the player. */
    public data object Sealed : ShownSecret

    /** [sealed] when the player does not know it and only the author's view shows it. */
    public data class Shown(val text: String, val sealed: Boolean) : ShownSecret
}

/** The story's points, start to now, and which one the sheet is showing. */
public data class StoryClock(val marks: List<TimeMark>, val at: Int) {
    val showing: TimeMark get() = marks[at]
    val isNow: Boolean get() = at == marks.lastIndex
}

/** A point of the story: [order] 0 is before it begins; [time] is the story's own time for it, when it gave one. */
public data class TimeMark(val order: Int, val time: String?) {
    val isStart: Boolean get() = order == 0
}

/** A property at the sheet's point, with what it was before. */
public data class PropertyLine(
    val fact: FactId,
    val label: String,
    /** `null` while it is a spoiler: the player has not seen it, and the author's view is off. */
    val value: String?,
    val since: TimeMark,
    val by: Author,
    /** Earlier values, newest first, each with when it began. */
    val before: List<PastValue>,
)

/** [value] is `null` while it is a spoiler, as for [PropertyLine.value]. */
public data class PastValue(val value: String?, val since: TimeMark)

/** Who put something in the ledger. */
public enum class Author { Creation, Story, Player }

/**
 * What someone knows at one point, laid out to browse: what they keep always in mind, then everything they know
 * under whom or what it is about, the groups that bear most on them first.
 */
public data class Knowledge(
    /** What they have pinned and know at this point, oldest first. Each is in its group too. */
    val pinned: List<KnownLine>,
    val groups: List<KnowledgeGroup>,
) {
    /** Every line once, group by group. */
    val all: List<KnownLine> get() = groups.flatMap { it.lines }

    public companion object {
        public val None: Knowledge = Knowledge(emptyList(), emptyList())
    }
}

/** What someone knows about one [subject]. */
public data class KnowledgeGroup(
    val subject: Subject,
    /** Its properties, label by label in the order first set, each label's latest value before the older ones. */
    val properties: List<KnownLine>,
    /** Everything else, newest first. */
    val happenings: List<KnownLine>,
    /** How many lines show before the rest wait behind "more"; all of them when only one more would wait. */
    val lead: Int,
    /** Whether it starts closed: what someone knows of themselves, which they hardly need to be told. */
    val folded: Boolean,
) {
    val lines: List<KnownLine> get() = properties + happenings
}

/** Whom or what something known is about. */
public sealed interface Subject {
    /** [you] when they are the player's character; [self] when they are the one whose sheet it is. */
    public data class Person(val id: CharacterId, val name: String?, val you: Boolean, val self: Boolean) : Subject

    public data class Lore(val id: LoreId, val name: String) : Subject

    /** Nobody and nothing in particular: what happened, or how the world is. */
    public data object World : Subject
}

/** Something the person knows at the sheet's point. */
public data class KnownLine(
    val fact: FactId,
    /** `null` while it is a spoiler: the player does not know it, and the author's view is off. */
    val text: String?,
    /** For a property, whose and which: "Alex · Body". */
    val about: String?,
    /** For a property, which: "Body". */
    val property: String?,
    val how: Learning,
    val since: TimeMark,
    /** The perception to take back, when they learned it rather than it being public. */
    val perception: PerceptionId?,
    val unsure: Boolean,
    /** It no longer holds, as far as they know: they learned what replaced it. */
    val outdated: Boolean,
    /** It no longer holds, but they have not learned so: they still believe it. */
    val stale: Boolean,
    /** It was never so: they believe it all the same. */
    val untrue: Boolean = false,
    /** They keep it always in mind: it goes into all they are given to speak from. */
    val pinned: Boolean = false,
)

/** How someone came to know a fact. */
public sealed interface Learning {
    public data object Public : Learning

    public data object FromTheStart : Learning

    public data object Witnessed : Learning

    public data object Saw : Learning

    /** [by] is a name, or `null` when the story does not say who told them. */
    public data class Told(val by: String?) : Learning
}

/** Something that has happened which the person does not know. */
public data class UnawareLine(val fact: FactId, val text: String?, val since: TimeMark)

/** A property of the player's character that would surprise this person on meeting them now. */
public data class Surprise(val label: String, val now: String, val theyThink: String?)

/** Something about this person that waits for the player's eye. */
public sealed interface CheckLine {
    /** The story left it unclear whether they perceived [text]; confirming or rejecting settles it. */
    public data class Unsure(val perception: PerceptionId, val fact: FactId, val text: String?, val since: TimeMark) :
        CheckLine

    /**
     * An edit whose fact or beat is gone, usually because a beat was written again; [what] it said, when it
     * was a fact, or `null` for something they learned. Kept so nothing vanishes unseen, until the player lets
     * [op] go.
     */
    public data class Detached(val op: OpId, val what: String?) : CheckLine
}
