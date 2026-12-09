package app.cardvault.feature.scan

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.cardvault.BuildConfig
import app.cardvault.Routes
import app.cardvault.domain.collection.CollectionRepository
import app.cardvault.domain.game.CardGameRegistry
import app.cardvault.domain.scan.ArtMatcher
import app.cardvault.domain.scan.CardRecognizer
import app.cardvault.domain.scan.CardTextReader
import app.cardvault.domain.scan.RecognitionResult
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Drives the scanner. Single mode takes the front and then (optionally) the back of one card and
 * recognizes it; binder mode takes one photo of a page.
 */
@HiltViewModel
class ScanViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val reader: CardTextReader,
    private val artMatcher: ArtMatcher,
) : ViewModel() {
    val collectionId: String = checkNotNull(savedState[Routes.ARG_COLLECTION_ID])

    enum class Side { FRONT, BACK }

    sealed interface Stage {
        /** Camera is open, waiting for the [side] photo. */
        data class Camera(val side: Side) : Stage
        data class Recognizing(val front: Bitmap, val back: Bitmap?) : Stage
        data class SingleResult(val front: Bitmap, val back: Bitmap?, val result: RecognitionResult?) : Stage
        data class PageCaptured(val page: Bitmap, val grid: BinderGrid) : Stage
    }

    data class UiState(
        val mode: ScanMode = ScanMode.SINGLE,
        val grid: BinderGrid = BinderGrid.G3X3,
        val stage: Stage = Stage.Camera(Side.FRONT),
        val front: Bitmap? = null,
    )

    private companion object { const val TAG = "Scan" }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var job: Job? = null

    private suspend fun recognizer(): CardRecognizer? {
        val game = repository.collection(collectionId)?.game?.takeIf(games::isSupported)?.let { games[it] } ?: return null
        return CardRecognizer(game.recognizerHints, game.cardDataSource, reader, artMatcher)
    }

    fun setMode(mode: ScanMode) = _state.update { UiState(mode = mode, grid = it.grid) }

    fun setGrid(grid: BinderGrid) = _state.update { it.copy(grid = grid) }

    /** A photo, already cropped to the guide (or picked from the gallery in debug builds). */
    fun onCaptured(bitmap: Bitmap) {
        val s = _state.value
        when {
            s.mode == ScanMode.BINDER -> _state.update { it.copy(stage = Stage.PageCaptured(bitmap, it.grid)) }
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

    private fun log(r: RecognitionResult) {
        Log.d(TAG, "read name=${r.readName} info=${r.readInfo} review=${r.needsReview}")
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
}
