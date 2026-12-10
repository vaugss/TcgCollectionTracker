package app.tcgcollectiontracker.feature.collection

import app.tcgcollectiontracker.domain.pricing.PricePreferences
import android.util.Log
import app.tcgcollectiontracker.domain.export.ExportFormat
import app.tcgcollectiontracker.domain.export.Exporter
import app.tcgcollectiontracker.feature.exportTo
import app.tcgcollectiontracker.domain.usecase.DeleteCollection
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.Routes
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.game.SymbolBadge
import app.tcgcollectiontracker.domain.game.WebLink
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.CardCollection
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.pricing.PriceBroker
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.CollectionValue
import app.tcgcollectiontracker.domain.usecase.EditOwnedCard
import app.tcgcollectiontracker.domain.usecase.RefreshPrices
import app.tcgcollectiontracker.ui.components.format
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

@HiltViewModel
class CollectionViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val brokers: List<@JvmSuppressWildcards PriceBroker>,
    private val refreshPrices: RefreshPrices,
    private val images: ImageStore,
    private val editCard: EditOwnedCard,
    private val deleteCollection: DeleteCollection,
    private val exporters: List<@JvmSuppressWildcards Exporter>,
    private val pricePreferences: PricePreferences,
) : ViewModel() {
    private val collectionId: String = checkNotNull(savedState[Routes.ARG_COLLECTION_ID])

    data class UiState(
        val collection: CardCollection? = null,
        val entries: List<CollectionEntry>? = null,
        val summary: CollectionValue.Summary? = null,
        val refreshing: Boolean = false,
        val lastRefreshCount: Int? = null,
        /** The currency the list and the total are in. */
        val currency: String = "USD",
    )

    private val collection = flow { emit(repository.collection(collectionId)) }
    private val refreshState = MutableStateFlow(false to (null as Int?))

    val state: StateFlow<UiState> = combine(
        collection, repository.observeEntries(collectionId), refreshState, pricePreferences.currency,
    ) { c, entries, (refreshing, count), currency ->
        UiState(c, entries, CollectionValue.of(entries, currency), refreshing, count, currency)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    /** Currencies this collection's game has prices in (for Magic: USD and EUR), to choose from. */
    val currencies: List<String> get() = availableBrokers.map { it.currency }.distinct()

    fun setCurrency(currency: String) {
        viewModelScope.launch { pricePreferences.setCurrency(currency) }
    }

    /** Brokers for this collection's game, in the order their prices are listed. */
    val availableBrokers: List<PriceBroker>
        get() = state.value.collection?.let { c -> brokers.filter { c.game in it.supportedGames } }.orEmpty()

    /** [entry]'s prices with their source's name, one per broker that priced it. */
    fun priceLines(entry: CollectionEntry): List<Pair<String, String>> =
        availableBrokers.mapNotNull { b -> entry.prices[b.id]?.let { b.displayName to it.price.format() } }

    /** Image for a {symbol} in [entry]'s card text, or null to show it as text. */
    fun symbolUrl(entry: CollectionEntry, token: String): String? =
        entry.card.game.takeIf(games::isSupported)?.let { games[it].symbolImageUrl(token) }

    /** A disc to draw for a {symbol} that has no image (Lorcana's lore, a Pokémon energy). */
    fun symbolBadge(entry: CollectionEntry, token: String): SymbolBadge? =
        entry.card.game.takeIf(games::isSupported)?.let { games[it].symbolBadge(token) }

    /** Who [entry]'s game's prices come from, or null when the game has none. */
    fun priceSource(entry: CollectionEntry): String? =
        entry.card.game.takeIf(games::isSupported)?.let { games[it].priceSource }

    /** The card's page on a site players use for its game. */
    fun webPage(entry: CollectionEntry): WebLink? =
        entry.card.game.takeIf(games::isSupported)?.let { games[it].webPage(entry.card) }

    /** The card's first symbol field (Magic: the mana cost), shown next to the name in the list. */
    fun headlineSymbols(entry: CollectionEntry): String? {
        val game = entry.card.game.takeIf(games::isSupported)?.let { games[it] } ?: return null
        val def = game.attributeSchema.firstOrNull { it.renderAsSymbols } ?: return null
        return (game.displayAttributes(entry.card)[def.key] as? AttrValue.Text)?.value
    }

    /** Game-specific fields of [entry] to show, in the game's display order. */
    fun details(entry: CollectionEntry): List<Pair<AttributeDef, AttrValue>> {
        val game = entry.card.game.takeIf(games::isSupported)?.let { games[it] } ?: return emptyList()
        val values = game.displayAttributes(entry.card)
        return game.attributeSchema.mapNotNull { def -> values[def.key]?.let { def to it } }
    }

    /** Image for lists: the user's own scan when there is one, else the database image. */
    fun thumbnail(entry: CollectionEntry): Any? =
        entry.owned.frontImagePath?.let { File(images.absolutePath(it)) } ?: entry.card.images.small

    fun front(entry: CollectionEntry): Any? =
        entry.owned.frontImagePath?.let { File(images.absolutePath(it)) } ?: entry.card.images.normal

    fun back(entry: CollectionEntry): Any? =
        entry.owned.backImagePath?.let { File(images.absolutePath(it)) } ?: entry.card.images.backNormal

    fun refresh() {
        if (refreshState.value.first) return
        viewModelScope.launch {
            refreshState.value = true to null
            val result = runCatching { refreshPrices(collectionId) }.getOrNull()
            refreshState.value = false to (result?.priced ?: 0)
        }
    }

    fun consumeRefreshMessage() { refreshState.value = refreshState.value.first to null }

    /** Quick quantity change from the detail sheet; going to zero is a removal and goes through [remove]. */
    fun setQuantity(entry: CollectionEntry, quantity: Int) {
        if (quantity < 1) return
        val o = entry.owned
        viewModelScope.launch {
            runCatching { editCard(EditOwnedCard.Request(o.id, o.language, o.condition, o.finish, quantity)) }
        }
    }

    /** Deletes this collection, its cards and their scan photos, then calls [onDone]. */
    fun delete(onDone: () -> Unit) {
        viewModelScope.launch {
            deleteCollection(collectionId)
            onDone()
        }
    }

    /** File name suggested when exporting: the collection's name and today's date. */
    fun exportFileName(format: ExportFormat): String =
        app.tcgcollectiontracker.feature.exportFileName(state.value.collection?.name.orEmpty(), format)

    /** Writes this collection as [format] to [out] (a file the user picked); reports whether it worked. */
    fun export(format: ExportFormat, out: () -> OutputStream?, onDone: (Boolean) -> Unit) {
        viewModelScope.launch { onDone(exporters.exportTo(format, listOf(collectionId), out)) }
    }

    fun remove(entry: CollectionEntry) {
        viewModelScope.launch {
            repository.removeCard(entry.owned.id)
            entry.owned.frontImagePath?.let { images.delete(it) }
            entry.owned.backImagePath?.let { images.delete(it) }
        }
    }
}
