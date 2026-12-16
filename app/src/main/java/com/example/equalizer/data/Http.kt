package com.example.equalizer.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

internal class HttpStatusException(val status: Int, url: String) : IOException("HTTP $status for $url")

private const val TIMEOUT_MS = 15_000

/** Blocking download of a text of at most [maxBytes]. @throws IOException */
internal fun httpGet(url: String, maxBytes: Int, accept: String? = null): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.connectTimeout = TIMEOUT_MS
    connection.readTimeout = TIMEOUT_MS
    if (accept != null) connection.setRequestProperty("Accept", accept)
    try {
        val status = connection.responseCode
        if (status != HttpURLConnection.HTTP_OK) throw HttpStatusException(status, url)
        return connection.inputStream.use { it.readLimited(maxBytes) }
    } finally {
        connection.disconnect()
    }
}

private fun InputStream.readLimited(maxBytes: Int): String {
    val buffer = ByteArrayOutputStream()
    val chunk = ByteArray(8192)
    while (true) {
        val read = read(chunk)
        if (read < 0) break
        buffer.write(chunk, 0, read)
        if (buffer.size() > maxBytes) throw IOException("Response too large")
    }
    return buffer.toString(Charsets.UTF_8.name())
}
