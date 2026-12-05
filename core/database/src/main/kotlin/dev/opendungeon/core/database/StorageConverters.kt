package dev.opendungeon.core.database

import androidx.room.TypeConverter
import dev.opendungeon.core.database.model.TuningColumns
import dev.opendungeon.core.database.play.CueColumns
import dev.opendungeon.core.database.play.SceneColumns
import dev.opendungeon.core.database.play.TellingColumns
import dev.opendungeon.core.database.story.CardColumns
import kotlinx.serialization.json.Json

/** Short lists and a tuning are stored as JSON text: they are always read whole and never queried into. */
@Suppress("TooManyFunctions") // A pair of converters per stored shape; splitting them would only scatter the pairs.
internal class StorageConverters {

    @TypeConverter
    fun stringsToJson(values: List<String>): String = json.encodeToString(values)

    @TypeConverter
    fun jsonToStrings(text: String): List<String> = json.decodeFromString(text)

    @TypeConverter
    fun cardToJson(card: CardColumns?): String? = card?.let(json::encodeToString)

    @TypeConverter
    fun jsonToCard(text: String?): CardColumns? = text?.let { json.decodeFromString<CardColumns>(it) }

    @TypeConverter
    fun tellingsToJson(tellings: List<TellingColumns>?): String? = tellings?.let(json::encodeToString)

    @TypeConverter
    fun jsonToTellings(text: String?): List<TellingColumns>? =
        text?.let { json.decodeFromString<List<TellingColumns>>(it) }

    @TypeConverter
    fun cueToJson(cue: CueColumns?): String? = cue?.let(json::encodeToString)

    @TypeConverter
    fun jsonToCue(text: String?): CueColumns? = text?.let { json.decodeFromString<CueColumns>(it) }

    @TypeConverter
    fun sceneToJson(scene: SceneColumns?): String? = scene?.let(json::encodeToString)

    @TypeConverter
    fun jsonToScene(text: String?): SceneColumns? = text?.let { json.decodeFromString<SceneColumns>(it) }

    @TypeConverter
    fun tuningToJson(tuning: TuningColumns): String = json.encodeToString(tuning)

    @TypeConverter
    fun jsonToTuning(text: String): TuningColumns = json.decodeFromString(text)

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
