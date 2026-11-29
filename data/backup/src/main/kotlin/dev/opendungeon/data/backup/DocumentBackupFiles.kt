package dev.opendungeon.data.backup

import android.content.Context
import android.net.Uri
import dev.opendungeon.domain.backup.BackupFiles
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Backups in documents the player picked with the system's document picker, named by their content URI. The app
 * holds no storage permission: the picker grants it the one document it chose. Writing truncates the document, so a
 * shorter backup never keeps the tail of a longer one.
 */
@Inject
@ContributesBinding(AppScope::class)
public class DocumentBackupFiles(private val context: Context) : BackupFiles {

    override suspend fun write(location: String, text: String): Result<Unit> = io {
        val stream = context.contentResolver.openOutputStream(Uri.parse(location), "wt")
            ?: throw IOException("No document at $location")
        stream.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
    }

    override suspend fun read(location: String): Result<String> = io {
        val stream = context.contentResolver.openInputStream(Uri.parse(location))
            ?: throw IOException("No document at $location")
        stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** Runs [block] off the main thread; what the provider throws, for a missing or revoked file, fails it. */
    private suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) {
        try {
            Result.success(block())
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            Result.failure(e)
        }
    }
}
