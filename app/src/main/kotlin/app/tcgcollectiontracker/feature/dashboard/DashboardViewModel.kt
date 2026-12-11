package app.tcgcollectiontracker.feature.dashboard

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.Routes
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import app.tcgcollectiontracker.domain.pricing.PricePreferences
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.CollectionStats
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * Figures for one collection (route with a collection id) or for every collection of a game
 * (route with a game), kept up to date as cards and prices change.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val brokers: List<@JvmSuppressWildcards PriceBroker>,
    private val pricePreferences: PricePreferences,
    private val images: ImageStore,
) : ViewModel() {
    private val collectionId: String? = savedState[Routes.ARG_COLLECTION_ID]
    private val gameArg: GameId? = savedState.get<String>(Routes.ARG_GAME)?.let { g -> GameId.entries.firstOrNull { it.name == g } }

    data class UiState(
        /** The collection's name, or the game's for a game dashboard. */
        val title: String = "",
        val wholeGame: Boolean = false,
        val game: GameId? = null,
        val stats: CollectionStats.Stats? = null,
    )

    private data class Source(val title: String, val game: GameId?, val entries: List<CollectionEntry>)

    private val source: Flow<Source> = if (collectionId != null) {
        flow { emit(repository.collection(collectionId)) }.flatMapLatest { c ->
            if (c == null) flowOf(Source("", null, emptyList()))
            else repository.observeEntries(c.id).map { Source(c.name, c.game, it) }
        }
    } else {
        val game = gameArg
        repository.observeCollections().map { all -> all.filter { it.game == game } }.flatMapLatest { cols ->
            if (cols.isEmpty()) flowOf(emptyList())
            else combine(cols.map { repository.observeEntries(it.id) }) { lists -> lists.flatMap { it } }
        }.map { Source(game?.let(::gameName).orEmpty(), game, it) }
    }

    val state: StateFlow<UiState> = combine(source, pricePreferences.currency) { s, preferred ->
        // A game priced in one currency only (Lorcana: dollars) is shown in it whatever the preference.
        val currency = currenciesOf(s.game).let { if (it.isEmpty() || preferred in it) preferred else it.first() }
        UiState(s.title, collectionId == null, s.game, CollectionStats.of(s.entries, currency, traits(s.game)))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    private fun traits(game: GameId?): GameTraits = game?.takeIf(games::isSupported)?.let { games[it].traits } ?: GameTraits.NONE

    fun gameName(game: GameId) = if (games.isSupported(game)) games[game].displayName else game.name

    /** Currencies the game has prices in, to choose from; empty for a game with no prices. */
    val currencies: List<String> get() = currenciesOf(state.value.game)

    private fun currenciesOf(game: GameId?): List<String> =
        game?.let { g -> brokers.filter { g in it.supportedGames }.map { it.currency }.distinct() }.orEmpty()

    fun setCurrency(currency: String) {
        viewModelScope.launch { pricePreferences.setCurrency(currency) }
    }

    /** Image for a {symbol} of the game (Magic's mana), or null. */
    fun symbolUrl(token: String): String? = state.value.game?.takeIf(games::isSupported)?.let { games[it].symbolImageUrl(token) }

    fun thumbnail(entry: CollectionEntry): Any? =
        entry.owned.frontImagePath?.let { File(images.absolutePath(it)) } ?: entry.card.images.small
}
