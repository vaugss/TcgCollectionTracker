package app.cardvault.domain.usecase

import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.pricing.PriceBroker
import kotlinx.coroutines.CancellationException

/**
 * Fetches a fresh quote for every card in a collection from the preferred broker.
 * Brokers that don't support the collection's game are skipped. Failures on one card
 * don't stop the rest; the result says how many were priced.
 */
class RefreshPrices(
    private val repository: CollectionRepository,
    private val brokers: List<PriceBroker>,
) {
    data class Result(val priced: Int, val missing: Int, val failed: Int)

    suspend operator fun invoke(collectionId: String, brokerId: String): Result {
        val collection = repository.collection(collectionId)
            ?: throw IllegalArgumentException("Unknown collection $collectionId")
        val broker = brokers.firstOrNull { it.id == brokerId && collection.game in it.supportedGames }
            ?: throw IllegalArgumentException("Broker $brokerId does not price ${collection.game}")

        var priced = 0; var missing = 0; var failed = 0
        for (entry in repository.entries(collectionId)) {
            val owned = entry.owned
            try {
                val quote = broker.quote(entry.card, owned.language, owned.condition, owned.finish)
                if (quote == null) missing++ else { repository.savePrice(owned.id, quote); priced++ }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed++
            }
        }
        return Result(priced, missing, failed)
    }
}
