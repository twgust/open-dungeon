package dev.opendungeon.domain.drafting

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The naming rules bundled with this module, read once. They are data, not code, so a genre's names or a
 * worn name can be added without touching a rule.
 */
internal object BundledNames {
    private const val RESOURCE = "/dev/opendungeon/domain/drafting/prompts/names.json"

    val file: NamesFile by lazy {
        val text = requireNotNull(javaClass.getResourceAsStream(RESOURCE)) { "Missing $RESOURCE" }
            .bufferedReader()
            .use { it.readText() }
        Json.decodeFromString<NamesFile>(text)
    }
}

/**
 * `names.json`: how every story names people, how each genre does, the names no story uses, the naming
 * traditions a story's people are named from, and the words around a name that are not the name itself.
 */
@Serializable
internal class NamesFile(
    val always: String,
    val examplesNote: String,
    val styles: List<NameStyle>,
    val worn: List<String>,
    val traditions: List<TraditionEntry>,
    val parts: NamePartsEntry,
)

/** How the stories of some genres name people. [genres] are lower case, and the longest match wins. */
@Serializable
internal class NameStyle(val genres: List<String>, val names: String)

/**
 * One naming tradition as `names.json` writes it. A tradition that lists others under [from] draws its names
 * from theirs and has none of its own.
 */
@Serializable
internal class TraditionEntry(
    val id: String,
    val describes: String,
    val check: String,
    val familyFirst: Boolean,
    val feminine: List<String> = emptyList(),
    val masculine: List<String> = emptyList(),
    val family: List<String> = emptyList(),
    val from: List<String> = emptyList(),
)

/** The words around a name that are not checked as one, as `names.json` lists them. See [NameParts]. */
@Serializable
internal class NamePartsEntry(
    val titles: List<String>,
    val epithets: List<String>,
    val patronyms: List<String>,
    val unboundRoles: List<String>,
    val human: List<String>,
)
