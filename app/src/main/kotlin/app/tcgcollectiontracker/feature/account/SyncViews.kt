package app.tcgcollectiontracker.feature.account

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.sync.SyncStatus
import app.tcgcollectiontracker.feature.SectionLabel
import kotlinx.coroutines.delay

/** The account screen's sync part: where syncing stands, and Sync now. */
@Composable
fun SyncSection(status: SyncStatus, onSyncNow: () -> Unit, modifier: Modifier = Modifier) {
    if (status == SyncStatus.Unavailable || status == SyncStatus.SignedOut) return
    Column(modifier) {
        SectionLabel(R.string.sync_section)
        Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            SyncStatusIcon(status)
            Spacer(Modifier.width(12.dp))
            Text(syncStatusText(status), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        }
        Text(
            stringResource(R.string.sync_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = onSyncNow,
            enabled = status != SyncStatus.Syncing,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Icon(Icons.Default.Sync, null); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.sync_now))
        }
    }
}

/** A small cloud showing the sync state; nothing when there is no sync (signed out, no backend). */
@Composable
fun SyncStatusIcon(status: SyncStatus, modifier: Modifier = Modifier) {
    val description = syncStatusText(status)
    when (status) {
        SyncStatus.Syncing -> Icon(Icons.Default.CloudSync, description, modifier, tint = MaterialTheme.colorScheme.primary)
        is SyncStatus.Synced -> Icon(Icons.Default.CloudDone, description, modifier, tint = MaterialTheme.colorScheme.primary)
        is SyncStatus.Offline -> Icon(Icons.Default.CloudOff, description, modifier, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        SyncStatus.SignedOut, SyncStatus.Unavailable -> Unit
    }
}

@Composable
private fun syncStatusText(status: SyncStatus): String {
    // Re-read the clock each minute so "2 minutes ago" moves on.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(status) { while (true) { now = System.currentTimeMillis(); delay(60_000) } }
    fun ago(at: Long): String =
        if (now - at < DateUtils.MINUTE_IN_MILLIS) "" else DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString()
    return when (status) {
        SyncStatus.Syncing -> stringResource(R.string.sync_syncing)
        is SyncStatus.Synced -> ago(status.at).let { if (it.isEmpty()) stringResource(R.string.sync_up_to_date) else stringResource(R.string.sync_up_to_date_at, it) }
        is SyncStatus.Offline -> status.lastSynced?.let { stringResource(R.string.sync_offline_last, ago(it).ifEmpty { stringResource(R.string.just_now) }) }
            ?: stringResource(R.string.sync_offline)
        SyncStatus.SignedOut, SyncStatus.Unavailable -> ""
    }
}

/** Asked once after signing in, when this phone has collections the account doesn't have. */
@Composable
fun UploadLocalDialog(count: Int, onUpload: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.upload_local_title)) },
        text = { Text(pluralStringResource(R.plurals.upload_local_text, count, count)) },
        confirmButton = { TextButton(onClick = onUpload) { Text(stringResource(R.string.upload_local)) } },
        dismissButton = { TextButton(onClick = onKeep) { Text(stringResource(R.string.keep_on_phone)) } },
    )
}
