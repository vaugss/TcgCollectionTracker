package app.tcgcollectiontracker.feature.editcard

import kotlinx.coroutines.flow.MutableStateFlow
import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.logLookupFailure
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.Routes
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.usecase.EditOwnedCard
import app.tcgcollectiontracker.feature.CopyOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * Edits a card already in a collection: copy details, quantity, and the printing itself,
 * picked from the other printings of the card or, when the wrong card was added, from a search.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class EditCardViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val editCard: EditOwnedCard,
) : ViewModel() {
    private val ownedId: String = checkNotNull(savedState[Routes.ARG_OWNED_ID])

    sealed interface Lookup {
        data object Idle : Lookup
        data object Loading : Lookup
        data class Found(val cards: List<Card>) : Lookup
        /** [slowDownSeconds]: Scryfall asked to slow down; it can be tried again after that long. */
        data class Error(val slowDownSeconds: Int? = null) : Lookup
    }

    data class UiState(
        val card: Card? = null,
        val originalPrintingId: String? = null,
        val options: CopyOptions? = null,
        val printings: Lookup = Lookup.Idle,
        val saving: Boolean = false,
        val error: Boolean = false,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val query = MutableStateFlow("")
    private var source: CardDataSource? = null
    private var printingsJob: Job? = null

    val searchResults: StateFlow<Lookup> = query.debounce(350).map { it.trim() }.distinctUntilChanged()
        .flatMapLatest { q ->
            val src = source
            if (q.length < 2 || src == null) flowOf<Lookup>(Lookup.Idle) else flow<Lookup> {
                emit(Lookup.Loading)
                emit(runCatching { Lookup.Found(src.search(q).cards) }.getOrElse { Lookup.Error(logLookupFailure("search", it)) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Lookup.Idle)

    init {
        viewModelScope.launch {
            val entry = repository.entry(ownedId) ?: return@launch
            source = entry.card.game.takeIf(games::isSupported)?.let { games[it].cardDataSource }
            val o = entry.owned
            _state.value = UiState(
                card = entry.card,
                originalPrintingId = entry.card.printingId,
                options = CopyOptions(o.language, o.condition, o.finish, o.quantity),
            )
            loadPrintings(entry.card.name)
        }
    }

    fun setOptions(options: CopyOptions) = _state.update { it.copy(options = options) }

    /** Picks another printing; a finish that printing lacks becomes its first finish. */
    fun pick(card: Card) {
        val nameChanged = card.name != _state.value.card?.name
        _state.update { s ->
            val opts = s.options ?: return@update s
            val finish = if (opts.finish in card.finishes) opts.finish else card.finishes.minBy { it.ordinal }
            s.copy(card = card, options = opts.copy(finish = finish))
        }
        if (nameChanged) { query.value = ""; loadPrintings(card.name) }
    }

    fun retryPrintings() { _state.value.card?.let { loadPrintings(it.name) } }

    private fun loadPrintings(name: String) {
        val src = source ?: return
        printingsJob?.cancel()
        printingsJob = viewModelScope.launch {
            _state.update { it.copy(printings = Lookup.Loading) }
            val result = runCatching { Lookup.Found(src.printingsOf(name)) }.getOrElse { Lookup.Error(logLookupFailure("printings", it)) }
            _state.update { it.copy(printings = result) }
        }
    }

    /** Cards that didn't fit, to explain in a dialog; null when there is nothing to say. */
    val limit = MutableStateFlow<LimitExceededException?>(null)

    fun save(onDone: () -> Unit) {
        val s = _state.value
        val card = s.card ?: return
        val opts = s.options ?: return
        if (s.saving) return
        _state.update { it.copy(saving = true, error = false) }
        viewModelScope.launch {
            val ok = runCatching {
                editCard(
                    EditOwnedCard.Request(
                        ownedId, opts.language, opts.condition, opts.finish, opts.quantity,
                        newPrinting = card.takeIf { it.printingId != s.originalPrintingId },
                    )
                )
            }.onFailure { if (it is LimitExceededException) limit.value = it }.isSuccess
            _state.update { it.copy(saving = false, error = !ok && limit.value == null) }
            if (ok) onDone()
        }
    }
}
