package app.cardvault.feature.scan

import app.cardvault.logLookupFailure
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cardvault.BuildConfig
import app.cardvault.Routes
import app.cardvault.domain.card.CardDataSource
import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.game.CardGameRegistry
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.scan.ArtMatcher
import app.cardvault.domain.scan.CardRecognizer
import app.cardvault.domain.scan.CardTextReader
import app.cardvault.domain.scan.RecognitionResult
import app.cardvault.domain.storage.ImageStore
import app.cardvault.domain.usecase.AddCardToCollection
import app.cardvault.feature.CopyOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Drives the scanner. Single mode takes the front and then (optionally) the back of one card and
 * recognizes it; binder mode takes one photo of a page, splits it into pockets and recognizes
 * each card for review.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class ScanViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val reader: CardTextReader,
    private val artMatcher: ArtMatcher,
    private val images: ImageStore,
    private val addCard: AddCardToCollection,
) : ViewModel() {
    val collectionId: String = checkNotNull(savedState[Routes.ARG_COLLECTION_ID])

    enum class Side { FRONT, BACK }

    sealed interface Stage {
        /** Camera is open, waiting for the [side] photo. */
        data class Camera(val side: Side) : Stage
        data class Recognizing(val front: Bitmap, val back: Bitmap?) : Stage
        data class SingleResult(
            val front: Bitmap,
            val back: Bitmap?,
            val result: RecognitionResult?,
            /** The printing in the confirm popup; null while the popup is closed. */
            val selected: Card? = result?.best?.card,
            val saving: Boolean = false,
            val error: Boolean = false,
        ) : Stage {
            /** The likely printings, plus a card picked from a search. */
            val alternatives: List<Card> get() {
                val c = result?.candidates.orEmpty().map { it.card }
                return if (selected != null && c.none { it.printingId == selected.printingId }) listOf(selected) + c else c
            }
        }
        data class Binder(val pockets: List<Pocket>, val saving: Boolean = false, val error: Boolean = false) : Stage {
            val reading get() = pockets.any { it.status == PocketStatus.READING }
            val toAdd get() = pockets.filter { it.status == PocketStatus.DONE && !it.dropped && it.chosen != null }
        }
    }

    enum class PocketStatus { READING, DONE, EMPTY, FAILED }

    /** One binder pocket: its photo and what it was recognized as. */
    data class Pocket(
        val index: Int,
        val image: Bitmap,
        val status: PocketStatus = PocketStatus.READING,
        val result: RecognitionResult? = null,
        val chosen: Card? = result?.best?.card,
        /** The user picked [chosen] themselves, so it no longer needs review. */
        val confirmed: Boolean = false,
        val dropped: Boolean = false,
    ) {
        val needsReview get() = !confirmed && (result?.needsReview ?: true)
        val candidates: List<Card> get() = result?.candidates.orEmpty().map { it.card }
    }

    sealed interface Lookup {
        data object Idle : Lookup
        data object Loading : Lookup
        data class Found(val cards: List<Card>) : Lookup
        /** [slowDownSeconds]: Scryfall asked to slow down; it can be tried again after that long. */
        data class Error(val slowDownSeconds: Int? = null) : Lookup
    }

    data class UiState(
        val mode: ScanMode = ScanMode.SINGLE,
        val grid: BinderGrid = BinderGrid.G3X3,
        val stage: Stage = Stage.Camera(Side.FRONT),
        val front: Bitmap? = null,
        /** The binder pocket whose match is being changed. */
        val changing: Int? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null
    private var source: CardDataSource? = null

    /** Search for the "change match" sheet. */
    val query = MutableStateFlow("")
    val searchResults: StateFlow<Lookup> = query.debounce(350).map { it.trim() }.distinctUntilChanged()
        .flatMapLatest { q ->
            val src = source
            if (q.length < 2 || src == null) flowOf<Lookup>(Lookup.Idle) else flow<Lookup> {
                emit(Lookup.Loading)
                emit(runCatching { Lookup.Found(src.search(q).cards) }.getOrElse { Lookup.Error(logLookupFailure("search", it)) })
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Lookup.Idle)

    private suspend fun recognizer(): CardRecognizer? {
        val game = repository.collection(collectionId)?.game?.takeIf(games::isSupported)?.let { games[it] } ?: return null
        source = game.cardDataSource
        return CardRecognizer(game.recognizerHints, game.cardDataSource, reader, artMatcher)
    }

    fun setMode(mode: ScanMode) = _state.update { UiState(mode = mode, grid = it.grid) }

    fun setGrid(grid: BinderGrid) = _state.update { it.copy(grid = grid) }

    /** A photo, already cropped to the guide (or picked from the gallery in debug builds). */
    fun onCaptured(bitmap: Bitmap) {
        val s = _state.value
        when {
            s.mode == ScanMode.BINDER -> recognizePage(bitmap, s.grid)
            s.stage == Stage.Camera(Side.FRONT) -> _state.update { it.copy(front = bitmap, stage = Stage.Camera(Side.BACK)) }
            else -> recognizeSingle(checkNotNull(s.front), bitmap)
        }
    }

    fun skipBack() { _state.value.front?.let { recognizeSingle(it, null) } }

    private fun recognizeSingle(front: Bitmap, back: Bitmap?) {
        _state.update { it.copy(stage = Stage.Recognizing(front, back)) }
        job?.cancel()
        job = viewModelScope.launch {
            val result = runCatching {
                val r = recognizer() ?: return@runCatching null
                withContext(Dispatchers.Default) { r.recognize(BitmapScanImage(front)) }
            }.onFailure { Log.w(TAG, "recognition failed", it) }.getOrNull()
            if (BuildConfig.DEBUG) result?.let(::log)
            _state.update { it.copy(stage = Stage.SingleResult(front, back, result)) }
        }
    }

    private fun recognizePage(page: Bitmap, grid: BinderGrid) {
        val pockets = ScanGeometry.pockets(page.width, page.height, grid)
            .mapIndexed { i, box -> Pocket(i, ScanBitmaps.crop(page, box)) }
        _state.update { it.copy(stage = Stage.Binder(pockets)) }
        job?.cancel()
        job = viewModelScope.launch {
            val r = recognizer()
            // A few pockets at a time: OCR is quick, but each one makes several card-database
            // requests, which the client spaces out anyway.
            val gate = Semaphore(POCKETS_IN_PARALLEL)
            pockets.map { p ->
                async {
                    val result = gate.withPermit {
                        // The card sits somewhere in its pocket: find it and straighten it first.
                        val card = withContext(Dispatchers.Default) { ScanBitmaps.straighten(p.image, null) }
                        if (card !== p.image) updatePocket(p.index) { it.copy(image = card) }
                        runCatching { withContext(Dispatchers.Default) { r!!.recognize(BitmapScanImage(card)) } }
                            .onFailure { Log.w(TAG, "pocket ${p.index} failed", it) }.getOrNull()
                    }
                    if (BuildConfig.DEBUG) result?.let { Log.d(TAG, "pocket ${p.index}:"); log(it) }
                    val status = when {
                        result == null -> PocketStatus.FAILED
                        result.looksEmpty -> PocketStatus.EMPTY
                        result.candidates.isEmpty() -> PocketStatus.FAILED
                        else -> PocketStatus.DONE
                    }
                    updatePocket(p.index) { it.copy(status = status, result = result, chosen = result?.best?.card) }
                }
            }.awaitAll()
        }
    }

    private fun updatePocket(index: Int, change: (Pocket) -> Pocket) = _state.update { s ->
        val b = s.stage as? Stage.Binder ?: return@update s
        s.copy(stage = b.copy(pockets = b.pockets.map { if (it.index == index) change(it) else it }))
    }

    private fun updateSingle(change: (Stage.SingleResult) -> Stage.SingleResult) = _state.update { s ->
        val r = s.stage as? Stage.SingleResult ?: return@update s
        s.copy(stage = change(r))
    }

    fun selectSingle(card: Card?) = updateSingle { it.copy(selected = card, error = false) }

    /**
     * Adds the confirmed single card with its scans, then goes back to the camera for the next
     * card.
     */
    fun addSingle(options: CopyOptions, onAdded: (Card) -> Unit) {
        val r = _state.value.stage as? Stage.SingleResult ?: return
        val card = r.selected ?: return
        if (r.saving) return
        updateSingle { it.copy(saving = true, error = false) }
        viewModelScope.launch {
            val ok = runCatching {
                val front = images.save(withContext(Dispatchers.Default) { ScanBitmaps.webp(r.front) })
                val back = r.back?.let { images.save(withContext(Dispatchers.Default) { ScanBitmaps.webp(it) }) }
                addCard(
                    AddCardToCollection.Request(
                        collectionId = collectionId,
                        card = card,
                        language = options.language,
                        condition = options.condition,
                        finish = options.finish,
                        quantity = options.quantity,
                        frontImagePath = front,
                        backImagePath = back,
                    )
                )
            }.onFailure { Log.w(TAG, "add failed", it) }.isSuccess
            if (ok) {
                onAdded(card)
                retake()
            } else updateSingle { it.copy(saving = false, error = true) }
        }
    }

    fun toggleDrop(index: Int) = updatePocket(index) { it.copy(dropped = !it.dropped) }

    fun startChange(index: Int) {
        query.value = ""
        _state.update { it.copy(changing = index) }
    }

    fun cancelChange() = _state.update { it.copy(changing = null) }

    fun choose(index: Int, card: Card) {
        if (index == SINGLE) selectSingle(card)
        else updatePocket(index) { it.copy(chosen = card, confirmed = true, dropped = false, status = PocketStatus.DONE) }
        _state.update { it.copy(changing = null) }
    }

    /** Adds every kept pocket to the collection, each with its photo as the front scan. */
    fun addAll(onDone: (added: Int) -> Unit) {
        val b = _state.value.stage as? Stage.Binder ?: return
        if (b.saving || b.reading) return
        val todo = b.toAdd
        _state.update { it.copy(stage = b.copy(saving = true, error = false)) }
        viewModelScope.launch {
            val ok = runCatching {
                todo.forEach { p ->
                    val card = checkNotNull(p.chosen)
                    val path = images.save(withContext(Dispatchers.Default) { ScanBitmaps.webp(p.image) })
                    addCard(
                        AddCardToCollection.Request(
                            collectionId = collectionId,
                            card = card,
                            language = card.lang,
                            condition = Condition.NEAR_MINT,
                            finish = defaultFinish(card),
                            frontImagePath = path,
                        )
                    )
                }
            }.onFailure { Log.w(TAG, "add all failed", it) }.isSuccess
            if (ok) onDone(todo.size)
            else _state.update { s -> s.copy(stage = (s.stage as? Stage.Binder)?.copy(saving = false, error = true) ?: s.stage) }
        }
    }

    private fun defaultFinish(card: Card) = if (Finish.NONFOIL in card.finishes) Finish.NONFOIL else card.finishes.minBy { it.ordinal }

    private fun log(r: RecognitionResult) {
        Log.d(TAG, "read name=${r.readName} info=${r.readInfo} review=${r.needsReview} empty=${r.looksEmpty}")
        r.text.forEach { Log.d(TAG, "  text: $it") }
        Log.d(TAG, "art distances: " + r.candidates.mapNotNull { it.artDistance }.sorted().joinToString())
        r.candidates.take(8).forEach { c ->
            Log.d(TAG, "  ${c.card.setCode} #${c.card.collectorNumber} ${c.card.lang.code} text=%.2f art=${c.artDistance} conf=%.2f".format(c.textScore, c.confidence))
        }
    }

    fun retake() {
        job?.cancel()
        _state.update { UiState(mode = it.mode, grid = it.grid) }
    }

    companion object {
        /** [UiState.changing] value for the single card's search. */
        const val SINGLE = -1
        private const val TAG = "Scan"
        private const val POCKETS_IN_PARALLEL = 3
    }
}
