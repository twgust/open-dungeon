package dev.opendungeon.data.story

import dev.opendungeon.core.database.orWhenUnreadable
import dev.opendungeon.core.database.preset.PresetDao
import dev.opendungeon.core.database.preset.PresetEntity
import dev.opendungeon.core.database.roomStorage
import dev.opendungeon.core.model.Outcome
import dev.opendungeon.core.model.StorageError
import dev.opendungeon.domain.story.Preset
import dev.opendungeon.domain.story.PresetId
import dev.opendungeon.domain.story.PresetPart
import dev.opendungeon.domain.story.PresetRepository
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.time.Clock

/** Keeps the player's own presets in the app database. */
@Inject
@ContributesBinding(AppScope::class)
public class DefaultPresetRepository(private val dao: PresetDao, private val clock: Clock) : PresetRepository {

    override fun own(part: PresetPart): Flow<List<Preset>> = dao.of(part.storageName)
        .map { rows -> rows.mapNotNull { it.toPreset(part) } }
        .orWhenUnreadable(emptyList())

    override suspend fun save(preset: Preset): Outcome<Unit, StorageError> {
        require(preset.own) { "Only the player's own presets are stored" }
        return roomStorage {
            val made = dao.get(preset.id.value)?.createdAt ?: clock.now().toEpochMilliseconds()
            dao.upsert(PresetEntity(preset.id.value, preset.part.storageName, preset.name, preset.text, made))
        }
    }

    override suspend fun delete(id: PresetId): Outcome<Unit, StorageError> = roomStorage { dao.delete(id.value) }

    /** A row whose name was blanked outside the app is not a preset the menu can show. */
    private fun PresetEntity.toPreset(part: PresetPart): Preset? =
        Preset.name(name).takeIf(String::isNotEmpty)?.let { Preset(PresetId(id), part, it, text, own = true) }

    private val PresetPart.storageName: String
        get() = when (this) {
            PresetPart.Instructions -> "instructions"
            PresetPart.AuthorsNote -> "author_note"
        }
}
