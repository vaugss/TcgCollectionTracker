package app.cardvault.feature.scan

import app.cardvault.lookupErrorText
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.cardvault.R
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.feature.PrintingCarousel
import app.cardvault.feature.SectionLabel
import app.cardvault.feature.scan.ScanViewModel.Lookup
import app.cardvault.feature.scan.ScanViewModel.Pocket
import app.cardvault.feature.scan.ScanViewModel.PocketStatus
import app.cardvault.feature.scan.ScanViewModel.Stage
import app.cardvault.ui.components.CardRow
import coil3.compose.AsyncImage

/** Every pocket of a scanned binder page with its match; change or drop any, then add them all. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BinderReviewScreen(
    stage: Stage.Binder,
    onChange: (Int) -> Unit,
    onToggleDrop: (Int) -> Unit,
    onAddAll: () -> Unit,
    onRetake: () -> Unit,
    onBack: () -> Unit,
) {
    val count = stage.toAdd.size
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.scan_review_page)) },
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
                        OutlinedButton(onClick = onRetake, enabled = !stage.saving) { Text(stringResource(R.string.retake)) }
                        Button(
                            onClick = onAddAll,
                            enabled = count > 0 && !stage.reading && !stage.saving,
                            modifier = Modifier.weight(1f),
                        ) { Text(stringResource(R.string.scan_add_all, count), maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(vertical = 8.dp)) {
            if (stage.reading) item {
                // Card lookups are spaced out to keep to Scryfall's limits: show how far along it is.
                val done = stage.pockets.count { it.status != PocketStatus.READING }
                val total = stage.pockets.size
                Text(
                    stringResource(R.string.scan_looking_up, (done + 1).coerceAtMost(total), total),
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                LinearProgressIndicator(
                    progress = { done.toFloat() / total },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(stage.pockets, key = { it.index }) { p ->
                PocketRow(p, onChange = { onChange(p.index) }, onToggleDrop = { onToggleDrop(p.index) })
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun PocketRow(p: Pocket, onChange: () -> Unit, onToggleDrop: () -> Unit) {
    val dim = p.dropped || p.status == PocketStatus.EMPTY
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).alpha(if (dim) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ScanThumb(p.image, Modifier.width(56.dp))
        Spacer(Modifier.width(8.dp))
        val card = p.chosen
        if (card != null && p.status == PocketStatus.DONE) {
            AsyncImage(
                model = card.images.small,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(56.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(5.dp)),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${p.index + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (p.status) {
                PocketStatus.READING -> Text(stringResource(R.string.scan_reading), style = MaterialTheme.typography.bodyMedium)
                PocketStatus.EMPTY -> Text(stringResource(R.string.scan_empty_pocket), style = MaterialTheme.typography.bodyMedium)
                PocketStatus.FAILED -> Text(stringResource(R.string.scan_unreadable), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                PocketStatus.DONE -> if (card != null) {
                    Text(card.printedName ?: card.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${card.setCode} #${card.collectorNumber} · ${card.lang.code.uppercase()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (p.needsReview && !p.dropped) { Spacer(Modifier.height(4.dp)); ReviewBadge() }
                }
            }
        }
        if (p.status != PocketStatus.READING) {
            TextButton(onClick = onChange) { Text(stringResource(R.string.change)) }
            if (p.status == PocketStatus.DONE) {
                IconButton(onClick = onToggleDrop) {
                    if (p.dropped) Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.scan_keep))
                    else Icon(Icons.Default.Close, stringResource(R.string.scan_drop))
                }
            }
        }
    }
}

/**
 * Lets the user pick a different printing for a scan: the other likely printings first, then a
 * search for when the scan was read as the wrong card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangeMatchSheet(
    photo: Bitmap,
    candidates: List<Card>,
    selectedId: String?,
    query: String,
    onQuery: (String) -> Unit,
    searchResults: Lookup,
    onPick: (Card) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScanThumb(photo, Modifier.width(90.dp))
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(R.string.scan_pick_match), style = MaterialTheme.typography.titleMedium)
                }
            }
            if (candidates.isNotEmpty()) item {
                Column(Modifier.padding(horizontal = 16.dp)) { SectionLabel(R.string.printing) }
                PrintingCarousel(candidates, selectedId, onPick)
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    SectionLabel(R.string.wrong_card)
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQuery,
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            when (val r = searchResults) {
                Lookup.Idle -> Unit
                Lookup.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
                is Lookup.Error -> item { Text(lookupErrorText(r.slowDownSeconds), Modifier.padding(16.dp)) }
                is Lookup.Found -> if (searchResults.cards.isEmpty()) {
                    item { Text(stringResource(R.string.search_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else items(searchResults.cards, key = { "s" + it.printingId }) { c ->
                    CardRow(
                        imageModel = c.images.small,
                        name = c.printedName ?: c.name,
                        setCode = c.setCode,
                        setName = c.setName,
                        collectorNumber = c.collectorNumber,
                        condition = Condition.NEAR_MINT,
                        finish = c.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL,
                        languageCode = c.lang.code,
                        quantity = null,
                        priceText = null,
                        onClick = { onPick(c) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}
