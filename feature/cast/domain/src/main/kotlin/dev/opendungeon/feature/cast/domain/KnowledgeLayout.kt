package dev.opendungeon.feature.cast.domain

import dev.opendungeon.domain.ledger.Fact
import dev.opendungeon.domain.ledger.Known
import dev.opendungeon.domain.ledger.Point
import dev.opendungeon.domain.ledger.StoryLedger
import dev.opendungeon.domain.story.CharacterId
import dev.opendungeon.domain.story.Property

/**
 * Lays out what one person knows so it can be browsed: each fact under the one subject it bears on most, the groups
 * that matter most to them first. Pure, like [SheetViews], which hands it each fact as known with its line.
 *
 * A fact about several people goes under the one who weighs most, so nothing is listed twice; one about nobody goes
 * under the first card it concerns, else under the world. The weights, heaviest first: the player's character, whom
 * every sheet is read through; whoever shares the scene at the point shown; everyone and everything else, by how
 * lately the person learned something of them; last, the person themselves, folded away.
 */
internal class KnowledgeLayout(private val read: StoryLedger, private val whose: CharacterId, private val at: Point) {

    private val people = read.story.setup.people
    private val present = read.ledger.present(at)

    fun lay(lines: List<Pair<Known, KnownLine>>): Knowledge {
        val groups = lines.groupBy { (known, _) -> subjectOf(known.entry.fact) }
            .map { (subject, members) -> group(subject, members) to members }
            .sortedWith(
                compareBy<Pair<KnowledgeGroup, List<Pair<Known, KnownLine>>>> { (group, _) -> weight(group.subject) }
                    .thenByDescending { (_, members) -> members.maxOf { (_, line) -> line.since.order } }
                    .thenBy { (group, _) -> kind(group.subject) }
                    .thenBy { (group, _) -> title(group.subject) },
            )
            .map { it.first }
        val pinned = lines.filter { (_, line) -> line.pinned }
            .sortedBy { (known, _) -> known.entry.since }
            .map { it.second }
        return Knowledge(pinned, groups)
    }

    private fun group(subject: Subject, members: List<Pair<Known, KnownLine>>): KnowledgeGroup {
        val (owned, rest) = members.partition { (_, line) -> line.property != null }
        val properties = owned
            .groupBy { (_, line) -> Property.keyOf(checkNotNull(line.property)) }
            .values
            .sortedBy { label -> label.minOf { (known, _) -> known.entry.since } }
            .flatMap { label ->
                label.sortedWith(
                    compareBy<Pair<Known, KnownLine>> { (_, line) -> line.outdated }
                        .thenByDescending { (known, _) -> known.entry.since },
                )
            }
            .map { it.second }
        val happenings = rest.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Pair<Known, KnownLine>>> { it.value.first.entry.since }
                    .thenByDescending { it.index },
            )
            .map { it.value.second }
        val total = members.size
        return KnowledgeGroup(
            subject = subject,
            properties = properties,
            happenings = happenings,
            lead = if (total <= LEAD + 1) total else LEAD,
            folded = subject is Subject.Person && subject.self,
        )
    }

    private fun subjectOf(fact: Fact): Subject {
        val person = fact.about.minWithOrNull(compareBy<CharacterId> { tier(it) }.thenBy { castIndex(it) })
        if (person != null) return person(person)
        val card = read.story.setup.lore.firstOrNull { it.id in fact.concerns }
        return card?.let { Subject.Lore(it.id, it.name) } ?: Subject.World
    }

    private fun person(id: CharacterId) = Subject.Person(
        id = id,
        name = people.firstOrNull { it.id == id }?.let { it.name ?: it.role },
        you = id == read.you,
        self = id == whose,
    )

    private fun weight(subject: Subject): Int = when (subject) {
        is Subject.Person -> tier(subject.id)
        is Subject.Lore, Subject.World -> ELSE
    }

    private fun tier(id: CharacterId): Int = when (id) {
        whose -> SELF
        read.you -> YOU
        in present -> PRESENT
        else -> ELSE
    }

    /** Those the setup has no card for come after those it has. */
    private fun castIndex(id: CharacterId): Int = people.indexOfFirst { it.id == id }.let {
        if (it <
            0
        ) {
            people.size
        } else {
            it
        }
    }

    /** People before cards, and the world after both, when nothing else tells them apart. */
    private fun kind(subject: Subject): Int = when (subject) {
        is Subject.Person -> 0
        is Subject.Lore -> 1
        Subject.World -> 2
    }

    private fun title(subject: Subject): String = when (subject) {
        is Subject.Person -> subject.name.orEmpty()
        is Subject.Lore -> subject.name
        Subject.World -> ""
    }

    companion object {
        /** Enough to see what a group holds at a glance: a few properties, or the latest few things that happened. */
        const val LEAD: Int = 4

        private const val YOU = 0
        private const val PRESENT = 1
        private const val ELSE = 2
        private const val SELF = 3
    }
}
