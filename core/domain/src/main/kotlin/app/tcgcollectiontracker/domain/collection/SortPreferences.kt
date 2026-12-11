package app.tcgcollectiontracker.domain.collection

import app.tcgcollectiontracker.domain.usecase.CardSort
import kotlinx.coroutines.flow.Flow

/** The order each collection's card list was last shown in. */
interface SortPreferences {
    /** The saved order, or null before one is picked. */
    fun sort(collectionId: String): Flow<CardSort?>
    suspend fun setSort(collectionId: String, sort: CardSort)
}
