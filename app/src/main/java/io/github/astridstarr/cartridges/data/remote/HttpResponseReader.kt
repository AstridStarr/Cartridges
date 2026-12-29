// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.astridstarr.cartridges.data.remote

import java.io.ByteArrayOutputStream
import java.io.IOException
import okhttp3.ResponseBody

/**
 * Reads an OkHttp [ResponseBody] as UTF-8 while enforcing a strict upper bound
 * on bytes read, preventing OOM from unexpectedly large upstream responses.
 */
internal fun ResponseBody.readBoundedUtf8(maxBytes: Long): String {
    val declaredLength = contentLength()
    if (declaredLength > maxBytes) {
        throw IOException("HTTP response exceeded maximum supported size ($maxBytes bytes)")
    }
    byteStream().use { input ->
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(DEFAULT_BUFFER_SIZE)
        var totalBytes = 0L
        while (true) {
            val read = input.read(chunk)
            if (read < 0) break
            totalBytes += read
            if (totalBytes > maxBytes) {
                throw IOException("HTTP response exceeded maximum supported size ($maxBytes bytes)")
            }
            buffer.write(chunk, 0, read)
        }
        return buffer.toString(Charsets.UTF_8.name())
    }
}
