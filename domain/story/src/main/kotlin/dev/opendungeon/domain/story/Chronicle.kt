package dev.opendungeon.domain.story

import java.security.MessageDigest

@JvmInline
public value class PassageId(public val value: String)

/**
 * What has happened in a story, a short line per event, oldest first: the chain of causes and effects a narrator is
 * reminded of once the beats that told them have left what it reads word for word.
 *
 * It is kept in [Passage]s, each the lines one stretch of beats added. A passage belongs to the beats it tells: taken
 * out of the story, they take it with them, and reworded, they leave a passage read from them out of date. Written
 * apart from play, like a story's title, so a save never undoes a line kept meanwhile.
 */
public data class Chronicle(
    /** In story order, by the first beat each tells. */
    val passages: List<Passage> = emptyList(),
) {
    /**
     * The passages that still tell [beats] as they read now, in story order: none whose beats were taken out, none read
     * from words since changed unless the player kept it as their own, and each beat told once.
     *
     * Where passages tell the same beat, one stands for it: the player's own words first, then an arc, then the passage
     * that tells the most, then the first by id. The player's passages always stand, even over each other: their words
     * are never set aside for a summary's.
     */
    public fun current(beats: List<Beat>): List<Passage> {
        val byId = beats.associateBy(Beat::id)
        val at = beats.withIndex().associate { (index, beat) -> beat.id to index }
        val told = HashSet<BeatId>()
        return passages
            .filter { passage ->
                val tells = passage.beats.map { byId[it] ?: return@filter false }
                passage.kept || passage.fingerprint == Passage.fingerprintOf(tells)
            }
            .sortedWith(STANDING)
            .filter { passage ->
                (passage.kept || passage.beats.none(told::contains)).also { stands ->
                    if (stands) told += passage.beats
                }
            }
            .sortedBy { passage -> at.getValue(passage.beats.first()) }
    }

    /** The passages [current] leaves out: out of date, or telling beats no longer in the story. */
    public fun outdated(beats: List<Beat>): List<Passage> = current(beats).toSet().let { kept ->
        passages.filterNot(kept::contains)
    }

    /**
     * This chronicle with [put] in place of the passages with their ids, or added, and [remove] taken out; `null`, for
     * no change at all, when a passage in [expected] is not held exactly as given, or when a passage put would tell a
     * beat another passage still tells: an edit made on a chronicle since changed never tells a beat twice. Passages
     * are kept in the order written; [current] puts them in story order.
     */
    public fun edited(put: List<Passage>, remove: List<PassageId>, expected: List<Passage>): Chronicle? {
        if (!passages.containsAll(expected)) return null
        val replaced = put.associateBy(Passage::id)
        val gone = remove.toSet()
        val kept = passages.filterNot { it.id in gone }.map { replaced[it.id] ?: it }
        val added = put.filter { new -> kept.none { it.id == new.id } }
        val after = Chronicle(kept + added)
        return after.takeIf { put.none { new -> after.tellsTwice(new, before = passages.find { it.id == new.id }) } }
    }

    /** Whether [passage], [before] it changed, now tells a beat it did not tell then and another passage tells. */
    private fun tellsTwice(passage: Passage, before: Passage?): Boolean {
        val taken = passage.beats - before?.beats.orEmpty().toSet()
        if (taken.isEmpty()) return false
        val others = passages.filterNot { it.id == passage.id }.flatMapTo(HashSet(), Passage::beats)
        return taken.any(others::contains)
    }

    private companion object {
        /** Which passage stands for a beat that more than one tells, first to last. */
        val STANDING: Comparator<Passage> = compareByDescending(Passage::kept)
            .thenByDescending(Passage::arc)
            .thenByDescending { it.beats.size }
            .thenBy { it.id.value }
    }
}

/**
 * The lines one stretch of the story added to its [Chronicle]: an exchange as read, or many folded into one [arc].
 */
public data class Passage(
    val id: PassageId,
    /** The events, oldest first, one line each; none when nothing in the beats changed the story. */
    val lines: List<String>,
    /** The beats it tells, in story order; never empty. */
    val beats: List<BeatId>,
    /** What [beats] read when it was written, as [fingerprintOf] gives it. */
    val fingerprint: String,
    /** Whether it folds the lines of many passages into one, to keep the chronicle short. */
    val arc: Boolean = false,
    /**
     * Whether the player wrote its lines as they stand. Their words are kept: never read again from rewritten beats,
     * never folded into an arc. Taking its beats out of the story still takes it out.
     */
    val kept: Boolean = false,
) {
    init {
        require(beats.isNotEmpty()) { "A passage tells at least one beat" }
        require(beats.toSet().size == beats.size) { "A passage tells each beat once" }
        require(lines.all { it.isNotBlank() && it == it.trim() && '\n' !in it }) { "A line is one trimmed line" }
        require(lines.all { it.length <= MAX_LINE_LENGTH }) { "A line is short" }
    }

    /** This passage with [lines] as the player wrote them, kept as theirs from now on. */
    public fun rewritten(lines: List<String>): Passage = copy(lines = lines, kept = true)

    public companion object {
        /** Longest line: one event, with room for its cause. An arc's line is held to the same. */
        public const val MAX_LINE_LENGTH: Int = 300

        /**
         * The lines [text] holds, as a passage keeps them: one per line, trimmed, blank ones left out, each cut at a word
         * to [MAX_LINE_LENGTH].
         */
        public fun linesOf(text: String): List<String> =
            text.lineSequence().map(String::trim).filter(String::isNotEmpty).map(::cut).toList()

        /**
         * What [beats] read, as one digest: their kinds, how turns were meant, and their words. Changes when any of
         * them is reworded, written again, or meant another way.
         */
        public fun fingerprintOf(beats: List<Beat>): String {
            val digest = MessageDigest.getInstance(ALGORITHM)
            beats.forEach { beat ->
                digest.update("${beat.kind.name}|${beat.mode.name}|${beat.text.length}|".toByteArray())
                digest.update(beat.text.toByteArray())
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        private fun cut(line: String): String {
            if (line.length <= MAX_LINE_LENGTH) return line
            val head = line.take(MAX_LINE_LENGTH + 1)
            return head.substringBeforeLast(' ', missingDelimiterValue = "").trimEnd()
                .ifEmpty { line.take(MAX_LINE_LENGTH).trimEnd() }
        }

        private const val ALGORITHM = "SHA-256"
    }
}
