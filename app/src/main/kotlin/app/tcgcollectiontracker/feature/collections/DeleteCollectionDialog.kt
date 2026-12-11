package app.tcgcollectiontracker.feature.collections

import app.tcgcollectiontracker.feature.plural
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.R

/** Asks before deleting a collection, naming it and how many cards go with it. */
@Composable
fun DeleteCollectionDialog(name: String, cardCount: Long, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.delete_collection_title, name)) },
        text = { Text(pluralStringResource(R.plurals.delete_collection_text, cardCount.plural(), cardCount)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
