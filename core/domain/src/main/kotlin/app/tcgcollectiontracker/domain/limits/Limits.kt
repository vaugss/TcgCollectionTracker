package app.tcgcollectiontracker.domain.limits

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.GameId
import java.text.Normalizer

/**
 * How long a text may be and how many cards fit. The screens stop typing at these lengths, and
 * the use cases check them again, so every way in (typing, scanning, restore, sync) is covered.
 */
object Limits {
    /** Text searched for, and a card name typed or read by the scanner. */
    const val SEARCH = 100
    const val COLLECTION_NAME = 60
    const val PERSON_NAME = 50
    const val EMAIL = 254
    const val PASSWORD_MIN = 8
    const val PASSWORD_MAX = 32
    /**
     * Copies in one entry. Not a product limit (copies of a card are unlimited): only a guard so
     * the number fits where it is stored. Totals over many entries are added up as Long.
     */
    const val MAX_QUANTITY = Int.MAX_VALUE
    /** Entries (different cards) in one collection; copies of the same card count once. */
    const val COLLECTION_ENTRIES = 10_000
    /** Entries of one card game across all its collections. */
    const val GAME_ENTRIES = 200_000
}

/** Adding cards would go over a limit; [room] more still fit (0 when none). */
class LimitExceededException(val limit: Limit, val room: Long) :
    IllegalStateException("${limit.name}: only $room more fit") {
    enum class Limit { QUANTITY, COLLECTION_ENTRIES, GAME_ENTRIES }
}

/** Cleans text before it is used or stored. */
object TextInput {
    /**
     * Unicode NFC, without control, format (zero-width, bidirectional overrides) and private-use
     * characters or unpaired surrogates; runs of white space become one space, trimmed, and at
     * most [max] characters (never cutting a surrogate pair in two).
     */
    fun clean(text: String, max: Int): String {
        val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
        val out = StringBuilder(minOf(normalized.length, max + 1))
        var space = false
        var i = 0
        while (i < normalized.length) {
            val cp = normalized.codePointAt(i)
            i += Character.charCount(cp)
            when {
                Character.isWhitespace(cp) || Character.isSpaceChar(cp) -> space = out.isNotEmpty()
                !allowed(cp) -> Unit
                else -> {
                    if (space) { out.append(' '); space = false }
                    out.appendCodePoint(cp)
                }
            }
        }
        var result = out.toString()
        if (result.length > max) {
            var end = max
            if (Character.isHighSurrogate(result[end - 1])) end--
            result = result.substring(0, end).trimEnd()
        }
        return result
    }

    /** What a text field accepts while typing: [clean] without trimming the end, so spaces can be typed. */
    fun typing(text: String, max: Int): String {
        val trailing = text.isNotEmpty() && text.last().isWhitespace()
        val cleaned = clean(text, max)
        return if (trailing && cleaned.isNotEmpty() && cleaned.length < max) "$cleaned " else cleaned
    }

    private fun allowed(cp: Int): Boolean = when (Character.getType(cp)) {
        Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.PRIVATE_USE.toInt(),
        Character.SURROGATE.toInt(), Character.UNASSIGNED.toInt() -> false
        else -> true
    }
}

/** Checks the entry limits before cards are added. */
class EntryLimits(private val repository: CollectionRepository) {
    /**
     * Throws [LimitExceededException] when a new entry would take the collection past
     * [Limits.COLLECTION_ENTRIES] or its game past [Limits.GAME_ENTRIES]. Copies added to an
     * entry that exists don't need this check.
     */
    suspend fun checkNewEntry(collectionId: String, game: GameId) {
        val inCollection = repository.entriesInCollection(collectionId)
        if (inCollection >= Limits.COLLECTION_ENTRIES) {
            throw LimitExceededException(LimitExceededException.Limit.COLLECTION_ENTRIES, 0)
        }
        val inGame = repository.entriesInGame(game)
        if (inGame >= Limits.GAME_ENTRIES) {
            throw LimitExceededException(LimitExceededException.Limit.GAME_ENTRIES, 0)
        }
    }

    companion object {
        /** Throws when an entry would hold more copies than its number can store ([Limits.MAX_QUANTITY]). */
        fun checkQuantity(current: Int, adding: Int) {
            if (current.toLong() + adding > Limits.MAX_QUANTITY) {
                throw LimitExceededException(LimitExceededException.Limit.QUANTITY, (Limits.MAX_QUANTITY.toLong() - current).coerceAtLeast(0))
            }
        }
    }
}
