package app.cardvault.domain.usecase

import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.model.Lang
import app.cardvault.domain.model.OwnedCard
import app.cardvault.domain.model.StackKey
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Adds confirmed copies to a collection. Copies identical in printing, language, condition and
 * finish are stacked onto the existing entry, unless the new copy carries its own scan images.
 */
class AddCardToCollection(
    private val repository: CollectionRepository,
    private val clock: Clock = Clock.systemUTC(),
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    data class Request(
        val collectionId: String,
        val card: Card,
        val language: Lang,
        val condition: Condition,
        val finish: Finish,
        val quantity: Int = 1,
        val frontImagePath: String? = null,
        val backImagePath: String? = null,
    )

    suspend operator fun invoke(request: Request): OwnedCard {
        require(request.quantity > 0) { "quantity must be positive" }
        val collection = repository.collection(request.collectionId)
            ?: throw IllegalArgumentException("Unknown collection ${request.collectionId}")
        require(collection.game == request.card.game) {
            "A ${request.card.game} card cannot go into a ${collection.game} collection"
        }
        require(request.finish in request.card.finishes) {
            "${request.card.name} (${request.card.setCode}) has no ${request.finish} printing"
        }

        val hasScans = request.frontImagePath != null || request.backImagePath != null
        if (!hasScans) {
            val key = StackKey(request.collectionId, request.card.printingId, request.language, request.condition, request.finish)
            repository.findStack(key)?.let { existing ->
                val updated = existing.copy(quantity = existing.quantity + request.quantity)
                repository.updateCard(updated)
                return updated
            }
        }

        val owned = OwnedCard(
            id = newId(),
            collectionId = request.collectionId,
            printingId = request.card.printingId,
            language = request.language,
            condition = request.condition,
            finish = request.finish,
            quantity = request.quantity,
            frontImagePath = request.frontImagePath,
            backImagePath = request.backImagePath,
            addedAt = Instant.now(clock),
        )
        repository.addCard(owned, request.card)
        return owned
    }
}
