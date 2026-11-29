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
 * A policy reads the scenario's own record of who perceived and knows what, unless it ends in a scraper's
 * suffix: then the scraper works both out from the raw turns as they are played, as in
 * `perceived/recent:3+dated@scrape` (one structured call per turn), `...@scrape-tools` (a tool-calling loop) or
 * `...@app` (the app's own beat reader and shared ledger, as play keeps them).
 *
 * A spec ending in `!voices`, after everything else, narrates in-story beats in voices: see [VoicedPolicy].
 */
internal object PolicySpec {

    /**
     * What `run` compares when no policy is named: today's app, the window sizes in question, the two bounds,
     * and the floor that tells a guess from a leak.
     */
    val Defaults: List<String> = listOf("none", "full", "chars:12000", "recent:3", "recent:6", "perceived/full")

    /**
     * The policy [spec] names, or a message saying what is wrong with it. [sources] are the scraped sources a
     * spec may name by their suffix, such as `@scrape`; a spec naming one not given is refused.
     */
    fun parse(spec: String, sources: List<KnowledgeSource> = emptyList()): Result<ContextPolicy> = runCatching {
        val whole = spec.trim()
        if (whole.endsWith(VoicedPolicy.SUFFIX)) {
            return@runCatching VoicedPolicy(parse(whole.removeSuffix(VoicedPolicy.SUFFIX), sources).getOrThrow())
        }
        val trimmed = whole
        val suffix = sourceOf(trimmed)
        val source = if (suffix == null) {
            OracleKnowledge
        } else {
            requireNotNull(sources.firstOrNull { it.suffix == suffix }) {
                "Policy '$spec' reads knowledge from $suffix, but no such scraper was set up"
            }
        }
        val scrape = source != OracleKnowledge
        val parts = trimmed.removeSuffix(suffix.orEmpty()).split(LAYER)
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

    /** The source suffix [spec] ends in, such as `@scrape`, or `null` when it reads the scenario's own record. */
    fun sourceOf(spec: String): String? = spec.trim().removeSuffix(VoicedPolicy.SUFFIX)
        .substringAfterLast(SOURCE, missingDelimiterValue = "")
        .takeIf { it.isNotEmpty() }?.let { SOURCE + it }

    private fun count(text: String, spec: String): Int =
        requireNotNull(text.toIntOrNull()?.takeIf { it >= 1 }) { "Policy '$spec' needs a whole number of at least 1" }

    private const val LAYER = "+"
    private const val SOURCE = "@"
    private const val RECENT = "recent:"
    private const val CHARS = "chars:"
}
