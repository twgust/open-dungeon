package dev.opendungeon.tools.continuity.context

import dev.opendungeon.tools.continuity.context.TranscriptPolicy.Projection
import dev.opendungeon.tools.continuity.context.TranscriptPolicy.Window
import dev.opendungeon.tools.continuity.ledger.KnowledgeSource
import dev.opendungeon.tools.continuity.ledger.OracleKnowledge

/**
 * Policies as they are named on the command line and in reports: an optional projection, a window, then
 * any knowledge layers, as in `perceived/recent:3+common+dated`.
 *
 * Windows:
 * - `none`: nothing of the story, only its setup; the floor that says what is a guess.
 * - `full`: the whole transcript.
 * - `recent:N`: the last N turns verbatim.
 * - `chars:N`: the newest N characters, the app's current window at `chars:12000`.
 *
 * Projections, before the window:
 * - `perceived/`: a character reader gets only what they perceived, the player's thoughts left out.
 * - `perceived-raw/`: the same, but the player's line as typed, thoughts and all.
 * - `tagged/`: everything, each part marked with who perceived it.
 *
 * Layers, after the window (see [KnowledgeLayer]): `+common`, `+ledger`, `+dated` and `+gaps`.
 *
 * A policy reads the scenario's own record of who perceived and knows what, unless it ends in `@scrape`:
 * then a scraper works both out from the raw turns as they are played, as in `perceived/recent:3+dated@scrape`.
 */
internal object PolicySpec {

    /**
     * What `run` compares when no policy is named: today's app, the window sizes in question, the two bounds,
     * and the floor that tells a guess from a leak.
     */
    val Defaults: List<String> = listOf("none", "full", "chars:12000", "recent:3", "recent:6", "perceived/full")

    /**
     * The policy [spec] names, or a message saying what is wrong with it. [scraped] is the source an `@scrape`
     * policy reads; without one, such a policy is refused.
     */
    fun parse(spec: String, scraped: KnowledgeSource? = null): Result<ContextPolicy> = runCatching {
        val trimmed = spec.trim()
        val scrape = scrapes(trimmed)
        val source = if (scrape) {
            requireNotNull(scraped) { "Policy '$spec' scrapes the story, but no scraper was set up" }
        } else {
            OracleKnowledge
        }
        val parts = trimmed.removeSuffix(SCRAPE).split(LAYER)
        val (projection, windowSpec) = Projection.split(parts.first())
        val window = when {
            windowSpec == Window.All.spec -> Window.All
            windowSpec == Window.None.spec -> Window.None
            windowSpec.startsWith(RECENT) -> Window.LastTurns(count(windowSpec.removePrefix(RECENT), spec))
            windowSpec.startsWith(CHARS) -> Window.Characters(count(windowSpec.removePrefix(CHARS), spec))
            else -> throw IllegalArgumentException(
                "Unknown policy '$spec'; use none, full, recent:N or chars:N, optionally after perceived/, " +
                    "perceived-raw/ or tagged/, and optionally followed by layers such as +common",
            )
        }
        val transcript = TranscriptPolicy(window, projection)
        val layers = parts.drop(1).map(KnowledgeLayer::parse)
        if (layers.isEmpty() && !scrape) transcript else KnowledgePolicy(transcript, layers, source)
    }

    /** Whether [spec] has its knowledge scraped, and so needs a scraper to [parse]. */
    fun scrapes(spec: String): Boolean = spec.trim().endsWith(SCRAPE)

    private fun count(text: String, spec: String): Int =
        requireNotNull(text.toIntOrNull()?.takeIf { it >= 1 }) { "Policy '$spec' needs a whole number of at least 1" }

    private const val LAYER = "+"
    private const val SCRAPE = "@scrape"
    private const val RECENT = "recent:"
    private const val CHARS = "chars:"
}
