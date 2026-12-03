package dev.opendungeon.data.story

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.opendungeon.core.database.OpenDungeonDatabase
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.PresetPart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant

@RunWith(RobolectricTestRunner::class)
class DefaultPresetRepositoryTest {

    private val database = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        OpenDungeonDatabase::class.java,
    ).allowMainThreadQueries().build()

    private var millis = 0L
    private val clock = object : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(++millis)
    }

    private val repository = DefaultPresetRepository(database.presetDao(), clock)

    private val hush = Preset(PresetId("p1"), PresetPart.Instructions, "Hush", "Write it hushed.", own = true)
    private val brine = Preset(PresetId("p2"), PresetPart.Instructions, "Brine", "Salt in every line.", own = true)
    private val short = Preset(PresetId("p3"), PresetPart.AuthorsNote, "Short", "Short sentences.", own = true)

    @After
    fun close() = database.close()

    @Test
    fun `each part lists its own presets, oldest first, and a resave keeps its place`() = runTest {
        repository.save(hush)
        repository.save(brine)
        repository.save(short)
        repository.save(hush.copy(name = "Hushed", text = "Quieter."))

        assertEquals(
            listOf(hush.copy(name = "Hushed", text = "Quieter."), brine),
            repository.own(PresetPart.Instructions).first(),
        )
        assertEquals(listOf(short), repository.own(PresetPart.AuthorsNote).first())
    }

    @Test
    fun `a deleted preset is gone`() = runTest {
        repository.save(hush)

        assertEquals(Outcome.Success(Unit), repository.delete(hush.id))

        assertEquals(emptyList(), repository.own(PresetPart.Instructions).first())
    }
}
