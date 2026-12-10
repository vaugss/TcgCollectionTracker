package app.tcgcollectiontracker.feature

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.domain.model.Card
import coil3.compose.AsyncImage

/** A row of printings to pick from, the selected one outlined. */
@Composable
fun PrintingCarousel(
    cards: List<Card>,
    selectedId: String?,
    onPick: (Card) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(
        modifier,
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(cards, key = { it.printingId }) { p ->
            val selected = p.printingId == selectedId
            Column(
                Modifier.width(76.dp).clip(RoundedCornerShape(6.dp)).clickable { onPick(p) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = p.images.small,
                    contentDescription = "${p.setName} #${p.collectorNumber}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(63f / 88f)
                        .clip(RoundedCornerShape(5.dp))
                        .border(
                            BorderStroke(if (selected) 3.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
                            RoundedCornerShape(5.dp),
                        ),
                )
                Text(
                    "${p.setCode} #${p.collectorNumber}" + if (p.lang.code != "en") " ${p.lang.code.uppercase()}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
