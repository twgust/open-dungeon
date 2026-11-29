package dev.opendungeon.domain.drafting

import dev.opendungeon.domain.story.Telling
import java.math.BigDecimal

/** Story text a model is writing, as it streams. A run ends with exactly one [Written] or [Failed]. */
public sealed interface WritingProgress {
    /** The text so far, and how it has been told so far when whatever writes it records that. */
    public data class Writing(val text: String, val telling: Telling? = null) : WritingProgress {
        init {
            require(telling == null || telling.text == text) { "A telling tells the text it comes with" }
        }
    }

    /**
     * The finished text, what writing it cost in USD when OpenRouter said, and how it was told, part by part, when
     * whatever wrote it records that: see [Telling].
     */
    public data class Written(val text: String, val cost: BigDecimal? = null, val telling: Telling? = null) :
        WritingProgress {
        init {
            require(telling == null || telling.text == text) { "A telling tells the text it comes with" }
        }
    }

    public data class Failed(val error: DraftingError) : WritingProgress
}
