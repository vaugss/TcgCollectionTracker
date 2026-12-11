package app.tcgcollectiontracker.domain.net

/**
 * Values put into a URL path (set codes, collector numbers, card ids) can come from the scanner,
 * a backup or the cloud. Each is percent-encoded as one path segment, so it can't add segments
 * ("../"), a query ("?") or a fragment ("#") to the address.
 */
object UrlPath {
    private const val UNRESERVED = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

    /** [value] as one encoded path segment; null when it is empty, too long, "." or "..". */
    fun segment(value: String, maxLength: Int = 128): String? {
        val v = value.trim()
        if (v.isEmpty() || v.length > maxLength || v == "." || v == "..") return null
        val out = StringBuilder()
        for (b in v.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in UNRESERVED) out.append(c) else out.append('%').append("%02X".format(b.toInt() and 0xFF))
        }
        return out.toString()
    }

    /** [prefix] followed by each value as an encoded segment, joined by '/'; null when one is unusable. */
    fun of(prefix: String, vararg values: String): String? {
        val parts = values.map { segment(it) ?: return null }
        return (listOf(prefix.trimEnd('/')) + parts).joinToString("/")
    }
}
