package dev.opendungeon.tools.drift

import dev.opendungeon.core.network.AppAttribution
import dev.opendungeon.core.network.OpenRouter
import dev.opendungeon.core.network.OpenRouterJson
import dev.opendungeon.core.network.dto.ModelsPageDto
import dev.opendungeon.core.network.openRouterBaseClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import java.io.File
import java.io.IOException
import kotlin.system.exitProcess

/**
 * Fetches OpenRouter's public catalog and one chat model's endpoints, checks both with [CatalogDrift], prints what it
 * found, adds it to the GitHub job summary when there is one, and exits 1 on drift, 2 when OpenRouter cannot be read.
 */
public suspend fun main() {
    val client = openRouterBaseClient(
        OkHttp.create(),
        AppAttribution(title = "Open Dungeon drift check", siteUrl = null),
    )
        .config { install(HttpTimeout) { requestTimeoutMillis = OpenRouter.RequestTimeout.inWholeMilliseconds } }
    val drift = client.use { http ->
        val models = http.fetch("models") ?: exitProcess(UNREADABLE)
        val chat = runCatching { OpenRouterJson.decodeFromString<ModelsPageDto>(models) }.getOrNull()
            ?.data?.firstOrNull { it.endpoints?.contains(CatalogDrift.CHAT_PATH) == true }
        val endpoints = chat?.let { http.fetch("models/${it.id}/endpoints") ?: exitProcess(UNREADABLE) }
        CatalogDrift.models(models) + (endpoints?.let(CatalogDrift::endpoints) ?: Drift())
    }
    val report = report(drift)
    println(report)
    System.getenv("GITHUB_STEP_SUMMARY")?.let { File(it).appendText(report + "\n") }
    if (drift.findings.isNotEmpty()) exitProcess(DRIFTED)
}

private suspend fun HttpClient.fetch(path: String): String? = try {
    val response = get(OpenRouter.BASE_URL + path)
    if (response.status.isSuccess()) {
        response.bodyAsText()
    } else {
        System.err.println("GET $path answered ${response.status}")
        null
    }
} catch (e: IOException) {
    System.err.println("GET $path failed: ${e.message}")
    null
}

private fun report(drift: Drift): String = buildString {
    appendLine("## OpenRouter schema drift")
    appendLine()
    appendLine(
        if (drift.findings.isEmpty()) "No drift: the catalog reads the way the app reads it." else "Drift found:",
    )
    drift.findings.forEach { appendLine("- $it") }
    if (drift.notes.isNotEmpty()) appendLine()
    drift.notes.forEach { appendLine("- $it") }
}

private const val DRIFTED = 1
private const val UNREADABLE = 2
