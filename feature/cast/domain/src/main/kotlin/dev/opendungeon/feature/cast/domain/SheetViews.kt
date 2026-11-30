package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.ledger.Certainty
import dev.opendungeon.domain.ledger.Check
import dev.opendungeon.domain.ledger.Entry
import dev.opendungeon.domain.ledger.FactId
import dev.opendungeon.domain.ledger.How
import dev.opendungeon.domain.ledger.Known
import dev.opendungeon.domain.ledger.Learned
import dev.opendungeon.domain.ledger.Ledger
import dev.opendungeon.domain.ledger.LedgerOp
import dev.opendungeon.domain.ledger.Point
import dev.opendungeon.domain.ledger.Source
import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.story.Character
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property
import dev.opendungeon.domain.story.Secret

/**
 * Lays a story's ledger out as the people screens show it. Pure: the same story, ledger and choices always
 * give the same sheet, so every rule about spoilers and what is shown lives here and is tested here.
 *
 * A spoiler is anything the player's character does not know at the point shown: the player reads the story
 * through them, so what they have not learned is not the player's to see unless the author's view is on.
 */
internal object SheetViews {

    fun people(read: StoryLedger): PeopleSheet {
        val ledger = read.ledger
        val rows = read.story.setup.people.map { person ->
            val now = ledger.properties(person.id)
            PersonRow(
                id = person.id,
                you = person.id == read.you,
                name = person.name,
                role = person.role,
                summary = now.filter { ledger.knows(read.you, it.id) }
                    .joinToString(" · ") { it.fact.text }
                    .ifEmpty { null },
                changed = now.count { it.source != Source.Creation },
                met = person.id in read.met,
            )
        }
        // Only what someone's sheet shows, so the count never names a check there is nowhere to settle.
        val people = read.story.setup.people.map { it.id }
        val checks = ledger.checks.count { check -> people.any { check.concerns(it) } }
        return PeopleSheet(read.story.id, read.story.title, rows, checks, lore(read))
    }

    /** Each card with the facts that concern it which the player's character knows, unsure ones included. */
    private fun lore(read: StoryLedger): List<LoreRow> {
        val ledger = read.ledger
        val known = ledger.entries.filter { entry ->
            entry.fact.concerns.isNotEmpty() && ledger.knows(read.you, entry.id, includeUnsure = true)
        }
        return read.story.setup.lore.map { card ->
            LoreRow(
                card = card,
                facts = known.filter { card.id in it.fact.concerns }.map { entry ->
                    val until = entry.until?.let(::mark)
                    LoreFact(entry.id, entry.fact.text, mark(entry.since), until, entry.source.author())
                },
            )
        }
    }

    /** [person]'s sheet at the point of order [at], or now when [at] is `null`; `null` when they are not in it. */
    fun person(read: StoryLedger, person: CharacterId, at: Int?, authorView: Boolean): PersonSheet? {
        val character = read.story.setup.people.firstOrNull { it.id == person } ?: return null
        val ledger = read.ledger
        val point = at?.let(ledger.points::getOrNull) ?: ledger.now
        val sheet = Sheet(read, character, point, authorView)
        return PersonSheet(
            story = read.story.id,
            id = person,
            you = person == read.you,
            card = character.card(),
            secret = sheet.secret(),
            time = StoryClock(ledger.points.map(::mark), point.order),
            now = sheet.properties(),
            suggestedLabels = Property.SUGGESTED.filterNot { label ->
                ledger.properties(person, point).any { it.fact.property?.let(Property::keyOf) == Property.keyOf(label) }
            },
            knows = sheet.knows(),
            aboutChoices = aboutChoices(read),
            canBelieve = person != read.you,
            unaware = if (person == read.you) emptyList() else sheet.unaware(),
            surprises = if (person == read.you) emptyList() else sheet.surprises(),
            checks = sheet.checks(),
            authorView = authorView,
        )
    }

    /** Everyone in the story, the player's character first, then every card. */
    private fun aboutChoices(read: StoryLedger): List<Subject> = read.story.setup.people.map { person ->
        Subject.Person(person.id, person.name ?: person.role, you = person.id == read.you, self = false)
    } + read.story.setup.lore.map { Subject.Lore(it.id, it.name) }

    fun mark(point: Point): TimeMark = TimeMark(point.order, point.time?.label)

