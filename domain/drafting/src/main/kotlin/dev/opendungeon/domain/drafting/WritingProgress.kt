package dev.opendungeon.domain.drafting

import java.math.BigDecimal

/** Story text a model is writing, as it streams. A run ends with exactly one [Written] or [Failed]. */
public sealed interface WritingProgress {
    /** The text so far. */
    public data class Writing(val text: String) : WritingProgress

    /** The finished text, and what writing it cost in USD, when OpenRouter said. */
    public data class Written(val text: String, val cost: BigDecimal? = null) : WritingProgress

    public data class Failed(val error: DraftingError) : WritingProgress
}
