package app.tcgcollectiontracker.feature.backup

import app.tcgcollectiontracker.feature.plural
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.feature.formatCount
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.backup.BackupException
import app.tcgcollectiontracker.domain.backup.RestoreMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.launch

/** What the menu needs to start a backup or a restore. */
class BackupActions(val backUp: () -> Unit, val restore: () -> Unit)

/**
 * Runs backups and restores: the file pickers, the "replace or merge" question, a progress
 * dialog while working, and the outcome as a snackbar on [snackbar].
 */
@Composable
fun rememberBackupActions(snackbar: SnackbarHostState, vm: BackupViewModel = hiltViewModel()): BackupActions {
    val context = LocalContext.current
    val state by vm.state.collectAsStateWithLifecycle()
    val saveTo = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.backup { context.contentResolver.openOutputStream(uri) }
    }
    val openFrom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.read { context.contentResolver.openInputStream(uri) }
    }

    val message = when (val s = state) {
        is BackupViewModel.State.BackedUp -> pluralStringResource(R.plurals.backup_done, s.cards.plural(), s.cards)
        is BackupViewModel.State.Restored -> pluralStringResource(R.plurals.restore_done, s.cards.plural(), s.cards)
        is BackupViewModel.State.Failed -> stringResource(
            when {
                !s.restoring -> R.string.backup_failed
                s.reason == BackupException.Reason.NOT_A_BACKUP -> R.string.restore_not_a_backup
                s.reason == BackupException.Reason.TOO_NEW -> R.string.restore_too_new
                s.reason == BackupException.Reason.DAMAGED -> R.string.restore_damaged
                s.reason == BackupException.Reason.OVER_LIMIT -> R.string.restore_over_limit
                else -> R.string.restore_failed
            },
            formatCount(Limits.COLLECTION_ENTRIES), formatCount(Limits.GAME_ENTRIES),
        )
        else -> null
    }
    // The snackbar runs in a scope of its own: resetting the state must not cancel it.
    val scope = rememberCoroutineScope()
    LaunchedEffect(message) {
        if (message != null) {
            scope.launch { snackbar.showSnackbar(message) }
            vm.dismiss()
        }
    }

    when (val s = state) {
        BackupViewModel.State.Working -> WorkingDialog()
        is BackupViewModel.State.Confirm -> RestoreDialog(
            createdAt = s.contents.manifest.createdAt,
            collections = s.contents.collections,
            cards = s.contents.cards,
            onRestore = vm::restore,
            onCancel = vm::dismiss,
        )
        else -> Unit
    }

    return BackupActions(
        backUp = { saveTo.launch("TcgCollectionTracker-backup-${LocalDate.now()}.zip") },
        // Some file managers label zips as plain binary files.
        restore = { openFrom.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
    )
}

/** The backup items of an overflow menu. */
@Composable
fun BackupMenuItems(actions: BackupActions, closeMenu: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.backup_create)) },
        leadingIcon = { Icon(Icons.Default.Backup, null) },
        onClick = { closeMenu(); actions.backUp() },
    )
    DropdownMenuItem(
        text = { Text(stringResource(R.string.backup_restore)) },
        leadingIcon = { Icon(Icons.Default.Restore, null) },
        onClick = { closeMenu(); actions.restore() },
    )
}

@Composable
private fun WorkingDialog() {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(16.dp))
                Text(stringResource(R.string.backup_working))
            }
        },
    )
}

@Composable
private fun RestoreDialog(createdAt: String, collections: Int, cards: Long, onRestore: (RestoreMode) -> Unit, onCancel: () -> Unit) {
    val date = runCatching {
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .format(Instant.parse(createdAt).atZone(ZoneId.systemDefault()))
    }.getOrDefault(createdAt)
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.restore_title)) },
        text = {
            Text(
                stringResource(
                    R.string.restore_text,
                    date,
                    pluralStringResource(R.plurals.backup_collections_count, collections, collections),
                    pluralStringResource(R.plurals.backup_cards_count, cards.plural(), cards),
                )
            )
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onRestore(RestoreMode.REPLACE) }) {
                    Text(stringResource(R.string.restore_replace), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = { onRestore(RestoreMode.MERGE) }) { Text(stringResource(R.string.restore_merge)) }
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
