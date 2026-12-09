package app.cardvault.game.mtg

import app.cardvault.domain.card.CardSourceException
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.HttpResponse
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/**
 * Thin Scryfall API client. Scryfall asks for a User-Agent and Accept header and
 * 50-100 ms between requests (https://scryfall.com/docs/api), which [throttle] enforces.
 */
class ScryfallClient(
    engineClient: HttpClient,
    private val userAgent: String,
    private val minIntervalMillis: Long = 100,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    private val http = engineClient.config {
        install(ContentNegotiation) { json(JSON) }
        defaultRequest {
            url(BASE_URL)
            header(HttpHeaders.UserAgent, userAgent)
            header(HttpHeaders.Accept, "application/json")
        }
        expectSuccess = false
    }
    private val gate = Mutex()
    private var lastRequestAt = 0L

    /** Searches paper printings only: this is a physical collection, so MTGO and Arena-only printings are left out. */
    internal suspend fun search(query: String, page: Int): ScryfallList? = call {
        http.get("cards/search") {
            parameter("q", paperOnly(query))
            parameter("unique", "prints")
            parameter("order", "released")
            parameter("page", page)
        }
    }

    internal suspend fun card(id: String): ScryfallCard? = call { http.get("cards/$id") }

    /** Scryfall's forgiving name lookup; null when the name is ambiguous or unknown. */
    internal suspend fun named(fuzzy: String): ScryfallCard? = call<ScryfallCard> {
        http.get("cards/named") { parameter("fuzzy", fuzzy) }
    }

    internal suspend fun cardBySetNumber(set: String, number: String, lang: String?): ScryfallCard? = call {
        val path = buildString {
            append("cards/").append(set.lowercase()).append('/').append(number)
            if (lang != null) append('/').append(lang)
        }
        http.get(path)
    }

    private suspend inline fun <reified T> call(crossinline request: suspend () -> HttpResponse): T? {
        try {
            val response = throttle { request() }
            return when (response.status) {
                HttpStatusCode.OK -> response.body<T>()
                HttpStatusCode.NotFound -> null
                HttpStatusCode.TooManyRequests -> throw CardSourceException("Scryfall rate limit reached, try again shortly")
                else -> throw CardSourceException("Scryfall answered ${response.status.value}")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CardSourceException) {
            throw e
        } catch (e: Exception) {
            throw CardSourceException("Could not reach Scryfall", e)
        }
    }

    private suspend inline fun <T> throttle(block: () -> T): T = gate.withLock {
        val wait = lastRequestAt + minIntervalMillis - nowMillis()
        if (wait > 0) delay(wait)
        lastRequestAt = nowMillis()
        block()
    }

    companion object {
        /** [query] limited to printings that exist on paper. */
        internal fun paperOnly(query: String) = "($query) game:paper"
        const val BASE_URL = "https://api.scryfall.com/"
        internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }
    }
}
