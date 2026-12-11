package app.tcgcollectiontracker.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Typed text must never become SQL. Every query is a Room `@Query` with bound parameters and the
 * migrations are fixed SQL; this fails the build if a raw query or SQL built from strings appears.
 */
class NoDynamicSqlTest {
    private val sources = File("src/main").walkTopDown().filter { it.extension == "kt" }.toList()

    @Test fun `no raw or string-built SQL in the data layer`() {
        assertTrue("found no sources; run from the module folder", sources.isNotEmpty())
        val banned = listOf(
            Regex("""@RawQuery"""),
            Regex("""SimpleSQLiteQuery"""),
            Regex("""\brawQuery\s*\("""),
            // execSQL or query with a string template or concatenation in it.
            Regex("""\b(execSQL|query)\s*\(\s*"[^"]*\$"""),
            Regex("""\b(execSQL|query)\s*\(\s*"[^"]*"\s*\+"""),
        )
        val found = sources.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                if (banned.any { it.containsMatchIn(line) }) "${f.name}:${i + 1}: ${line.trim()}" else null
            }
        }
        assertEquals("Dynamic SQL found", emptyList<String>(), found)
    }
}
