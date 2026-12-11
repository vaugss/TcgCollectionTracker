package app.tcgcollectiontracker.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.tcgcollectiontracker.domain.collection.SortPreferences
import app.tcgcollectiontracker.domain.usecase.CardSort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Keeps each collection's sort order on this device, in the app's settings file. */
class DataStoreSortPreferences(private val context: Context) : SortPreferences {
    private fun key(collectionId: String) = stringPreferencesKey("sort_$collectionId")

    override fun sort(collectionId: String): Flow<CardSort?> =
        context.settings.data.map { CardSort.decode(it[key(collectionId)]) }

    override suspend fun setSort(collectionId: String, sort: CardSort) {
        context.settings.edit { it[key(collectionId)] = sort.encode() }
    }
}
