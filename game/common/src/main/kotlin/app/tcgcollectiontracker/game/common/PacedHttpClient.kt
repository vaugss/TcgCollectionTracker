package app.tcgcollectiontracker.game.common

import app.tcgcollectiontracker.domain.card.CardSourceException
import app.tcgcollectiontracker.domain.card.CardSourceRateLimitedException
import io.ktor.client.HttpClient
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A polite client for a card database's API (Lorcast, TCGdex): requests go out one at a time, at
 * least [Pacing.gapMillis] apart; after an HTTP 429 nothing is sent for [Pacing.cooldownMillis]
 * (or the server's Retry-After) and the request is tried once more, then
 * [CardSourceRateLimitedException]. Answers, "not found"s included, are kept in [cache] (a day), so
 * the same lookup isn't sent twice. [sourceName] names the database in errors.
 */
class PacedHttpClient(
    engineClient: HttpClient,
    baseUrl: String,
    userAgent: String,
    private val sourceName: String,
    private val pacing: Pacing,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val cache: ResponseCache? = ResponseCache(dir = null, nowMillis = nowMillis),
) {
    data class Pacing(val gapMillis: Long, val cooldownMillis: Long) {
        companion object {
            /** For tests that don't look at timing. */
            val NONE = Pacing(0, 0)
        }
    }

    private val http = engineClient.config {
        defaultRequest {
            url(baseUrl)
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, "application/json")
        }
        expectSuccess = false
    }
    private val gate = Mutex()
    private var last = Long.MIN_VALUE / 2
    private var cooldownUntil = Long.MIN_VALUE / 2

    /** The body of GET [path], or null when the database has no such thing (404). */
    suspend fun get(path: String, params: List<Pair<String, String>> = emptyList()): String? =
        call(path + params.joinToString("&", prefix = "?") { (k, v) -> "$k=$v" }) {
            http.get(path) { params.forEach { (k, v) -> parameter(k, v) } }
        }

    /** The body of a POST of JSON [body] to [path] (a GraphQL query), or null on 404. */
    suspend fun postJson(path: String, body: String): String? = call("POST $path $body") {
        http.post(path) { contentType(ContentType.Application.Json); setBody(body) }
    }

    private suspend fun call(key: String, send: suspend () -> HttpResponse): String? {
        cache?.get(key)?.let { return it.body }
        try {
            repeat(2) { attempt ->
                val (status, body) = paced {
                    val response = send()
                    val status = response.status
                    if (status == HttpStatusCode.TooManyRequests) {
                        val retryAfter = response.headers[HttpHeaders.RetryAfter]?.toLongOrNull()?.times(1000) ?: 0
                        cooldownUntil = nowMillis() + maxOf(pacing.cooldownMillis, retryAfter)
                    }
                    status to if (status == HttpStatusCode.OK) response.bodyAsText() else null
                }
                when (status) {
                    HttpStatusCode.OK -> return body!!.also { cache?.put(key, it) }
                    HttpStatusCode.NotFound -> return null.also { cache?.put(key, null) }
                    HttpStatusCode.TooManyRequests ->
                        if (attempt == 1) throw CardSourceRateLimitedException((cooldownUntil - nowMillis()).coerceAtLeast(0))
                    else -> throw CardSourceException("$sourceName answered ${status.value}")
                }
            }
            error("unreachable")
        } catch (e: CancellationException) {
            throw e
        } catch (e: CardSourceException) {
            throw e
        } catch (e: Exception) {
            throw CardSourceException("Could not reach $sourceName: ${e.message}", e)
        }
    }

    private suspend inline fun <T> paced(request: () -> T): T = gate.withLock {
        val wait = maxOf(last + pacing.gapMillis, cooldownUntil) - nowMillis()
        if (wait > 0) delay(wait)
        last = nowMillis()
        request()
    }
}
