package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import kotlinx.coroutines.CancellationException

/**
 * Fetches a fresh quote for every card in a collection from every broker that prices its game
 * (for Magic: TCGplayer in USD and Cardmarket in EUR). Failures on one card don't stop the rest;
 * the result counts cards: priced by at least one broker, priced by none, or failed everywhere.
 */
class RefreshPrices(
    private val repository: CollectionRepository,
    private val brokers: List<PriceBroker>,
) {
    data class Result(val priced: Int, val missing: Int, val failed: Int)

    suspend operator fun invoke(collectionId: String): Result {
        val collection = repository.collection(collectionId)
            ?: throw IllegalArgumentException("Unknown collection $collectionId")
        val forGame = brokers.filter { collection.game in it.supportedGames }

        var priced = 0; var missing = 0; var failed = 0
        for (entry in repository.entries(collectionId)) {
            val owned = entry.owned
            var quotes = 0; var errors = 0
            for (broker in forGame) {
                try {
                    val quote = broker.quote(entry.card, owned.language, owned.condition, owned.finish) ?: continue
                    repository.savePrice(owned.id, quote)
                    quotes++
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    errors++
                }
            }
            when {
                quotes > 0 -> priced++
                errors > 0 -> failed++
                else -> missing++
            }
        }
        return Result(priced, missing, failed)
    }
}
