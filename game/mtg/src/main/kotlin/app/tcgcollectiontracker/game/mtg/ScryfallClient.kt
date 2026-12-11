package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.net.UrlPath
import app.tcgcollectiontracker.domain.card.CardSourceException
import app.tcgcollectiontracker.domain.card.CardSourceRateLimitedException
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * Scryfall API client that keeps to Scryfall's rules (https://scryfall.com/docs/api/rate-limits):
 *
 * - Requests go out one at a time, at least 100 ms apart (10 per second), and those to
 *   /cards/search, /cards/named, /cards/random and /cards/collection at least 500 ms apart
 *   (2 per second). Callers queue; a caller that gives up (a newer search) leaves the queue.
 * - After an HTTP 429 Scryfall limits access for 30 seconds: nothing is sent until then, and the
 *   request is tried once more.
 * - All of these times are stretched by [SCRYFALL_SAFETY_FACTOR] (150 ms, 750 ms, 45 s), to stay
 *   well clear of the limits. A second 429 throws [CardSourceRateLimitedException].
 * - It needs a User-Agent naming the app and an Accept header.
 *
 * Answers (and "not found"s) are kept for 24 hours in [cache], as Scryfall asks: card data and
 * prices change at most daily, and a scan looks up the same names again and again.
 *
 * Card images come from *.scryfall.io, which has no rate limit, and are not loaded through here.
 */
class ScryfallClient(
    engineClient: HttpClient,
    private val userAgent: String,
    private val pacing: Pacing = Pacing.SCRYFALL,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    /** Answers kept for a day (Scryfall updates card data and prices daily); null keeps nothing. */
    private val cache: ScryfallCache? = ScryfallCache(dir = null, nowMillis = nowMillis),
) {
    /** Minimum gaps between requests, and how long Scryfall holds off after a 429. */
    data class Pacing(val anyMillis: Long, val searchMillis: Long, val cooldownMillis: Long) {
        companion object {
            /** Scryfall's limits (10/s overall, 2/s for searches, 30 s after a 429), widened by [SCRYFALL_SAFETY_FACTOR]. */
            val SCRYFALL = Pacing(
                anyMillis = (100 * SCRYFALL_SAFETY_FACTOR).toLong(),
                searchMillis = (500 * SCRYFALL_SAFETY_FACTOR).toLong(),
                cooldownMillis = (30_000 * SCRYFALL_SAFETY_FACTOR).toLong(),
            )
            /** For tests that do not look at timing. */
            val NONE = Pacing(0, 0, 0)
        }
    }

    private val http = engineClient.config {
        defaultRequest {
            url(BASE_URL)
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, ACCEPT)
        }
        expectSuccess = false
    }
    private val gate = Mutex()
    private var lastAny = Long.MIN_VALUE / 2
    private var lastSearch = Long.MIN_VALUE / 2
    private var cooldownUntil = Long.MIN_VALUE / 2

    /** Searches paper printings only: this is a physical collection, so MTGO and Arena-only printings are left out. */
    internal suspend fun search(query: String, page: Int): ScryfallList? = call(
        "cards/search", slow = true,
        params = listOf("q" to paperOnly(query), "unique" to "prints", "order" to "released", "page" to page.toString()),
    )

    internal suspend fun card(id: String): ScryfallCard? = UrlPath.of("cards", id)?.let { call(it) }

    /** Scryfall's forgiving name lookup; null when the name is ambiguous or unknown. */
    internal suspend fun named(fuzzy: String): ScryfallCard? = call("cards/named", slow = true, params = listOf("fuzzy" to fuzzy))

    internal suspend fun cardBySetNumber(set: String, number: String, lang: String?): ScryfallCard? {
        val path = if (lang != null) UrlPath.of("cards", set.lowercase(), number, lang) else UrlPath.of("cards", set.lowercase(), number)
        return path?.let { call(it) }
    }

    private suspend inline fun <reified T> call(
        path: String,
        slow: Boolean = false,
        params: List<Pair<String, String>> = emptyList(),
    ): T? {
        val key = path + params.joinToString("&", prefix = "?") { (k, v) -> "$k=$v" }
        cache?.get(key)?.let { hit -> return hit.body?.let { JSON.decodeFromString<T>(it) } }
        try {
            repeat(2) { attempt ->
                val (status, body) = paced(slow) {
                    val response = http.get(path) { params.forEach { (k, v) -> parameter(k, v) } }
                    val status = response.status
                    if (status == HttpStatusCode.TooManyRequests) {
                        // Scryfall holds off for 30 s; send nothing to it until then.
                        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.times(1000) ?: 0
                        cooldownUntil = nowMillis() + maxOf(pacing.cooldownMillis, retryAfter)
                    }
                    status to if (status == HttpStatusCode.OK) response.bodyAsText() else null
                }
                when (status) {
                    HttpStatusCode.OK -> return JSON.decodeFromString<T>(body!!).also { cache?.put(key, body) }
                    HttpStatusCode.NotFound -> return null.also { cache?.put(key, null) }
                    HttpStatusCode.TooManyRequests ->
                        if (attempt == 1) throw CardSourceRateLimitedException((cooldownUntil - nowMillis()).coerceAtLeast(0))
                    else -> throw CardSourceException("Scryfall answered ${status.value}")
                }
            }
            error("unreachable")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CardSourceException) {
            throw e
        } catch (e: Exception) {
            throw CardSourceException("Could not reach Scryfall: ${e.message}", e)
        }
    }

    /** Runs [request] when Scryfall's pacing allows, one request at a time. */
    private suspend inline fun <T> paced(slow: Boolean, request: () -> T): T = gate.withLock {
        val earliest = maxOf(lastAny + pacing.anyMillis, if (slow) lastSearch + pacing.searchMillis else Long.MIN_VALUE, cooldownUntil)
        val wait = earliest - nowMillis()
        if (wait > 0) delay(wait)
        val now = nowMillis()
        lastAny = now
        if (slow) lastSearch = now
        request()
    }

    companion object {
        /** How far below Scryfall's limits we stay: every gap and the cool-down are this much longer. */
        const val SCRYFALL_SAFETY_FACTOR = 1.5
        /** [query] limited to printings that exist on paper. */
        internal fun paperOnly(query: String) = "(${balanced(query)}) game:paper"

        /**
         * The query with its brackets balanced, so it can't close the bracket around it and
         * escape the "game:paper" filter; unbalanced brackets are dropped.
         */
        internal fun balanced(query: String): String {
            var depth = 0
            for (c in query) {
                if (c == '(') depth++ else if (c == ')' && --depth < 0) break
            }
            return if (depth == 0) query else query.replace("(", "").replace(")", "")
        }
        const val BASE_URL = "https://api.scryfall.com/"
        /** The form Scryfall's docs give for a generic preference. */
        const val ACCEPT = "application/json;q=0.9,*/*;q=0.8"
        internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }
}
