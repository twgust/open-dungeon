package dev.opendungeon.data.models

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.database.OpenDungeonDatabase
import dev.opendungeon.core.model.DataError
import dev.opendungeon.core.model.ModelCategory
import dev.opendungeon.core.model.ModelId
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.openrouter.Catalog
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
class DefaultStorytellingModelsTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        OpenDungeonDatabase::class.java,
    ).allowMainThreadQueries().build()

    private val remote = FakeRemoteCatalog(categories = { Outcome.Success(emptyList()) })
    private val clock = FixedClock(Instant.parse("2026-12-05T10:00:00Z"))
    private val storytelling = DefaultStorytellingModels(database.rankingDao(), remote)

    @After
    fun close() = database.close()

    private fun catalog(vararg ids: String) = Catalog(ids.map { aiModel(it) }, clock.now)

    private suspend fun among(catalog: Catalog) = storytelling.among(catalog).map(ModelId::value).toSet()

    @Test
    fun `takes the named families and leaves the rest of the catalog out`() = runTest {
        val ids = among(
            catalog(
                "anthropic/claude-sonnet-5.5",
                "anthropic/claude-haiku-5.5",
                "anthropic/claude-opus-5.5",
                "deepseek/deepseek-v4-flash",
                "z-ai/glm-5.3",
                "tencent/hy4-flash",
                "minimax/minimax-m4",
                "google/gemini-3.8-flash",
                "google/gemma-4-31b-it",
                "moonshotai/kimi-k3",
                "openai/gpt-6",
            ),
        )

        assertEquals(
            setOf(
                "anthropic/claude-sonnet-5.5",
                "anthropic/claude-haiku-5.5",
                "deepseek/deepseek-v4-flash",
                "z-ai/glm-5.3",
                "tencent/hy4-flash",
                "minimax/minimax-m4",
                "google/gemini-3.8-flash",
                "moonshotai/kimi-k3",
            ),
            ids,
        )
    }

    @Test
    fun `leaves out family members made for something else than stories`() = runTest {
        val painter = aiModel("google/gemini-3.1-flash-image").copy(outputModalities = setOf("image", "text"))
        val stored = catalog(
            "tencent/hy-mt2-7b",
            "z-ai/glm-5.3-flashx-legal",
            "google/gemini-3.1-pro-preview-customtools",
            "moonshotai/kimi-k2.7-code",
        )

        assertEquals(emptySet(), among(stored.copy(models = stored.models + painter)))
    }

    @Test
    fun `adds OpenRouter's most used roleplay models that the key can use`() = runTest {
        remote.categories = { Outcome.Success(listOf(ModelId("xiaomi/mimo-v2.6-pro"), ModelId("a/not-for-this-key"))) }

        assertEquals(setOf("xiaomi/mimo-v2.6-pro"), among(catalog("xiaomi/mimo-v2.6-pro", "openai/gpt-6")))
        assertEquals(listOf(ModelCategory.Roleplay), remote.requestedCategories)
    }

    @Test
    fun `asks OpenRouter once and keeps its answer until the catalog is fetched again`() = runTest {
        remote.categories = { Outcome.Success(listOf(ModelId("xiaomi/mimo-v2.6-pro"))) }
        val stored = catalog("xiaomi/mimo-v2.6-pro")

        among(stored)
        assertEquals(setOf("xiaomi/mimo-v2.6-pro"), among(stored))

        assertEquals(1, remote.requestedCategories.size)
        database.catalogDao().clearCatalog()
        among(stored)
        assertEquals(2, remote.requestedCategories.size)
    }

    @Test
    fun `without OpenRouter the families still stand, and the next call asks again`() = runTest {
        remote.categories = { Outcome.Failure(DataError.Network) }
        val stored = catalog("deepseek/deepseek-v4-flash", "xiaomi/mimo-v2.6-pro")

        assertEquals(setOf("deepseek/deepseek-v4-flash"), among(stored))

        remote.categories = { Outcome.Success(listOf(ModelId("xiaomi/mimo-v2.6-pro"))) }
        assertEquals(setOf("deepseek/deepseek-v4-flash", "xiaomi/mimo-v2.6-pro"), among(stored))
    }
}
