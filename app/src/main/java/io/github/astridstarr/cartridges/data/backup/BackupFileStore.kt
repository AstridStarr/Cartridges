// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.backup

import android.content.ContentResolver
import androidx.core.net.toUri
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads and writes backup JSON documents addressed by Storage Access
 * Framework URIs. Implementations accept the URI in string form so view
 * models and tests do not need Android framework types.
 */
interface BackupFileStore {
    suspend fun readText(uri: String): String
    suspend fun writeText(uri: String, content: String)
}

/**
 * [BackupFileStore] backed by Android's [ContentResolver] and SAF document
 * URIs returned from `CreateDocument` / `OpenDocument` contract launchers.
 */
class ContentResolverBackupFileStore(
    private val contentResolver: ContentResolver
) : BackupFileStore {

    override suspend fun readText(uri: String): String = withContext(Dispatchers.IO) {
        val parsed = uri.toUri()
        val stream = contentResolver.openInputStream(parsed)
            ?: throw IOException("Unable to open the selected backup file")
        stream.use { input ->
            val buffer = ByteArrayOutputStream()
            val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
            var totalBytes = 0L
            while (true) {
                val read = input.read(chunk)
                if (read < 0) break
                totalBytes += read
                if (totalBytes > MAX_BACKUP_BYTES) {
                    throw IOException("Backup file exceeds maximum supported size (20 MB)")
                }
                buffer.write(chunk, 0, read)
            }
            buffer.toString(Charsets.UTF_8.name())
        }
    }

    override suspend fun writeText(uri: String, content: String) {
        withContext(Dispatchers.IO) {
            val parsed = uri.toUri()
            val stream = contentResolver.openOutputStream(parsed, "wt")
                ?: throw IOException("Unable to open the selected export destination")
            stream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(content)
            }
        }
    }

    companion object {
        const val MAX_BACKUP_BYTES: Long = 20L * 1024L * 1024L
    }
}
