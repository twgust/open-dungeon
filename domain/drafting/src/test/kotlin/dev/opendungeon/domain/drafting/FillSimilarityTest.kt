package dev.opendungeon.domain.drafting

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class FillSimilarityTest {

    private val similarity = LexicalFillSimilarity()

    private suspend fun kept(candidates: List<String>, offered: List<String> = emptyList()) =
        similarity.distinct(candidates, offered)

    @Test
    fun `rewordings of an offered fill are left out, new ideas kept`() = runTest {
        assertEquals(
            listOf("a lighthouse keeper", "your old driving instructor"),
            kept(
                candidates = listOf(
                    "drunken wizard",
                    "a tipsy wizard",
                    "drunk druid",
                    "a lighthouse keeper",
                    "wizards",
                    "your old driving instructor",
                ),
                offered = listOf("drunk wizard", "a nervous bride"),
            ),
        )
    }

    @Test
    fun `a candidate like one kept before it is left out too`() = runTest {
        assertEquals(
            listOf("a live goose", "a ghost"),
            kept(listOf("a live goose", "a dead goose", "a ghost", "Ghost")),
        )
    }

    @Test
    fun `longer fills are alike only when half the words that matter are shared`() = runTest {
        assertEquals(
            listOf("burying the family dog"),
            kept(listOf("burying the family dog"), offered = listOf("selling the family silver")),
        )
        assertEquals(
            emptyList(),
            kept(listOf("reading their diary"), offered = listOf("reading her diary aloud")),
        )
    }

    @Test
    fun `words that only hold a fill together say nothing about it`() = runTest {
        assertEquals(listOf("the one with the hat"), kept(listOf("the one with the hat"), offered = listOf("the one")))
        assertEquals(emptyList(), kept(listOf("The one "), offered = listOf("the one")))
    }

    @Test
    fun `a word and its longer form are the same idea`() = runTest {
        assertEquals(emptyList(), kept(listOf("a drunkard"), offered = listOf("drunk")))
        assertEquals(listOf("an ex"), kept(listOf("an ex"), offered = listOf("an exorcist")))
    }
}
