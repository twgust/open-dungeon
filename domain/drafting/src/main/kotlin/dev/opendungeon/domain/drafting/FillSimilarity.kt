package dev.opendungeon.domain.drafting

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject

/**
 * Tells a new idea for a blank from a reworded old one. Asked for more words, a model drifts back to what it
 * was shown: "drunk wizard" comes back as "drunken wizard", "tipsy wizard" and "drunk druid". None of those
 * repeats a word exactly, so a blank keeps only the words this says are new.
 */
public interface FillSimilarity {
    /**
     * The [candidates], in order, that are like none of [offered] and none of the candidates kept before
     * them. Suspends so that a judge slower than plain text, such as embeddings, can stand behind it.
     */
    public suspend fun distinct(candidates: List<String>, offered: List<String>): List<String>
}

/**
 * Compares the words that carry meaning. Two fills are alike when at least half the meaningful words of the
 * shorter one are in the other, so a fill that keeps the noun or the twist of one already offered is a
 * variant of it, while two acts that share only a word in passing are not. Words are cut to a rough stem
 * first, so "drunken" is "drunk" and "wizards" is "wizard". It knows no synonyms: "tipsy" and "drunk" are
 * told apart, so the prompt still has to ask for ideas, not rewordings.
 */
@Inject
@ContributesBinding(AppScope::class)
public class LexicalFillSimilarity : FillSimilarity {

    override suspend fun distinct(candidates: List<String>, offered: List<String>): List<String> {
        val kept = offered.mapTo(mutableListOf(), ::Shape)
        return candidates.filter { candidate ->
            val shape = Shape(candidate)
            kept.none { it.alike(shape) }.also { fresh -> if (fresh) kept += shape }
        }
    }

    /** A fill as compared: as a reader would read it, and by its meaningful words. */
    private class Shape(fill: String) {
        private val plain = fill.trim().lowercase()
        private val stems: Set<String> = plain.split(NOT_A_WORD)
            .filter { it.length >= MIN_WORD && it !in FILLER }
            .mapTo(linkedSetOf(), ::stem)

        fun alike(other: Shape): Boolean {
            if (plain == other.plain) return true
            if (stems.isEmpty() || other.stems.isEmpty()) return false
            val shared = stems.count { mine -> other.stems.any { sameStem(mine, it) } }
            return shared * 2 >= minOf(stems.size, other.stems.size)
        }
    }

    private companion object {
        val NOT_A_WORD = Regex("""[^\p{L}\p{N}]+""")

        /** Shorter than this is a letter left from an apostrophe: the "s" in "doctor's". */
        const val MIN_WORD = 2

        /** A stem keeps at least this many letters, and shares a start with a longer word only from this many. */
        const val MIN_STEM = 4

        /** Endings cut from a word, longest first, while the stem keeps [MIN_STEM] letters. */
        val ENDINGS = listOf("ing", "en", "ed", "es", "s")

        /** Words that hold a fill together without saying what it is. */
        val FILLER: Set<String> =
            """
            a an the some any of to in on at by for from with into onto and or but as about over under
            your you my me his her him their them its our us this that these those one who whose
            is are was were be been
            """.trim().split(Regex("""\s+""")).toSet()

        fun stem(word: String): String = ENDINGS
            .firstOrNull { word.endsWith(it) && word.length - it.length >= MIN_STEM }
            ?.let { word.dropLast(it.length) }
            ?: word

        /** The same word, or one the start of the other: "drunk" and "drunkard". */
        fun sameStem(a: String, b: String): Boolean {
            val (short, long) = if (a.length <= b.length) a to b else b to a
            return short == long || (short.length >= MIN_STEM && long.startsWith(short))
        }
    }
}
