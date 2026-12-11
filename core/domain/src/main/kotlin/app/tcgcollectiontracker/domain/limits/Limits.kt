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
    /** Copies in one stack (one kind of copy). */
    const val STACK_QUANTITY = 9_999
    /** Copies in one collection (all its stacks). */
    const val COLLECTION_COPIES = 10_000
    /** Copies of one card game across all its collections. */
    const val GAME_COPIES = 200_000
}

/** Adding cards would go over a limit; [room] copies still fit (0 when none). */
class LimitExceededException(val limit: Limit, val room: Int) :
    IllegalStateException("${limit.name}: only $room more copies fit") {
    enum class Limit { STACK_QUANTITY, COLLECTION_COPIES, GAME_COPIES }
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

/** Checks the copy limits before cards are added. */
class CopyLimits(private val repository: CollectionRepository) {
    /**
     * Throws [LimitExceededException] when [adding] more copies would take the collection past
     * [Limits.COLLECTION_COPIES] or its game past [Limits.GAME_COPIES]. Removing (negative) always fits.
     */
    suspend fun check(collectionId: String, game: GameId, adding: Int) {
        if (adding <= 0) return
        val inCollection = repository.copiesInCollection(collectionId)
        if (inCollection + adding > Limits.COLLECTION_COPIES) {
            throw LimitExceededException(LimitExceededException.Limit.COLLECTION_COPIES, (Limits.COLLECTION_COPIES - inCollection).coerceAtLeast(0))
        }
        val inGame = repository.copiesInGame(game)
        if (inGame + adding > Limits.GAME_COPIES) {
            throw LimitExceededException(LimitExceededException.Limit.GAME_COPIES, (Limits.GAME_COPIES - inGame).coerceAtLeast(0))
        }
    }

    companion object {
        /** Throws when a stack would hold more than [Limits.STACK_QUANTITY] copies. */
        fun checkStack(current: Int, adding: Int) {
            if (current + adding > Limits.STACK_QUANTITY) {
                throw LimitExceededException(LimitExceededException.Limit.STACK_QUANTITY, (Limits.STACK_QUANTITY - current).coerceAtLeast(0))
            }
        }
    }
}
