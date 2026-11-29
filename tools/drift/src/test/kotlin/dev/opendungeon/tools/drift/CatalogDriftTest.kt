package dev.opendungeon.tools.drift

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CatalogDriftTest {

    private fun model(
        id: String = "acme/teller",
        parameters: String = """["temperature", "max_tokens"]""",
        extra: String = "",
        endpoints: String = """["/api/v1/chat/completions"]""",
    ) = """
        {"id": "$id", "name": "Teller", "context_length": 131072, "pricing": {"prompt": "0.000001", "completion": "0"},
         "architecture": {"input_modalities": ["text"], "output_modalities": ["text"]},
         "top_provider": {"context_length": 131072, "max_completion_tokens": 8192},
         "supported_parameters": $parameters, "default_parameters": {}, "endpoints": $endpoints $extra}
        """.trimIndent()

    private fun page(vararg models: String) = """{"data": [${models.joinToString()}], "links": {"next": null}}"""

    @Test
    fun `a catalog that reads the way the app reads it, with fields added, has no drift`() {
        val drift = CatalogDrift.models(page(model(extra = """, "benchmarks": {"new": 1}"""), model(id = "acme/b")))

        assertEquals(emptyList(), drift.findings)
        assertEquals(listOf("2 models, 2 of them for chat"), drift.notes)
    }

    @Test
    fun `a model the app cannot decode is named`() {
        val broken = """{"id": "acme/broken", "name": "Broken", "pricing": {"prompt": 1}, "supported_parameters": 3}"""

        val drift = CatalogDrift.models(page(model(), broken))

        assertTrue(drift.findings.single().startsWith("Model acme/broken no longer decodes"), drift.findings.toString())
    }

    @Test
    fun `a parameter or an effort the app has no name for is drift`() {
        val drift = CatalogDrift.models(
            page(
                model(
                    parameters = """["temperature", "mirostat"]""",
                    extra = """, "reasoning": {"supported_efforts": ["high", "turbo", "none"]}""",
                ),
            ),
        )

        assertEquals(
            listOf(
                "Parameter `mirostat`, listed 1 times, has no ModelParameter.Known entry",
                "Reasoning effort `turbo` is not in ReasoningEffort.All",
            ),
            drift.findings,
        )
    }

    @Test
    fun `fields the app reads that most models stopped sending are drift, and so is a catalog with no chat`() {
        val bare = """{"id": "acme/a", "name": "A", "pricing": {"prompt": "0", "completion": "0"}, """ +
            """"endpoints": ["/api/v1/batches"]}"""

        val drift = CatalogDrift.models(page(bare, bare.replace("acme/a", "acme/b")))

        assertTrue(drift.findings.any { it.startsWith("`top_provider.context_length` is missing from 100%") })
        assertTrue(drift.findings.any { it.startsWith("`supported_parameters` is missing") })
        assertEquals("No model serves /api/v1/chat/completions, so the app would offer none", drift.findings.last())
    }

    @Test
    fun `endpoints are read with the app's DTO and their fields checked`() {
        val fine =
            """
            {"data": {"id": "acme/teller", "endpoints": [{"provider_name": "Acme", "context_length": 8192,
             "max_completion_tokens": 1024, "pricing": {"prompt": "0", "completion": "0"},
             "supported_parameters": ["seed"]}]}}
            """.trimIndent()

        assertEquals(Drift(notes = listOf("1 endpoints for acme/teller")), CatalogDrift.endpoints(fine))
        assertTrue(
            CatalogDrift.endpoints("""{"data": {"endpoints": []}}""").findings.single().contains("no longer decodes"),
        )
    }
}