    /** One person's sheet being laid out at [at]. */
    private class Sheet(
        private val read: StoryLedger,
        private val person: Character,
        private val at: Point,
        private val author: Boolean,
    ) {
        private val ledger: Ledger = read.ledger
        private val you: CharacterId = read.you
        private val names: Map<CharacterId, String?> = read.story.setup.people.associate { it.id to it.name }
        private val pinned: Set<FactId> = ledger.pinned(person.id)

        /**
         * [entry]'s words, or `null` while the player's character does not know them. What the player wrote
         * themselves, or had the assistant write, is never a spoiler to them.
         */
        private fun shown(entry: Entry): String? = entry.fact.text.takeIf {
            author || entry.source == Source.Player || entry.source == Source.Assistant ||
                ledger.knows(you, entry.id, at, includeUnsure = true)
        }

        fun secret(): ShownSecret = when (val secret = person.secret) {
            Secret.None -> ShownSecret.None
            is Secret.Known -> ShownSecret.Shown(secret.text, sealed = false)
            is Secret.Sealed -> if (author) ShownSecret.Shown(secret.text, sealed = true) else ShownSecret.Sealed
        }

        fun properties(): List<PropertyLine> = ledger.properties(person.id, at).map { entry ->
            PropertyLine(
                fact = entry.id,
                label = checkNotNull(entry.fact.property),
                value = shown(entry),
                since = mark(entry.since),
                by = entry.source.author(),
                before = ledger.history(entry.id).map { PastValue(shown(it), mark(it.since)) },
            )
        }

        fun knows(): Knowledge = KnowledgeLayout(read, person.id, at).lay(
            ledger.knowledgeOf(person.id, at).map { known -> known to line(known) },
        )

        private fun line(known: Known): KnownLine {
            val entry = known.entry
            val learned = known.learned
            return KnownLine(
                fact = entry.id,
                text = shown(entry),
                about = entry.fact.property?.let { label ->
                    entry.fact.about.joinToString { names[it] ?: "?" } + " · " + label
                },
                property = entry.fact.property,
                how = learned?.learning() ?: Learning.Public,
                since = mark(learned?.at ?: entry.since),
                perception = learned?.id,
                unsure = learned?.certainty == Certainty.Unsure,
                outdated = known.endsForThem != null,
                stale = known.endsForThem == null && !entry.holdsAt(at),
                untrue = entry.fact.untrue,
                pinned = entry.id in pinned,
            )
        }

        fun unaware(): List<UnawareLine> = ledger.unknownTo(person.id, at)
            .filter { it.holdsAt(at) }
            .map { UnawareLine(it.id, shown(it), mark(it.since)) }

        fun surprises(): List<Surprise> = ledger.changedSince(person.id, you, at).map { change ->
            Surprise(
                label = change.now.fact.property.orEmpty(),
                now = change.now.fact.text,
                theyThink = change.theyKnow?.fact?.text,
            )
        }

        fun checks(): List<CheckLine> = ledger.checks.mapNotNull { check ->
            when (check) {
                is Check.Unsure -> check.takeIf { it.learned.who == person.id }?.let {
                    CheckLine.Unsure(it.learned.id, it.entry.id, shown(it.entry), mark(it.learned.at))
                }
                is Check.Detached -> check.op.detachedFor(person.id)
            }
        }

        private fun Learned.learning(): Learning = when (val way = how) {
            How.Witnessed -> Learning.Witnessed
            How.Saw -> Learning.Saw
            How.FromTheStart -> Learning.FromTheStart
            is How.Told -> Learning.Told(way.by?.let { names[it] })
        }
    }

    private fun Check.concerns(who: CharacterId): Boolean = when (this) {
        is Check.Unsure -> learned.who == who
        is Check.Detached -> op.detachedFor(who) != null
    }

    /** The detached op as a check on [who]'s sheet, when it was about them: a fact about them, or a learning. */
    private fun LedgerOp.detachedFor(who: CharacterId): CheckLine.Detached? = when (this) {
        is LedgerOp.Establish -> CheckLine.Detached(id, fact.text).takeIf { who in fact.about }
        is LedgerOp.Perceive -> CheckLine.Detached(id, null).takeIf { perception.who == who }
        else -> null
    }

    private fun Source.author(): Author = when (this) {
        Source.Creation -> Author.Creation
        is Source.Scraper -> Author.Story
        Source.Player, Source.Assistant -> Author.Player
    }
}
