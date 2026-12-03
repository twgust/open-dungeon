package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.StoryChoices
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn

/**
 * How the people of a story are named, so a slice of life gets a Lisa and a wuxia a Zhao Wen rather than
 * every story getting the same invented fantasy names.
 */
public interface NamingGuide {
    /** The rule every story follows, whatever its genres: names come from the setting's families. */
    public val rule: String

    /**
     * The naming notes for [story], one per line: the rule every story follows, then one for each genre the guide
     * knows that its plot essentials name, in the order they name them, and a reminder that their examples are only
     * examples. Essentials that name no genre the guide knows add nothing; the first rule still ties names to the
     * setting.
     */
    public fun of(story: StoryChoices): List<String>
}

/** The guide bundled with this module, from `prompts/names.json`. */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
public class BundledNamingGuide : NamingGuide {

    private val guide by lazy {
        BundledNames.file.let { GenreNaming(it.always, it.examplesNote, it.styles) }
    }

    override val rule: String get() = BundledNames.file.always

    override fun of(story: StoryChoices): List<String> = guide.of(story.essentials)
}

/** Finds the genres the player's words name, and the naming style that fits each. */
internal class GenreNaming(private val always: String, private val examplesNote: String, styles: List<NameStyle>) {

    /** Every genre phrase with its style and a pattern that finds it as whole words, longest first. */
    private val phrases: List<Pair<Regex, NameStyle>> = styles
        .flatMap { style -> style.genres.map { it to style } }
        .sortedByDescending { (phrase, _) -> phrase.length }
        .map { (phrase, style) -> Regex("""(?<![\p{L}\p{N}])${Regex.escape(phrase)}(?![\p{L}\p{N}])""") to style }

    init {
        val all = styles.flatMap(NameStyle::genres)
        require(all.all { it == it.lowercase() && it.isNotBlank() }) { "Genre phrases are lower case words" }
        require(all.size == all.toSet().size) { "A genre phrase belongs to one style" }
    }

    fun of(words: String): List<String> {
        val styled = named(words).map { (style, named) ->
            "${named.joinToString(" and ").replaceFirstChar(Char::titlecase)}: ${style.names}"
        }
        return listOf(always) + styled + listOfNotNull(examplesNote.takeIf { styled.isNotEmpty() })
    }

    /**
     * The styles whose phrases [words] name, in the order first named, each with the phrases named for it. A longer
     * phrase claims its words before a shorter one inside it, so "cosmic horror" is not also read as plain horror.
     */
    private fun named(words: String): Map<NameStyle, List<String>> {
        val text = words.lowercase()
        val claimed = mutableListOf<IntRange>()
        val found = phrases.flatMap { (pattern, style) ->
            pattern.findAll(text).filter { hit -> claimed.none { it.overlaps(hit.range) } }
                .onEach { claimed += it.range }
                .map { Triple(it.range.first, style, it.value) }
                .toList()
        }
        return found.sortedBy { it.first }
            .groupBy({ it.second }, { it.third })
            .mapValues { (_, named) -> named.distinct() }
    }

    private fun IntRange.overlaps(other: IntRange) = first <= other.last && other.first <= last

    /** The style whose longest phrase appears in [genre], so "cosmic horror" is not read as plain horror. */
    fun styleOf(genre: String): NameStyle? {
        val text = genre.lowercase()
        return phrases.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second
    }
}

/** [NamingGuide.of] as a prompt section, under [heading]. */
internal fun NamingGuide.notes(story: StoryChoices, heading: String = NAMES): String = buildString {
    append(heading)
    of(story).forEach { append("\n- $it") }
}

private const val NAMES = "Names:"
