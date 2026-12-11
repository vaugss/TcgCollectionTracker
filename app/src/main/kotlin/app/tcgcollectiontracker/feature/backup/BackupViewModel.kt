package app.tcgcollectiontracker.feature.backup

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.tcgcollectiontracker.domain.backup.BackupContents
import app.tcgcollectiontracker.domain.backup.BackupException
import app.tcgcollectiontracker.domain.backup.BackupService
import app.tcgcollectiontracker.domain.backup.RestoreMode
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@HiltViewModel
class BackupViewModel @Inject constructor(private val service: BackupService) : ViewModel() {
    sealed interface State {
        data object Idle : State
        data object Working : State
        /** A checked backup, waiting for the user to choose replace or merge. */
        data class Confirm(val contents: BackupContents) : State
        data class BackedUp(val collections: Int, val cards: Long) : State
        data class Restored(val cards: Long) : State
        /** [reason] is null when the file couldn't be written or read at all. */
        data class Failed(val restoring: Boolean, val reason: BackupException.Reason?) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Writes a backup to [out], a file the user picked. */
    fun backup(out: () -> OutputStream?) = run(restoring = false) {
        val manifest = withContext(Dispatchers.IO) {
            checkNotNull(out()) { "Could not open the file" }.use { service.backup(it) }
        }
        State.BackedUp(manifest.collections, manifest.cards)
    }

    /** Reads and checks the backup [open] opens (each call opens it again), then asks how to restore. */
    fun read(open: () -> InputStream?) = run(restoring = true) {
        val contents = withContext(Dispatchers.IO) { service.read { checkNotNull(open()) { "Could not open the file" } } }
        State.Confirm(contents)
    }

    fun restore(mode: RestoreMode) {
        val contents = (state.value as? State.Confirm)?.contents ?: return
        run(restoring = true) {
            State.Restored(withContext(Dispatchers.IO) { service.restore(contents, mode) }.cards)
        }
    }

    fun dismiss() { _state.value = State.Idle }

    private fun run(restoring: Boolean, work: suspend () -> State) {
        if (_state.value == State.Working) return
        _state.value = State.Working
        viewModelScope.launch {
            _state.value = try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupException) {
                Log.w("Backup", "refused: ${e.reason}", e)
                State.Failed(restoring, e.reason)
            } catch (e: Exception) {
                Log.w("Backup", if (restoring) "restore failed" else "backup failed", e)
                State.Failed(restoring, null)
            }
        }
    }
}
