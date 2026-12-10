package app.tcgcollectiontracker.domain.usecase

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.storage.ImageStore
import kotlinx.coroutines.CancellationException

/**
 * Makes sure a collection has one entry per kind of copy (same printing, language, condition and
 * finish), run after each scanning session. Older versions kept every scanned copy apart, so a
 * collection can still hold several. They are folded into the oldest one, quantities added up;
 * it keeps its scan photos, or takes the first other entry's when it has none. Photos that are
 * no longer used are deleted. Returns how many entries were folded away.
 */
class MergeDuplicateCopies(
    private val repository: CollectionRepository,
    private val images: ImageStore,
) {
    suspend operator fun invoke(collectionId: String): Int {
        var merged = 0
        val groups = repository.entries(collectionId).map { it.owned }.groupBy { it.stackKey }.values
        for (group in groups.filter { it.size > 1 }) {
            // Oldest first, then by id: two phones folding the same copies keep the same one.
            val sorted = group.sortedWith(compareBy({ it.addedAt }, { it.id }))
            var keep = sorted.first()
            val unused = mutableListOf<String>()
            for (other in sorted.drop(1)) {
                val takePhotos = keep.frontImagePath == null && keep.backImagePath == null
                keep = keep.copy(
                    quantity = keep.quantity + other.quantity,
                    frontImagePath = if (takePhotos) other.frontImagePath else keep.frontImagePath,
                    backImagePath = if (takePhotos) other.backImagePath else keep.backImagePath,
                )
                if (!takePhotos) unused += listOfNotNull(other.frontImagePath, other.backImagePath)
            }
            repository.updateCard(keep)
            sorted.drop(1).forEach { repository.removeCard(it.id) }
            merged += sorted.size - 1
            for (path in unused) {
                try { images.delete(path) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
            }
        }
        return merged
    }
}
