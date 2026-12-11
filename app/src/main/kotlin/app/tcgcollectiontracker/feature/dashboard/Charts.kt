package app.tcgcollectiontracker.feature.dashboard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Chart colors. Categorical slots in a fixed order (never cycled), checked for contrast on the
 * app's dark surfaces; a single series uses slot 1. "Other" is grey, so it never reads as a category.
 */
object ChartColors {
    val Categorical = listOf(
        Color(0xFF338CED), Color(0xFFE76624), Color(0xFF00A888), Color(0xFFD28E05),
        Color(0xFFE24D8B), Color(0xFF0AAC23), Color(0xFF9887EF), Color(0xFFEB6263),
    )
    val Single = Categorical.first()
    val Other = Color(0xFF6B7280)
    /** Most parts a part-to-whole chart shows; the rest goes into one grey part. */
    const val MAX_PARTS = 6
}

/** "62 %" in the device's way of writing percentages. */
fun percent(share: Double): String = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 0 }.format(share)

/** One bar: its label, an optional leading symbol, and its value. */
data class BarItem(
    val label: String,
    val value: Long,
    val leading: (@Composable () -> Unit)? = null,
    /** "Other" and "none" bars are grey, so they don't read as one more group. */
    val muted: Boolean = false,
)

/**
 * Thin horizontal bars in one hue, each anchored at the left with rounded ends, its count
 * printed at its end in the text color. No grid or axis. Tapping a bar shows its exact count and
 * share under the chart; each bar is also read out by TalkBack.
 */
@Composable
fun BarChart(
    bars: List<BarItem>,
    countText: @Composable (Long) -> String,
    modifier: Modifier = Modifier,
    color: Color = ChartColors.Single,
    labelWidth: Dp = 120.dp,
) {
    if (bars.isEmpty()) return
    val max = bars.maxOf { it.value }.coerceAtLeast(1L)
    val total = bars.sumOf { it.value }.coerceAtLeast(1L)
    var selected by remember(bars) { mutableStateOf<Int?>(null) }
    // When some bars have a symbol, the others keep its room so the labels line up.
    val anyLeading = bars.any { it.leading != null }
    Column(modifier) {
        bars.forEachIndexed { i, bar ->
            val description = "${bar.label}: ${countText(bar.value)} (${percent(bar.value.toDouble() / total)})"
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { selected = if (selected == i) null else i }
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.width(labelWidth), verticalAlignment = Alignment.CenterVertically) {
                    when {
                        bar.leading != null -> { Box(Modifier.width(20.dp)) { bar.leading.invoke() }; Spacer(Modifier.width(6.dp)) }
                        anyLeading -> Spacer(Modifier.width(26.dp))
                    }
                    Text(
                        bar.label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                // The bar takes its share of the room left after the count printed at its end.
                BoxWithConstraints(Modifier.weight(1f)) {
                    val fraction = bar.value.toFloat() / max
                    val room = (maxWidth - 44.dp).coerceAtLeast(0.dp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .width((room * fraction).coerceAtLeast(4.dp))
                                .height(10.dp)
                                .background(
                                    (if (bar.muted) ChartColors.Other else color).let { if (selected == null || selected == i) it else it.copy(alpha = 0.45f) },
                                    RoundedCornerShape(4.dp),
                                ),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            bar.value.toString(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (selected == i) FontWeight.SemiBold else FontWeight.Normal,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        selected?.let { i ->
            val bar = bars[i]
            Text(
                "${bar.label}: ${countText(bar.value)} (${percent(bar.value.toDouble() / total)})",
                Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** A plain two- or three-column table, the accessible form of a chart. */
@Composable
fun ChartTable(rows: List<List<String>>, modifier: Modifier = Modifier) {
    Column(modifier) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 3.dp)) {
                row.forEachIndexed { i, cell ->
                    Text(
                        cell,
                        if (i == 0) Modifier.weight(1f) else Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (i == 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** One part of a whole: its label, share (0..1), value as text, and color. */
data class DonutPart(val label: String, val share: Double, val valueText: String, val color: Color)

/**
 * A donut of at most [ChartColors.MAX_PARTS] parts with small gaps between them, the selected
 * part's share and value in the middle (the first part's by default), and a legend naming every
 * part with its share. Tapping a part or its legend line selects it.
 */
@Composable
fun DonutChart(parts: List<DonutPart>, description: String, modifier: Modifier = Modifier) {
    if (parts.isEmpty()) return
    var selected by remember(parts) { mutableStateOf(0) }
    val gapDegrees = 1.6f
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().height(200.dp).semantics { contentDescription = description },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier.size(180.dp).pointerInput(parts) {
                    detectTapGestures { p ->
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = hypot(p.x - c.x, p.y - c.y)
                        if (r < size.width * 0.28f || r > size.width / 2f) return@detectTapGestures
                        // Angle clockwise from the top, as the parts are drawn.
                        var a = Math.toDegrees(atan2((p.y - c.y).toDouble(), (p.x - c.x).toDouble())) + 90
                        if (a < 0) a += 360
                        var start = 0.0
                        parts.forEachIndexed { i, part ->
                            val sweep = part.share * 360
                            if (a >= start && a < start + sweep) { selected = i; return@detectTapGestures }
                            start += sweep
                        }
                    }
                },
            ) {
                val stroke = size.minDimension * 0.18f
                val inset = stroke / 2
                var start = -90f
                parts.forEachIndexed { i, part ->
                    val sweep = (part.share * 360).toFloat()
                    val gap = if (parts.size > 1) gapDegrees.coerceAtMost(sweep / 2) else 0f
                    drawArc(
                        color = part.color,
                        startAngle = start + gap / 2,
                        sweepAngle = (sweep - gap).coerceAtLeast(0.1f),
                        useCenter = false,
                        topLeft = Offset(inset, inset),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = if (i == selected) stroke * 1.12f else stroke, cap = StrokeCap.Butt),
                    )
                    start += sweep
                }
            }
            val part = parts[selected]
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(100.dp)) {
                Text(percent(part.share), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                Text(part.valueText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Spacer(Modifier.height(8.dp))
        parts.forEachIndexed { i, part ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { selected = i }
                    .semantics(mergeDescendants = true) { contentDescription = "${part.label}: ${percent(part.share)}, ${part.valueText}" }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(10.dp).background(part.color, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(8.dp))
                Text(
                    part.label,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(percent(part.share), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.width(10.dp))
                Text(
                    part.valueText,
                    Modifier.widthIn(min = 64.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
