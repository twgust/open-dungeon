package dev.opendungeon.domain.context

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContextBudgetTest {

    @Test
    fun `a model that holds the default with room to spare, or an unknown one, gets the default`() {
        assertEquals(ContextBudget.Default, ContextBudget.forModel(contextLength = 128_000, maxOutput = 16_384))
        assertEquals(ContextBudget.Default, ContextBudget.forModel(contextLength = null, maxOutput = null))
    }

    @Test
    fun `a small model gets less, window and memory alike, after its reply and the setup`() {
        val budget = ContextBudget.forModel(contextLength = 12_000, maxOutput = null)

        // (12,000 − 4,096 − 3,000) tokens at three characters each is 14,712, split twelve to eight.
        assertEquals(ContextBudget(window = 8_827, memory = 5_885), budget)
    }

    @Test
    fun `the reply's room is what the player capped it at, or what the model writes up to a reserve`() {
        val capped = ContextBudget.forModel(contextLength = 12_000, maxOutput = 4_096, tunedOutput = 1_000)
        val short = ContextBudget.forModel(contextLength = 12_000, maxOutput = 1_000)
        val long = ContextBudget.forModel(contextLength = 12_000, maxOutput = 32_000)

        assertEquals(capped, short)
        assertEquals(ContextBudget.forModel(contextLength = 12_000, maxOutput = null), long)
        assertTrue(short.window > long.window)
    }

    @Test
    fun `a context too small for any story still keeps the scene at hand`() {
        val budget = ContextBudget.forModel(contextLength = 4_096, maxOutput = null)

        assertEquals(ContextBudget(window = 2_000, memory = 0), budget)
    }
}
