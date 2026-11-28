package dev.opendungeon.tools.continuity.scrape

import dev.opendungeon.tools.continuity.model.ModelChoice

/**
 * One structured call per turn: the scraper is shown the [slice] ledger facts bearing most on the turn and
 * answers every change at once, as a batch of the operations a tool loop would make one by one.
 */
internal class SingleCallReader(
    private val scraper: TurnScraper,
    private val model: ModelChoice,
    private val slice: Int = DEFAULT_SLICE,
) : TurnReader {

    init {
        require(slice >= 1) { "Show the scraper at least one fact, not $slice" }
    }

    override val suffix: String = "@scrape"

    override suspend fun read(input: ReadInput): ReadOutput {
        val shown = LedgerSlice.bearingOn(input, slice)
        val messages = ScrapePrompts.messages(input, shown)
        val size = messages.sumOf { it.text.length }
        return ReadOutput(
            reading = scraper.read(messages, model),
            requests = 1,
            largestRequest = size,
            sent = size,
            shown = shown.size,
        )
    }

    companion object {
        /** Enough for a scene's worth of facts, small enough that the prompt stays a couple of thousand tokens. */
        const val DEFAULT_SLICE: Int = 40
    }
}
