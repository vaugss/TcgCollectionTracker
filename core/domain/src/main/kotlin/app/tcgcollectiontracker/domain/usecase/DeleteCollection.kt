package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.storage.ImageStore
import kotlin.coroutines.cancellation.CancellationException

/**
 * Deletes a collection with all its cards, and the scan photos stored for them, so no image files
 * are left behind. Returns how many cards (copies) were removed.
 */
class DeleteCollection(private val repository: CollectionRepository, private val images: ImageStore) {
    suspend operator fun invoke(collectionId: String): Long {
        val entries = repository.entries(collectionId)
        val photos = entries.flatMap { listOfNotNull(it.owned.frontImagePath, it.owned.backImagePath) }.distinct()
        repository.deleteCollection(collectionId)
        for (path in photos) {
            // A photo that cannot be removed only wastes space: carry on with the rest.
            try { images.delete(path) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        return entries.sumOf { it.owned.quantity.toLong() }
    }
}
