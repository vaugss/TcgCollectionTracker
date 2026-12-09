package app.cardvault.feature.collections

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.game.CardGameRegistry
import app.cardvault.domain.model.CardCollection
import app.cardvault.domain.model.GameId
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
) : ViewModel() {

    /** Collections grouped by game, in game order. Null while loading. */
    val groups: StateFlow<Map<GameId, List<CardCollection>>?> = repository.observeCollections()
        .map { list -> list.groupBy { it.game }.toSortedMap(compareBy { it.ordinal }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun isSupported(game: GameId) = games.isSupported(game)
    fun gameName(game: GameId): String =
        if (games.isSupported(game)) games[game].displayName else DISPLAY_NAMES.getValue(game)

    fun create(name: String, game: GameId) {
        if (name.isBlank() || !games.isSupported(game)) return
        viewModelScope.launch { repository.createCollection(name, game) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repository.deleteCollection(id) }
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
