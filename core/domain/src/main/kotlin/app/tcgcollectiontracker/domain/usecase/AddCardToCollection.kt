package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.domain.limits.CopyLimits
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.OwnedCard
import app.tcgcollectiontracker.domain.model.StackKey
import java.time.Clock
import java.time.Instant
import java.util.UUID

/**
 * Adds confirmed copies to a collection. A collection holds one entry per kind of copy: copies
 * identical in printing, language, condition and finish are added to the existing entry's
 * quantity, also when they were scanned. That entry keeps its own scan photos; it takes the new
 * copy's only when it has none, and photos that aren't kept go to [discardImage].
 */
class AddCardToCollection(
    private val repository: CollectionRepository,
    private val clock: Clock = Clock.systemUTC(),
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val discardImage: suspend (String) -> Unit = {},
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

    /** Throws [LimitExceededException] (after discarding the request's photos) when the cards don't fit. */
    suspend operator fun invoke(request: Request): OwnedCard = try {
        add(request)
    } catch (e: LimitExceededException) {
        listOfNotNull(request.frontImagePath, request.backImagePath).forEach { discardImage(it) }
        throw e
    }

    private suspend fun add(request: Request): OwnedCard {
        require(request.quantity > 0) { "quantity must be positive" }
        val collection = repository.collection(request.collectionId)
            ?: throw IllegalArgumentException("Unknown collection ${request.collectionId}")
        require(collection.game == request.card.game) {
            "A ${request.card.game} card cannot go into a ${collection.game} collection"
        }
        require(request.finish in request.card.finishes) {
            "${request.card.name} (${request.card.setCode}) has no ${request.finish} printing"
        }

        val limits = CopyLimits(repository)
        val key = StackKey(request.collectionId, request.card.printingId, request.language, request.condition, request.finish)
        repository.findStack(key)?.let { existing ->
            CopyLimits.checkStack(existing.quantity, request.quantity)
            limits.check(request.collectionId, collection.game, request.quantity)
            val takePhotos = existing.frontImagePath == null && existing.backImagePath == null
            val updated = existing.copy(
                quantity = existing.quantity + request.quantity,
                frontImagePath = if (takePhotos) request.frontImagePath else existing.frontImagePath,
                backImagePath = if (takePhotos) request.backImagePath else existing.backImagePath,
            )
            repository.updateCard(updated)
            if (!takePhotos) listOfNotNull(request.frontImagePath, request.backImagePath).forEach { discardImage(it) }
            return updated
        }

        CopyLimits.checkStack(0, request.quantity)
        limits.check(request.collectionId, collection.game, request.quantity)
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
