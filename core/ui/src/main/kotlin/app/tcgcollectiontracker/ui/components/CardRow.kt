package app.tcgcollectiontracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.ui.theme.VaultColors
import coil3.compose.AsyncImage

/** One line of the collection list: thumbnail, name, edition, condition and price. */
@Composable
fun CardRow(
    imageModel: Any?,
    name: String,
    setCode: String,
    setName: String,
    collectorNumber: String,
    condition: Condition,
    finish: Finish,
    languageCode: String,
    /** Copies owned; null for search results, where there is no quantity yet. */
    quantity: Int?,
    priceText: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** What the card's game calls [finish] ("holo", "rainbow foil"); its name by default. */
    finishLabel: String? = null,
    /** Shown after the name, e.g. the mana cost. */
    nameDecoration: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 44.dp, height = 62.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (quantity != null) {
                    Text("${quantity}x ", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                Text(
                    name,
                    Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (nameDecoration != null) {
                    Spacer(Modifier.width(8.dp))
                    nameDecoration()
                }
            }
            Text(
                "$setCode · $setName · #$collectorNumber",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Chip(condition.code)
                Chip(languageCode.uppercase())
                if (finish != Finish.NONFOIL) Chip(finishLabel ?: finish.name.lowercase(), VaultColors.Foil)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            priceText ?: "—",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (priceText != null) VaultColors.Positive else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun Chip(text: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = tint,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
