package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.feature.finishLabel
import app.tcgcollectiontracker.lookupErrorText
import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.feature.PrintingCarousel
import app.tcgcollectiontracker.feature.SectionLabel
import app.tcgcollectiontracker.feature.scan.ScanViewModel.Lookup
import app.tcgcollectiontracker.ui.components.CardRow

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
                        finishLabel = stringResource(finishLabel(c.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL, c.game)).lowercase(),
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
