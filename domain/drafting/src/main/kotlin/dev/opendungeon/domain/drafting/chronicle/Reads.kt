package dev.opendungeon.domain.drafting.chronicle

import dev.opendungeon.core.model.AiModel
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Beat
import dev.opendungeon.domain.story.IdGenerator
import dev.opendungeon.domain.story.Passage
import dev.opendungeon.domain.story.PassageId
import dev.opendungeon.domain.story.Story
import dev.opendungeon.domain.story.StoryRepository

/** Exchanges in a row with beats no passage tells, to read into one passage. */
internal class Part(val exchanges: Int, val beats: List<Beat>)

/** Choosing what of a story to read, and reading it into the chronicle: for summarizing anew and for capturing. */
internal object Reads {

    /**
     * The oldest settled exchanges, in a row, that no passage of [current] tells: as many as fit in one read, and only
     * the first of them in part told; `null` when every one is told.
     */
    fun oldestUnread(beats: List<Beat>, current: List<Passage>): Part? {
        val told = current.flatMapTo(HashSet(), Passage::beats)
        val whole = Exchanges.settled(beats)
        val untold = whole.map { exchange -> exchange.filterNot { it.id in told } }
        val first = untold.indexOfFirst { it.isNotEmpty() }.takeIf { it >= 0 } ?: return null
        val taken = mutableListOf(untold[first])
        var length = untold[first].sumOf { it.text.length }
        for (index in first + 1 until untold.size) {
            val next = untold[index]
            val nextLength = next.sumOf { it.text.length }
            val fits = taken.size < PART_EXCHANGES && length + nextLength <= PART_LENGTH
            if (!fits || next.size != whole[index].size) break
            taken += next
            length += nextLength
        }
        return Part(taken.size, taken.flatten())
    }

    /**
     * The latest beats of [beats] after the last one [current] tells, the open exchange among them, as far back as
     * fits in one read; `null` when the latest beat is already told.
     */
    fun latestUntold(beats: List<Beat>, current: List<Passage>): Part? {
        val told = current.flatMapTo(HashSet(), Passage::beats)
        val after = beats.indexOfLast { it.id in told } + 1
        val exchanges = Exchanges.all(beats.drop(after)).reversed()
        if (exchanges.isEmpty()) return null
        val taken = mutableListOf(exchanges.first())
        var length = exchanges.first().sumOf { it.text.length }
        for (exchange in exchanges.drop(1)) {
            val nextLength = exchange.sumOf { it.text.length }
            if (taken.size >= CAPTURE_EXCHANGES || length + nextLength > PART_LENGTH) break
            taken += exchange
            length += nextLength
        }
        return Part(taken.size, taken.reversed().flatten())
    }

    /**
     * Reads [part] of [story] into a passage with [model], after the lines before it, at most [most] lines, as
     * [marked] says the player asked: `true` once kept, `false` when the chronicle changed meanwhile, or the
     * player asked and nothing in it turned the story.
     */
    @Suppress("LongParameterList") // What one read is, and where it goes.
    suspend fun read(
        story: Story,
        part: Part,
        most: Int,
        marked: Boolean,
        model: AiModel,
        stories: StoryRepository,
        chronicler: Chronicler,
        ids: IdGenerator,
    ): Outcome<Boolean, ChronicleError> {
        val current = story.chronicle.current(story.beats)
        val at = story.beats.indexOf(part.beats.first())
        val before = story.beats.take(at).mapTo(HashSet(), Beat::id)
        val earlier = current.filter {
            it.beats.first() in before
        }.flatMap(Passage::lines).takeLast(Folds.EARLIER_LINES)
        return when (val read = chronicler.read(story.id, story.setup, earlier, part.beats, most, marked, model)) {
            is Outcome.Failure -> Outcome.Failure(ChronicleError.Drafting(read.error))
            // Asked for and finding nothing, it leaves the beats untold, for the next ask to look at again.
            is Outcome.Success if marked && read.value.isEmpty() -> Outcome.Success(false)
            is Outcome.Success -> {
                val fingerprint = Passage.fingerprintOf(part.beats)
                val passage = Passage(PassageId(ids.next()), read.value, part.beats.map(Beat::id), fingerprint)
                when (val edited = stories.editChronicle(story.id, put = listOf(passage))) {
                    is Outcome.Failure -> Outcome.Failure(ChronicleError.Storage(edited.error))
                    is Outcome.Success -> edited
                }
            }
        }
    }

    /** The most lines a part of [exchanges] exchanges adds: one for up to three, one more for every three after. */
    fun linesFor(exchanges: Int): Int = ((exchanges + EXCHANGES_A_LINE - 1) / EXCHANGES_A_LINE).coerceIn(1, MOST_LINES)

    /** The most exchanges read at once. */
    const val PART_EXCHANGES: Int = 12

    /** The most exchanges a capture looks back over: what just happened, and what led to it. */
    const val CAPTURE_EXCHANGES: Int = 6

    /** About how much text, in characters, is read at once: some two and a half thousand tokens. */
    const val PART_LENGTH: Int = 10_000

    /** The most lines one read adds, however long its part. */
    const val MOST_LINES: Int = 4

    /** How many exchanges a part holds for each line it may add. */
    const val EXCHANGES_A_LINE: Int = 3
}
