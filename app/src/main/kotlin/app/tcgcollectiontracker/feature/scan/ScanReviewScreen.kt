package app.tcgcollectiontracker.feature.scan

import android.graphics.Bitmap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.feature.finishLabel
import app.tcgcollectiontracker.feature.scan.ScanViewModel.Stage

/**
 * The end of a continuous scan: every card found, one row per kind of copy with its quantity.
 * Tapping a row opens it to fix the match or the copy details, or to remove it; then all of
 * them are added to the collection at once.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanReviewScreen(
    stage: Stage.Review,
    session: ScanSession<Bitmap>,
    onOpen: (Int) -> Unit,
    onScanMore: () -> Unit,
    onAddAll: () -> Unit,
    onBack: () -> Unit,
) {
    val total = session.totalCards
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_review_title)) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    if (stage.error) {
                        Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onScanMore, enabled = !stage.saving) { Text(stringResource(R.string.scan_more)) }
                        Button(
                            onClick = onAddAll,
                            enabled = total > 0 && !stage.saving,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(pluralStringResource(R.plurals.scan_add_to_collection, total, total), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
    ) { padding ->
        if (session.cards.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), Alignment.Center) {
                Text(stringResource(R.string.scan_session_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (stage.saving) item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
            items(session.cards, key = { it.id }) { row ->
                Row(
                    Modifier.fillMaxWidth().clickable(enabled = !stage.saving) { onOpen(row.id) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ScanThumb(row.photo, Modifier.width(56.dp))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(row.card.printedName ?: row.card.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${row.card.setCode.uppercase()} · ${row.card.setName} · #${row.card.collectorNumber}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${row.options.condition.code} · ${row.options.language.code.uppercase()} · ${stringResource(finishLabel(row.options.finish, row.card.game))}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text("${row.options.quantity}×", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}
