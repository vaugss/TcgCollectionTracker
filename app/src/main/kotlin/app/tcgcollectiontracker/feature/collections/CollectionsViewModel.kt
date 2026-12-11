package app.tcgcollectiontracker.feature.collections

import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.usecase.DeleteCollection
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.CardCollection
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.sync.SyncEngine
import app.tcgcollectiontracker.domain.export.ExportFormat
import app.tcgcollectiontracker.domain.export.Exporter
import app.tcgcollectiontracker.feature.exportTo
import java.io.OutputStream
import app.tcgcollectiontracker.domain.sync.SyncStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class CollectionsViewModel @Inject constructor(
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val deleteCollection: DeleteCollection,
    sync: SyncEngine,
    private val exporters: List<@JvmSuppressWildcards Exporter>,
) : ViewModel() {
    /** Shown as a small cloud next to the account icon while signed in. */
    val syncStatus: StateFlow<SyncStatus> = sync.status

    /** A collection waiting for the user to confirm its deletion, with how many cards it holds. */
    data class PendingDelete(val collection: CardCollection, val cardCount: Long)

    private val _pendingDelete = MutableStateFlow<PendingDelete?>(null)
    val pendingDelete: StateFlow<PendingDelete?> = _pendingDelete


    /** Collections grouped by game, in game order. Null while loading. */
    val groups: StateFlow<Map<GameId, List<CardCollection>>?> = repository.observeCollections()
        .map { list -> list.groupBy { it.game }.toSortedMap(compareBy { it.ordinal }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun isSupported(game: GameId) = games.isSupported(game)
    fun gameName(game: GameId): String =
        if (games.isSupported(game)) games[game].displayName else DISPLAY_NAMES.getValue(game)

    fun create(name: String, game: GameId) {
        val clean = TextInput.clean(name, Limits.COLLECTION_NAME)
        if (clean.isBlank() || !games.isSupported(game)) return
        viewModelScope.launch { repository.createCollection(clean, game) }
    }

    /** Asks to delete [collection]; [confirmDelete] does it. */
    fun askDelete(collection: CardCollection) {
        viewModelScope.launch {
            _pendingDelete.value = PendingDelete(collection, repository.entries(collection.id).sumOf { it.owned.quantity.toLong() })
        }
    }

    fun cancelDelete() { _pendingDelete.value = null }

    /** Writes every collection as [format] to [out] (a file the user picked); reports whether it worked. */
    fun exportAll(format: ExportFormat, out: () -> OutputStream?, onDone: (Boolean) -> Unit) {
        val ids = groups.value.orEmpty().values.flatten().map { it.id }
        viewModelScope.launch { onDone(ids.isNotEmpty() && exporters.exportTo(format, ids, out)) }
    }

    fun confirmDelete() {
        val pending = _pendingDelete.value ?: return
        _pendingDelete.value = null
        viewModelScope.launch { deleteCollection(pending.collection.id) }
    }

    private companion object {
        val DISPLAY_NAMES = mapOf(
            GameId.MTG to "Magic: The Gathering",
            GameId.POKEMON to "Pokémon TCG",
            GameId.FAB to "Flesh and Blood",
            GameId.LORCANA to "Disney Lorcana",
        )
    }
}
