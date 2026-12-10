package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.feature.finishLabel
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.scan.RecognitionResult
import app.tcgcollectiontracker.feature.CopyOptions
import app.tcgcollectiontracker.feature.CopyOptionsEditor
import app.tcgcollectiontracker.feature.PrintingCarousel
import app.tcgcollectiontracker.feature.SectionLabel
import app.tcgcollectiontracker.ui.components.CardRow
import app.tcgcollectiontracker.ui.components.FlipCard
import coil3.compose.AsyncImage
import app.tcgcollectiontracker.ui.theme.VaultColors
import kotlin.math.roundToInt

/** Shown while the scan is being read. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecognizingScreen(front: Bitmap, onBack: () -> Unit) {
    Scaffold(topBar = { ScanTopBar(onBack) }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScanThumb(front, Modifier.fillMaxWidth(0.55f))
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.scan_reading), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** What the scan matched: the candidates, best first. Tapping one picks it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanResultScreen(
    front: Bitmap,
    result: RecognitionResult?,
    onPick: (Card) -> Unit,
    onRetake: () -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(topBar = { ScanTopBar(onBack) }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    ScanThumb(front, Modifier.width(110.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        val read = listOfNotNull(
                            result?.readName,
                            result?.readInfo?.let { i -> listOfNotNull(i.setCode, i.collectorNumber?.let { "#$it" }, i.langCode?.uppercase()).joinToString(" ") }
                                ?.takeIf { it.isNotBlank() },
                        )
                        Text(stringResource(R.string.scan_read_label), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(read.joinToString("\n").ifEmpty { "—" }, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        when {
                            result == null -> Text(stringResource(R.string.search_error), color = MaterialTheme.colorScheme.error)
                            result.candidates.isEmpty() -> Text(stringResource(R.string.scan_no_match), color = VaultColors.Warning)
                            result.needsReview -> ReviewBadge()
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onRetake) { Text(stringResource(R.string.retake)) }
                            OutlinedButton(onClick = onSearch) { Text(stringResource(R.string.scan_search)) }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
            items(result?.candidates.orEmpty(), key = { it.card.printingId }) { c ->
                CardRow(
                    imageModel = c.card.images.small,
                    name = c.card.printedName ?: c.card.name,
                    setCode = c.card.setCode,
                    setName = c.card.setName,
                    collectorNumber = c.card.collectorNumber,
                    condition = Condition.NEAR_MINT,
                    finish = c.card.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL,
                    finishLabel = stringResource(finishLabel(c.card.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL, c.card.game)).lowercase(),
                    languageCode = c.card.lang.code,
                    quantity = null,
                    priceText = "${(c.confidence * 100).roundToInt()}%",
                    onClick = { onPick(c.card) },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

/**
 * The confirm popup for a scan: the user's photos (tap to see the back) next to the matched
 * printing, the other likely printings to switch to, and the copy details. Nothing is saved
 * until the [confirmButton] is used; [note] can add a line about the chosen copy (e.g. that it
 * was scanned already). Also used to edit a card in the continuous scan's review.
 */
@Composable
fun ScanConfirmDialog(
    front: Bitmap,
    back: Bitmap?,
    card: Card,
    alternatives: List<Card>,
    needsReview: Boolean,
    error: Boolean,
    onPick: (Card) -> Unit,
    onSearch: () -> Unit,
    onDismiss: () -> Unit,
    confirmButton: @Composable (CopyOptions) -> Unit,
    dismissButton: @Composable () -> Unit = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    title: String = stringResource(R.string.confirm_add_title),
    initialOptions: CopyOptions? = null,
    note: (CopyOptions) -> String? = { null },
) {
    fun defaults(c: Card) = CopyOptions(c.lang, Condition.NEAR_MINT, if (Finish.NONFOIL in c.finishes) Finish.NONFOIL else c.finishes.minBy { it.ordinal }, 1)
    var options by remember { mutableStateOf(initialOptions ?: defaults(card)) }
    // A different printing may come in another language or without the chosen finish.
    var shownPrinting by remember { mutableStateOf(card.printingId) }
    LaunchedEffect(card.printingId) {
        if (card.printingId == shownPrinting) return@LaunchedEffect
        shownPrinting = card.printingId
        options = options.copy(
            language = card.lang,
            finish = if (options.finish in card.finishes) options.finish else defaults(card).finish,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        FlipCard(
                            front = front,
                            back = back,
                            contentDescription = stringResource(R.string.scan_your_scan),
                            noBackLabel = stringResource(R.string.card_back_missing),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(stringResource(R.string.scan_your_scan), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(
                            model = card.images.normal,
                            contentDescription = card.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().aspectRatio(63f / 88f).clip(RoundedCornerShape(12.dp)),
                        )
                        Text(stringResource(R.string.scan_match), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(card.printedName ?: card.name, style = MaterialTheme.typography.titleMedium)
                Text("${card.setName} (${card.setCode}) #${card.collectorNumber}", style = MaterialTheme.typography.bodySmall)
                if (needsReview) { Spacer(Modifier.height(6.dp)); ReviewBadge() }
                // Near the top so it's seen without scrolling; it follows the details picked below.
                note(options)?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
                if (alternatives.size > 1) {
                    SectionLabel(R.string.scan_other_printings)
                    PrintingCarousel(alternatives, card.printingId, onPick, Modifier.fillMaxWidth())
                }
                TextButton(onClick = onSearch, contentPadding = PaddingValues(0.dp)) { Text(stringResource(R.string.wrong_card)) }
                CopyOptionsEditor(options, card.finishes, card.game) { options = it }
                if (error) Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { confirmButton(options) },
        dismissButton = dismissButton,
    )
}

@Composable
fun ReviewBadge(modifier: Modifier = Modifier) {
    Surface(color = VaultColors.Warning.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp), modifier = modifier) {
        Text(
            stringResource(R.string.scan_needs_review),
            color = VaultColors.Warning,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun ScanThumb(bitmap: Bitmap, modifier: Modifier = Modifier) {
    Image(
        bitmap.asImageBitmap(), null,
        modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height).clip(RoundedCornerShape(8.dp)),
        contentScale = ContentScale.Crop,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanTopBar(onBack: () -> Unit) {
    TopAppBar(
        title = { Text(stringResource(R.string.scan)) },
        navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
    )
}
