package app.tcgcollectiontracker.game.common

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * A card database's answers by request (path and query), kept for [ttlMillis] (a day: Scryfall and
 * Lorcast ask apps to cache at least that long, and prices change daily): the most recent [memoryEntries] in
 * memory and, with a [dir], all of them on disk so they survive the app being closed.
 */
class ResponseCache(
    private val dir: File?,
    private val ttlMillis: Long = DAY_MILLIS,
    private val memoryEntries: Int = 200,
    private val diskEntries: Int = 3000,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    /** A kept answer; a null [body] is a "not found". */
    class Hit(val body: String?)

    private class Entry(val at: Long, val body: String?)

    private val lock = Mutex()
    private val memory = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>) = size > memoryEntries
    }

    suspend fun get(key: String): Hit? {
        val now = nowMillis()
        lock.withLock { memory[key] }?.let { e -> return if (now - e.at < ttlMillis) Hit(e.body) else null }
        val file = file(key) ?: return null
        val entry = withContext(Dispatchers.IO) { runCatching { read(file) }.getOrNull() } ?: return null
        if (now - entry.at >= ttlMillis) return null
        lock.withLock { memory[key] = entry }
        return Hit(entry.body)
    }

    suspend fun put(key: String, body: String?) {
        val entry = Entry(nowMillis(), body)
        lock.withLock { memory[key] = entry }
        val file = file(key) ?: return
        withContext(Dispatchers.IO) {
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(buildString { append(entry.at).append('\n'); if (body != null) append(body) else append(NOT_FOUND) })
                prune()
            }
        }
    }

    private fun read(file: File): Entry? {
        if (!file.exists()) return null
        val text = file.readText()
        val nl = text.indexOf('\n').takeIf { it > 0 } ?: return null
        val body = text.substring(nl + 1)
        return Entry(text.substring(0, nl).toLong(), body.takeIf { it != NOT_FOUND })
    }

    /** Drops expired files, and the oldest ones beyond [diskEntries]. */
    private fun prune() {
        val files = dir?.listFiles()?.takeIf { it.size > diskEntries } ?: return
        val now = nowMillis()
        files.sortedBy { it.lastModified() }.forEachIndexed { i, f ->
            if (i < files.size - diskEntries || now - f.lastModified() >= ttlMillis) f.delete()
        }
    }

    private fun file(key: String): File? = dir?.let { File(it, digest(key) + ".json") }

    private fun digest(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val DAY_MILLIS = 24L * 60 * 60 * 1000
        private const val NOT_FOUND = "\u0000not-found"
    }
}
