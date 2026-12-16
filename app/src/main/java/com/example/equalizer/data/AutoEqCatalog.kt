package com.example.equalizer.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Headphone corrections of the AutoEQ project (github.com/jaakkopasanen/AutoEq, MIT license),
 * downloaded on demand. The list of headphones is cached and refreshed weekly; nothing else is
 * sent or stored. Blocking; call from a background thread.
 */
class AutoEqCatalog(context: Context) {
    data class Entry(
        val name: String,
        /** URL-encoded path below the results folder, e.g. "oratory1990/over-ear/Sennheiser%20HD%20600". */
        val path: String,
        /** Who measured it, possibly with the measurement rig. */
        val source: String,
    ) {
        val displayName get() = "$name ($source)"
    }

    private val cache = File(context.cacheDir, "autoeq-index.md")

    /** @throws IOException if there is no cached list and the download fails. */
    fun entries(): List<Entry> {
        val fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < MAX_AGE_MS
        if (!fresh) {
            try {
                val text = httpGet("$BASE_URL/INDEX.md", MAX_INDEX_BYTES)
                if (parseIndex(text).isNotEmpty()) cache.writeText(text)
            } catch (e: IOException) {
                // An outdated list is better than none.
                if (!cache.exists()) throw e
            }
        }
        return parseIndex(cache.readText())
    }

    /** The ParametricEQ.txt of [entry]. @throws IOException */
    fun download(entry: Entry): String {
        val folder = entry.path.substringAfterLast('/')
        return httpGet("$BASE_URL/${entry.path}/$folder%20ParametricEQ.txt", MAX_PROFILE_BYTES)
    }

    companion object {
        private const val BASE_URL = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results"
        private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000
        private const val MAX_INDEX_BYTES = 8 * 1024 * 1024
        private const val MAX_PROFILE_BYTES = 64 * 1024
        private const val MAX_RESULTS = 100

        // - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
        private val LINE = Regex("""^- \[(.+)]\(\./(.+)\) by (.+)$""")

        internal fun parseIndex(text: String): List<Entry> = text.lineSequence()
            .mapNotNull { line -> LINE.matchEntire(line.trim()) }
            .map { match -> Entry(match.groupValues[1], match.groupValues[2], match.groupValues[3]) }
            .filter { entry -> !entry.path.contains("..") && entry.path.all { it > ' ' } }
            .toList()

        /**
         * Entries whose name contains every word of [query], or the query without spaces, so that
         * "hd600" finds "HD 600". Better matches come first, and among equal names the
         * measurements by oratory1990, which are the most accurate.
         */
        internal fun search(entries: List<Entry>, query: String): List<Entry> {
            val normalizedQuery = normalize(query)
            val words = normalizedQuery.split(' ').filter(String::isNotEmpty)
            if (words.isEmpty()) return emptyList()
            val compactQuery = normalizedQuery.replace(" ", "")
            return entries
                .mapNotNull { entry ->
                    val name = normalize(entry.name)
                    rank(name, normalizedQuery, words, compactQuery)?.let { Triple(entry, name, it) }
                }
                .sortedWith(
                    compareBy(
                        { it.third },
                        { it.second },
                        { !it.first.source.startsWith("oratory1990") },
                        { it.first.source },
                    ),
                )
                .take(MAX_RESULTS)
                .map { it.first }
        }

        /** Lower is better; null if [name] does not match. */
        private fun rank(name: String, query: String, words: List<String>, compactQuery: String): Int? {
            if (name.startsWith(query)) return 0
            if (words.all { it in name }) return 1
            // Positions in the name without spaces where a word begins.
            val wordStarts = HashSet<Int>()
            var position = 0
            name.split(' ').forEach { word ->
                wordStarts += position
                position += word.length
            }
            val compactName = name.replace(" ", "")
            var index = compactName.indexOf(compactQuery)
            if (index < 0) return null
            while (index >= 0) {
                if (index in wordStarts) return 2
                index = compactName.indexOf(compactQuery, index + 1)
            }
            return 3
        }

        private fun normalize(text: String) = text.lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .split(' ').filter(String::isNotEmpty).joinToString(" ")
    }
}
