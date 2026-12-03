package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Character
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/** What [NameRules.judge] finds of a name. */
public sealed interface NameVerdict {
    /** The name can stay. */
    public data object Fits : NameVerdict

    /** The name holds [names], stock names models overuse. */
    public data class Worn(val names: Set<String>) : NameVerdict

    /** The name holds [words] that nobody in the story's tradition is called. */
    public data class OutOfPlace(val words: List<String>) : NameVerdict
}

/** Whether a generated person's name belongs in their story, and what to call them when it does not. */
public interface NameRules {
    /**
     * Whether [person]'s name fits [tradition]. A worn name never fits; past that, every word of the name
     * must be one the tradition's [NameCheck] accepts. Titles, forms of address, single letters and anything
     * from an epithet such as "the" or "of" on are not checked, and neither is a word the player wrote
     * themselves somewhere in [playerWords], worn or not.
     *
     * Someone who is not human, and in a [NameCheck.Medieval] story someone of strange power such as a
     * high mage, is only held to the worn names.
     */
    public fun judge(
        person: Character,
        tradition: NameTradition,
        playerWords: Collection<String> = emptyList(),
    ): NameVerdict

    /**
     * A name for [person] from [offered], shaped like theirs: the same titles and epithet, a family name only
     * if theirs had one, in [tradition]'s order, and a first name for their gender where they have one. No
     * word of it is one a name in [taken] already uses. `null` when [offered] has nothing left to give.
     */
    public fun standIn(
        person: Character,
        offered: NameSample,
        tradition: NameTradition,
        taken: Collection<String>,
    ): String?
}

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class DefaultNameRules(private val traditions: NameTraditions, private val worn: WornNames) : NameRules {

    private val parts by lazy { NameParts(BundledNames.file.parts) }

    /** Every word a name may hold under each check that holds names to a list. */
    private val known: Map<NameCheck, Set<String>> by lazy {
        traditions.all.groupBy(NameTradition::check).mapValues { (_, group) ->
            group.flatMapTo(HashSet()) { tradition ->
                (tradition.feminine + tradition.masculine + tradition.family).flatMap(WornNameList::words)
            }
        }
    }

    override fun judge(person: Character, tradition: NameTradition, playerWords: Collection<String>): NameVerdict {
        val name = person.name ?: return NameVerdict.Fits
        val theirs = playerWords.flatMapTo(HashSet(), worn::foundIn)
        val stock = worn.foundIn(name) - theirs
        if (stock.isNotEmpty()) return NameVerdict.Worn(stock)
        val unbound = tradition.check == NameCheck.Medieval && parts.isUnbound(person)
        if (tradition.check == NameCheck.Open || !parts.isHuman(person) || unbound) return NameVerdict.Fits
        val allowed = known.getValue(tradition.check)
        val written = playerWords.flatMapTo(HashSet(), WornNameList::words)
        val strange = parts.split(name).checked.filterNot { word ->
            word.length == 1 || word in written || word in allowed || parts.isPatronym(word, allowed)
        }
        return if (strange.isEmpty()) NameVerdict.Fits else NameVerdict.OutOfPlace(strange)
    }

    override fun standIn(
        person: Character,
        offered: NameSample,
        tradition: NameTradition,
        taken: Collection<String>,
    ): String? {
        val used = taken.flatMapTo(HashSet(), WornNameList::words)

        fun List<String>.fresh(): String? = firstOrNull { name -> WornNameList.words(name).none(used::contains) }

        val firsts = when (parts.genderOf(person)) {
            Gender.Feminine -> offered.feminine
            Gender.Masculine -> offered.masculine
            null -> offered.feminine.zip(offered.masculine) { a, b -> listOf(a, b) }.flatten()
        }
        val first = firsts.fresh() ?: return null
        val old = parts.split(person.name.orEmpty())
        val family = if (old.checked.size > 1) offered.family.fresh() else null
        val core = listOfNotNull(first, family).let { if (tradition.familyFirst) it.reversed() else it }
        return (old.prefix + core + old.tail).joinToString(" ")
    }
}

/** How a person reads as a woman or a man, for a first name that fits. */
internal enum class Gender { Feminine, Masculine }

/**
 * The words around a name that are not the name itself, from [entry]: titles such as "Dr" and "Elder
 * Sister" before it, epithets such as "the Cooper" or "of Ashdown" after it, and patronymics such as
 * Eriksson built on a first name.
 */
internal class NameParts(entry: NamePartsEntry) {

    private val titles = entry.titles.toSet()
    private val epithets = entry.epithets.toSet()
    private val patronyms = entry.patronyms
    private val unboundRoles = entry.unboundRoles.toSet()
    private val human = entry.human.toSet()

    /**
     * A name cut into the titles before it, as written, the words between, and the epithet after it, as
     * written. [checked] are the words between in plain lower case, connectors such as "al" left out.
     */
    class Split(val prefix: List<String>, val checked: List<String>, val tail: List<String>)

    fun split(name: String): Split {
        val tokens = name.replace(ASIDES, " ").split(WHITESPACE).filter(String::isNotBlank)
        val prefix = tokens.takeWhile { token ->
            WornNameList.words(token).let {
                it.isNotEmpty() &&
                    it.all(titles::contains)
            }
        }
        val rest = tokens.drop(prefix.size)
        val tailAt =
            rest.indexOfFirst { WornNameList.words(it).singleOrNull() in epithets }.takeIf { it >= 0 } ?: rest.size
        val checked = rest.take(tailAt).flatMap(WornNameList::words).filterNot(epithets::contains)
        return Split(prefix, checked, rest.drop(tailAt))
    }

    /** Whether [word] is a first name in [names] with a patronymic ending, as Eriksson or Ivanovna are. */
    fun isPatronym(word: String, names: Set<String>): Boolean = patronyms.any { ending ->
        word.endsWith(ending) &&
            word.removeSuffix(ending).let { it.length > 1 && it in names }
    }

    /** Whether [person] is human, which anyone is unless a species says otherwise. */
    fun isHuman(person: Character): Boolean {
        val kinds = person.properties.filter { it.label.trim().lowercase() in SPECIES }
        return kinds.isEmpty() || kinds.any { kind -> WornNameList.words(kind.value).any(human::contains) }
    }

    /** Whether [person]'s role or properties make them one of strange power, such as a high mage. */
    fun isUnbound(person: Character): Boolean = (listOfNotNull(person.role) + person.properties.map { it.value })
        .flatMap(WornNameList::words)
        .any(unboundRoles::contains)

    fun genderOf(person: Character): Gender? {
        val said = person.properties
            .filter { it.label.trim().lowercase() in GENDER }
            .flatMap { WornNameList.words(it.value) }
        return when {
            said.any(FEMININE::contains) -> Gender.Feminine
            said.any(MASCULINE::contains) -> Gender.Masculine
            else -> null
        }
    }

    private companion object {
        /** Nicknames and asides inside a name, such as "Robert \"Bobby\" Hale" or "Ann (Nan) Webb". */
        val ASIDES = Regex(""""[^"]*"|“[^”]*”|\([^)]*\)""")
        val WHITESPACE = Regex("""\s+""")
        val SPECIES = setOf("species", "race", "kind")
        val GENDER = setOf("gender", "sex")
        val FEMININE = setOf("woman", "female", "girl", "feminine", "f", "she", "lady")
        val MASCULINE = setOf("man", "male", "boy", "masculine", "m", "he")
    }
}
