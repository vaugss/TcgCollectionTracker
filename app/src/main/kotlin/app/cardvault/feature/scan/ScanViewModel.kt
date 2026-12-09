package app.cardvault.feature.scan

import android.graphics.Bitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import app.cardvault.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Drives the scanner. Single mode takes the front and then (optionally) the back of one card;
 * binder mode takes one photo of a page.
 */
@HiltViewModel
class ScanViewModel @Inject constructor(
    savedState: SavedStateHandle,
) : ViewModel() {
    val collectionId: String = checkNotNull(savedState[Routes.ARG_COLLECTION_ID])

    enum class Side { FRONT, BACK }

    sealed interface Stage {
        /** Camera is open, waiting for the [side] photo. */
        data class Camera(val side: Side) : Stage
        data class SingleCaptured(val front: Bitmap, val back: Bitmap?) : Stage
        data class PageCaptured(val page: Bitmap, val grid: BinderGrid) : Stage
    }

    data class UiState(
        val mode: ScanMode = ScanMode.SINGLE,
        val grid: BinderGrid = BinderGrid.G3X3,
        val stage: Stage = Stage.Camera(Side.FRONT),
        val front: Bitmap? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun setMode(mode: ScanMode) = _state.update { UiState(mode = mode, grid = it.grid) }

    fun setGrid(grid: BinderGrid) = _state.update { it.copy(grid = grid) }

    /** A photo, already cropped to the guide (or picked from the gallery in debug builds). */
    fun onCaptured(bitmap: Bitmap) = _state.update { s ->
        when {
            s.mode == ScanMode.BINDER -> s.copy(stage = Stage.PageCaptured(bitmap, s.grid))
            s.stage == Stage.Camera(Side.FRONT) -> s.copy(front = bitmap, stage = Stage.Camera(Side.BACK))
            else -> s.copy(stage = Stage.SingleCaptured(checkNotNull(s.front), bitmap))
        }
    }

    fun skipBack() = _state.update { s ->
        s.front?.let { s.copy(stage = Stage.SingleCaptured(it, null)) } ?: s
    }

    fun retake() = _state.update { UiState(mode = it.mode, grid = it.grid) }
}
