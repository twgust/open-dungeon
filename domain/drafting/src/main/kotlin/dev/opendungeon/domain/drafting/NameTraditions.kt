package dev.opendungeon.domain.drafting

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * A way families name their children: present-day English, Old Norse, Korean. Every generated person is
 * named from the tradition their story resolves to, so a story set today gets a Gary Johnson rather than
 * a name nobody has ever been given.
 *
 * [feminine], [masculine] and [family] are names real people carry or carried in it, which prompts offer
 * and checks accept; a tradition that only guards against worn names has none.
 */
public data class NameTradition(
    val id: String,
    /** What setting it names, as a model choosing one reads it: "present-day Japan". */
    val describes: String,
    val check: NameCheck,
    /** Whether the family name is said first, as in Tanaka Yuki. */
    val familyFirst: Boolean,
    val feminine: List<String>,
    val masculine: List<String>,
    val family: List<String>,
)

/** How strictly a tradition's names are held to it. */
public enum class NameCheck {
    /** Every part of a name is one real people carry somewhere in the world today or did in living memory. */
    Real,

    /** Every part of a name is one medieval people carried, so a fantasy world stays grounded. */
    Medieval,

    /** Anything but a worn name goes: myths and worlds without humans have no list to hold names to. */
    Open,
}

/** The naming traditions a story can resolve to. */
public interface NameTraditions {
    /** Every tradition, in the order a model choosing one reads them. */
    public val all: List<NameTradition>

    /** The tradition for a story nothing else fits, which only guards against worn names. */
    public val open: NameTradition

    /** The tradition called [id], or `null` when there is none. */
    public fun byId(id: String): NameTradition? = all.firstOrNull { it.id == id }
}

/** The traditions bundled with this module, from `prompts/names.json`. */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class BundledNameTraditions : NameTraditions {

    private val traditions by lazy { traditionsOf(BundledNames.file.traditions) }

    override val all: List<NameTradition> get() = traditions

    override val open: NameTradition get() = traditions.single { it.check == NameCheck.Open }
}

/**
 * The traditions [entries] describe, each drawing its names from those it lists under `from` where it lists
 * any. Fails on a list a reader could not trust: a repeated id, an unknown check or source, a tradition
 * without names that is not open, or not exactly one open tradition.
 */
internal fun traditionsOf(entries: List<TraditionEntry>): List<NameTradition> {
    val byId = entries.associateBy(TraditionEntry::id)
    require(byId.size == entries.size) { "A naming tradition's id is used once" }
    val traditions = entries.map { entry ->
        val sources = entry.from.map { requireNotNull(byId[it]) { "${entry.id} draws on unknown $it" } } + entry
        val check = NameCheck.entries.singleOrNull { it.name.equals(entry.check, ignoreCase = true) }
        NameTradition(
            id = entry.id,
            describes = entry.describes,
            check = requireNotNull(check) { "${entry.id} has unknown check ${entry.check}" },
            familyFirst = entry.familyFirst,
            feminine = sources.flatMap(TraditionEntry::feminine).distinct(),
            masculine = sources.flatMap(TraditionEntry::masculine).distinct(),
            family = sources.flatMap(TraditionEntry::family).distinct(),
        )
    }
    traditions.forEach {
        require(it.check == NameCheck.Open || (it.feminine.isNotEmpty() && it.masculine.isNotEmpty())) {
            "${it.id} holds names to a list, so it needs names of its own"
        }
    }
    require(traditions.count { it.check == NameCheck.Open } == 1) { "Exactly one naming tradition is open" }
    return traditions
}
