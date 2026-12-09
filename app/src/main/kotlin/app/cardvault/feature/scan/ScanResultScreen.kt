package app.cardvault.feature.scan

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.cardvault.R
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.scan.RecognitionResult
import app.cardvault.ui.components.CardRow
import app.cardvault.ui.theme.VaultColors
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
                        OutlinedButton(onClick = onRetake) { Text(stringResource(R.string.retake)) }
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
