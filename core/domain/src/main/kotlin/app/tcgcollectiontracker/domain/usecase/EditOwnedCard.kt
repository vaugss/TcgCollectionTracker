package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.limits.CopyLimits
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.OwnedCard

/**
 * Changes a card already in a collection: its details, its quantity, or the printing itself when
 * the wrong card was picked. If the edited copy becomes identical to another stack (and neither
 * has scan images), the two are merged.
 */
class EditOwnedCard(private val repository: CollectionRepository) {
    data class Request(
        val ownedId: String,
        val language: Lang,
        val condition: Condition,
        val finish: Finish,
        val quantity: Int,
        /** The printing to switch to, or null to keep the current one. */
        val newPrinting: Card? = null,
    )

    /** Returns the stack that now holds the copies (another stack when they were merged). */
    suspend operator fun invoke(request: Request): OwnedCard {
        require(request.quantity > 0) { "quantity must be positive" }
        val current = repository.entry(request.ownedId)
            ?: throw IllegalArgumentException("Unknown card ${request.ownedId}")
        val collection = repository.collection(current.owned.collectionId)
            ?: throw IllegalArgumentException("Unknown collection ${current.owned.collectionId}")

        CopyLimits.checkStack(0, request.quantity)
        CopyLimits(repository).check(collection.id, collection.game, request.quantity - current.owned.quantity)

        val card = request.newPrinting ?: current.card
        require(card.game == collection.game) {
            "A ${card.game} card cannot go into a ${collection.game} collection"
        }
        val printingChanged = card.printingId != current.card.printingId
        val finish = when {
            request.finish in card.finishes -> request.finish
            // The new printing may not exist in the old finish: take its first one instead.
            printingChanged -> card.finishes.minBy { it.ordinal }
            else -> throw IllegalArgumentException("${card.name} (${card.setCode}) has no ${request.finish} printing")
        }

        val edited = current.owned.copy(
            printingId = card.printingId,
            language = request.language,
            condition = request.condition,
            finish = finish,
            quantity = request.quantity,
        )

        val hasScans = edited.frontImagePath != null || edited.backImagePath != null
        val other = if (hasScans) null else repository.findStack(edited.stackKey)?.takeIf { it.id != edited.id }
        if (other != null) {
            CopyLimits.checkStack(other.quantity, edited.quantity)
            val merged = other.copy(quantity = other.quantity + edited.quantity)
            repository.updateCard(merged)
            repository.removeCard(edited.id)
            return merged
        }

        if (printingChanged) repository.replacePrinting(edited.id, card)
        repository.updateCard(edited)
        return edited
    }
}
