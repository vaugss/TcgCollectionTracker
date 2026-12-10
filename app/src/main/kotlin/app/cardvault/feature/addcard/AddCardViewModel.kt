package app.cardvault.feature.addcard

import app.cardvault.logLookupFailure
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cardvault.Routes
import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.game.CardGameRegistry
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.model.Lang
import app.cardvault.domain.usecase.AddCardToCollection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * Manual add: search the game's card database, pick the exact printing, confirm details.
 * Phase 2 feeds the same confirm step from the camera scanner.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class AddCardViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val addCard: AddCardToCollection,
) : ViewModel() {
    private val collectionId: String = checkNotNull(savedState[Routes.ARG_COLLECTION_ID])

    sealed interface Results {
        data object Idle : Results
        data object Loading : Results
        data class Found(val cards: List<Card>) : Results
        /** [slowDownSeconds]: Scryfall asked to slow down; it can be tried again after that long. */
        data class Error(val slowDownSeconds: Int? = null) : Results
    }

    val query = MutableStateFlow("")
    private val retry = MutableStateFlow(0)

    val results: StateFlow<Results> = combine(query.debounce(350).map { it.trim() }.distinctUntilChanged(), retry) { q, _ -> q }
        .flatMapLatest { q ->
            if (q.length < 2) flowOf<Results>(Results.Idle) else flow<Results> {
                emit(Results.Loading)
                val game = repository.collection(collectionId)?.game
                val source = game?.takeIf(games::isSupported)?.let { games[it].cardDataSource }
                if (source == null) { emit(Results.Error()); return@flow }
                emit(runCatching { Results.Found(source.search(q).cards) }.getOrElse { Results.Error(logLookupFailure("search", it)) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Results.Idle)

    fun retry() { retry.value++ }

    fun add(card: Card, lang: Lang, condition: Condition, finish: Finish, quantity: Int, onDone: () -> Unit) {
        viewModelScope.launch {
            addCard(AddCardToCollection.Request(collectionId, card, lang, condition, finish, quantity))
            onDone()
        }
    }
}
