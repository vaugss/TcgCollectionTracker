package app.tcgcollectiontracker.feature.scan

import kotlinx.coroutines.flow.MutableStateFlow
import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.logLookupFailure
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.BuildConfig
import app.tcgcollectiontracker.Routes
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.scan.ArtMatcher
import app.tcgcollectiontracker.domain.scan.CardRecognizer
import app.tcgcollectiontracker.domain.scan.CardTextReader
import app.tcgcollectiontracker.domain.scan.RecognitionResult
import app.tcgcollectiontracker.domain.storage.ImageStore
import app.tcgcollectiontracker.domain.usecase.AddCardToCollection
import app.tcgcollectiontracker.domain.usecase.MergeDuplicateCopies
import app.tcgcollectiontracker.feature.CopyOptions
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the scanner. Single mode takes the front and then (optionally) the back of one card,
 * recognizes it and adds it. Continuous mode takes the front of one card after another: each is
 * recognized and confirmed in a popup and kept in a [ScanSession] list, which is reviewed and
 * added to the collection in one go at the end.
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
    private val mergeDuplicates: MergeDuplicateCopies,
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
        /** Continuous mode, finished: every card of the session, to check before adding them. */
        data class Review(val saving: Boolean = false, val error: Boolean = false) : Stage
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
        val stage: Stage = Stage.Camera(Side.FRONT),
        val front: Bitmap? = null,
        /** Whose match is being changed: [SINGLE] for the card just scanned, else a session row id. */
        val changing: Int? = null,
        /** Continuous mode: the cards scanned so far, not yet in the collection. */
        val session: ScanSession<Bitmap> = ScanSession(),
        /** The session row open for editing in the review. */
        val editing: Int? = null,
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

    /** Switching mode starts over; the screen asks first when that would drop scanned cards. */
    fun setMode(mode: ScanMode) {
        job?.cancel()
        _state.update { UiState(mode = mode) }
    }

    /** A photo, already cropped to the guide (or picked from the gallery in debug builds). */
    fun onCaptured(bitmap: Bitmap) {
        val s = _state.value
        when {
            s.mode == ScanMode.CONTINUOUS -> recognizeSingle(bitmap, null)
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

    private fun updateSingle(change: (Stage.SingleResult) -> Stage.SingleResult) = _state.update { s ->
        val r = s.stage as? Stage.SingleResult ?: return@update s
        s.copy(stage = change(r))
    }

    fun selectSingle(card: Card?) = updateSingle { it.copy(selected = card, error = false) }

    /**
     * Adds the confirmed single card with its scans, then goes back to the camera for the next
     * card.
     */
    /** Cards that didn't fit, to explain in a dialog; null when there is nothing to say. */
    val limit = MutableStateFlow<LimitExceededException?>(null)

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
            }.onFailure { Log.w(TAG, "add failed", it); if (it is LimitExceededException) limit.value = it }.isSuccess
            if (ok) {
                runCatching { mergeDuplicates(collectionId) }
                onAdded(card)
                retake()
            } else updateSingle { it.copy(saving = false, error = limit.value == null) }
        }
    }

    fun startChange(index: Int) {
        query.value = ""
        _state.update { it.copy(changing = index) }
    }

    fun cancelChange() = _state.update { it.copy(changing = null) }

    fun choose(index: Int, card: Card) {
        if (index == SINGLE) selectSingle(card)
        else _state.update { s ->
            val row = s.session.cards.firstOrNull { it.id == index } ?: return@update s
            // Keep the copy details the new printing has; the user saves the edit after.
            val options = row.options.copy(
                language = card.lang,
                finish = if (row.options.finish in card.finishes) row.options.finish else defaultFinish(card),
            )
            val (session, kept) = s.session.update(index, card, options)
            s.copy(session = session, editing = kept)
        }
        _state.update { it.copy(changing = null) }
    }

    /**
     * Continuous mode: keeps the card from the confirm popup in the session list, merged with an
     * equal one already there, then goes on to the next card, or to the review when [finish].
     * [onKept] gets the row it ended up in, to tell the user its quantity.
     */
    fun keep(options: CopyOptions, finish: Boolean, onKept: (SessionCard<Bitmap>) -> Unit) {
        val r = _state.value.stage as? Stage.SingleResult ?: return
        val card = r.selected ?: return
        job?.cancel()
        val candidates = r.alternatives
        val (session, row) = _state.value.session.add(r.front, card, options, candidates)
        _state.update {
            it.copy(session = session, stage = if (finish) Stage.Review() else Stage.Camera(Side.FRONT), front = null, changing = null)
        }
        onKept(row)
    }

    /** Continuous mode: done scanning, show the list (also when the last photo wasn't kept). */
    fun finish() {
        job?.cancel()
        _state.update { it.copy(stage = Stage.Review(), front = null, changing = null) }
    }

    /** From the review back to the camera, keeping the list. */
    fun scanMore() = _state.update { it.copy(stage = Stage.Camera(Side.FRONT), editing = null, changing = null) }

    fun edit(id: Int?) = _state.update { it.copy(editing = id) }

    /** Saves the review's edit of row [id]; if it now equals another row, the two become one. */
    fun saveEdit(id: Int, options: CopyOptions) = _state.update { s ->
        val row = s.session.cards.firstOrNull { it.id == id } ?: return@update s
        s.copy(session = s.session.update(id, row.card, options).first, editing = null)
    }

    fun removeFromSession(id: Int) = _state.update { it.copy(session = it.session.remove(id), editing = null) }

    /**
     * Adds every card of the session to the collection, each row with its first photo. Rows equal
     * to an entry already in the collection go onto that entry; then the collection is checked
     * once more for duplicates. [onDone] gets how many cards were added.
     */
    fun addSession(onDone: (added: Int) -> Unit) {
        val s = _state.value
        val review = s.stage as? Stage.Review ?: return
        if (review.saving || s.session.cards.isEmpty()) return
        _state.update { it.copy(stage = review.copy(saving = true, error = false)) }
        viewModelScope.launch {
            var added = 0
            val ok = runCatching {
                for (row in s.session.cards) {
                    val path = images.save(withContext(Dispatchers.Default) { ScanBitmaps.webp(row.photo) })
                    addCard(
                        AddCardToCollection.Request(
                            collectionId = collectionId,
                            card = row.card,
                            language = row.options.language,
                            condition = row.options.condition,
                            finish = row.options.finish,
                            quantity = row.options.quantity,
                            frontImagePath = path,
                        )
                    )
                    added += row.options.quantity
                    // What's in the collection leaves the list, so a retry after an error doesn't add it twice.
                    _state.update { it.copy(session = it.session.remove(row.id)) }
                }
                mergeDuplicates(collectionId)
            }.onFailure { Log.w(TAG, "adding the session failed", it); if (it is LimitExceededException) limit.value = it }.isSuccess
            if (ok) onDone(added)
            else _state.update { it.copy(stage = Stage.Review(saving = false, error = limit.value == null)) }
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

    /** Back to the camera for another photo; in continuous mode the list is kept. */
    fun retake() {
        job?.cancel()
        _state.update { UiState(mode = it.mode, session = it.session) }
    }

    companion object {
        /** [UiState.changing] value for the card just scanned. */
        const val SINGLE = -1
        private const val TAG = "Scan"
    }
}
