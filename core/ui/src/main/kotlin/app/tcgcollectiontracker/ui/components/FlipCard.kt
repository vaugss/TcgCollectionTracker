package app.tcgcollectiontracker.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.abs
import kotlin.math.sin

/** Card image that turns over in 3D when tapped, showing [back] (or a placeholder when there is none). */
@Composable
fun FlipCard(
    front: Any?,
    back: Any?,
    contentDescription: String,
    noBackLabel: String,
    modifier: Modifier = Modifier,
) {
    var flipped by remember { mutableStateOf(false) }
    FlipCard(front, back, contentDescription, noBackLabel, flipped, { flipped = !flipped }, modifier)
}

/**
 * Card image whose side the caller controls: [flipped] shows [back] (or [noBackLabel] when there
 * is none), turning over in 3D; tapping it calls [onFlip]. [turn] turns the card flat on the
 * table, clockwise in degrees, shrinking it while sideways so it still fits (Scryfall's
 * "Rotate", for split and flip cards).
 */
@Composable
fun FlipCard(
    front: Any?,
    back: Any?,
    contentDescription: String,
    noBackLabel: String,
    flipped: Boolean,
    onFlip: () -> Unit,
    modifier: Modifier = Modifier,
    turn: Int = 0,
) {
    val rotation by animateFloatAsState(if (flipped) 180f else 0f, tween(450), label = "flip")
    val turned by animateFloatAsState(turn.toFloat(), tween(450), label = "turn")
    val density = LocalDensity.current.density
    // Sideways, the card's long side must fit its short one.
    val sideways = abs(sin(Math.toRadians(turned.toDouble()))).toFloat()
    val scale = 1f - sideways * (1f - CARD_RATIO)

    Box(
        modifier
            .aspectRatio(CARD_RATIO)
            .graphicsLayer {
                rotationY = rotation
                rotationZ = turned
                scaleX = scale
                scaleY = scale
                cameraDistance = 12f * density
            }
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onFlip),
        contentAlignment = Alignment.Center,
    ) {
        if (rotation <= 90f) {
            AsyncImage(front, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }, contentAlignment = Alignment.Center) {
                if (back != null) {
                    AsyncImage(back, contentDescription, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text(noBackLabel, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Width over height of a trading card (63 × 88 mm). */
private const val CARD_RATIO = 63f / 88f
