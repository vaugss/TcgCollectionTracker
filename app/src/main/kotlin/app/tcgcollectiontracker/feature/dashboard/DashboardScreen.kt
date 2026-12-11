package app.tcgcollectiontracker.feature.dashboard

import app.tcgcollectiontracker.feature.plural
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.usecase.CollectionStats
import app.tcgcollectiontracker.feature.breakdownLabelRes
import app.tcgcollectiontracker.feature.collection.CurrencyChoice
import app.tcgcollectiontracker.feature.finishLabel
import app.tcgcollectiontracker.feature.groupLabel
import app.tcgcollectiontracker.ui.components.Chip
import app.tcgcollectiontracker.ui.components.SymbolTextView
import app.tcgcollectiontracker.ui.components.format
import app.tcgcollectiontracker.ui.theme.VaultColors
import coil3.compose.AsyncImage

/**
 * Figures and charts for one collection, or for every collection of a game: headline numbers,
 * cards per rarity, the most expensive cards, how concentrated the value is, the game's own
 * breakdowns and cards per set.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onBack: () -> Unit,
    onOpenCard: (collectionId: String, ownedId: String) -> Unit,
    vm: DashboardViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(state.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (state.wholeGame) stringResource(R.string.dashboard_all_collections) else stringResource(R.string.dashboard),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { padding ->
        val stats = state.stats
        when {
            stats == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            stats.copies == 0L -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), Alignment.Center) {
                Text(stringResource(R.string.dashboard_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val currencies = vm.currencies
                if (currencies.size > 1) item("currency") { CurrencyChoice(currencies, stats.currency, vm::setCurrency) }
                item("tiles") { Tiles(stats, priced = currencies.isNotEmpty()) }
                if (stats.unpricedCopies > 0 && currencies.isNotEmpty()) item("unpriced") {
                    Text(
                        pluralStringResource(R.plurals.unpriced_note, stats.unpricedCopies.plural(), stats.unpricedCopies, stats.currency),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                item("rarity") {
                    BarsSection(
                        stringResource(R.string.chart_rarity),
                        stats.byRarity.map { BarItem(groupLabel(it.key), it.copies, muted = it.key == CollectionStats.NONE) },
                    )
                }
                if (stats.mostExpensive.isNotEmpty()) item("expensive") {
                    Section(stringResource(R.string.most_expensive)) {
                        stats.mostExpensive.forEach { e ->
                            ExpensiveRow(e, vm.thumbnail(e), stats.currency) { onOpenCard(e.owned.collectionId, e.owned.id) }
                        }
                    }
                }
                if (stats.concentration.isNotEmpty()) item("concentration") { Concentration(stats) }
                stats.charts.filter { it.bars.isNotEmpty() }.forEach { chart ->
                    item(chart.id) {
                        val isSets = chart.id == "sets"
                        BarsSection(
                            breakdownLabelRes(chart.labelKey)?.let { stringResource(it) } ?: chart.labelKey,
                            chart.bars.map { bar ->
                                val label = if (isSets && bar.key != CollectionStats.OTHER && bar.key != CollectionStats.NONE) bar.key else groupLabel(bar.key)
                                val symbol = chart.symbols[bar.key]
                                BarItem(
                                    label, bar.copies,
                                    leading = symbol?.let { s -> { SymbolTextView(s, symbolUrl = vm::symbolUrl, symbolSize = 18.dp) } },
                                    muted = bar.key == CollectionStats.OTHER || bar.key == CollectionStats.NONE,
                                )
                            },
                            labelWidth = if (isSets) 150.dp else 120.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String, action: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.large, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                action?.invoke()
            }
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

/** A chart section that can switch to a table. */
@Composable
private fun ChartSection(title: String, chart: @Composable () -> Unit, table: @Composable () -> Unit) {
    var asTable by rememberSaveable(title) { mutableStateOf(false) }
    Section(title, action = {
        TextButton(onClick = { asTable = !asTable }) {
            Text(stringResource(if (asTable) R.string.show_as_chart else R.string.show_as_table), style = MaterialTheme.typography.labelSmall)
        }
    }) {
        if (asTable) table() else chart()
    }
}

@Composable
private fun BarsSection(title: String, bars: List<BarItem>, labelWidth: androidx.compose.ui.unit.Dp = 120.dp) {
    if (bars.isEmpty()) return
    val total = bars.sumOf { it.value }.coerceAtLeast(1)
    val copies: @Composable (Long) -> String = { pluralStringResource(R.plurals.copies_count, it.plural(), it) }
    ChartSection(
        title,
        chart = { BarChart(bars, copies, labelWidth = labelWidth) },
        table = { ChartTable(bars.map { listOf(it.label, it.value.toString(), percent(it.value.toDouble() / total)) }) },
    )
}

@Composable
private fun Tiles(stats: CollectionStats.Stats, priced: Boolean) {
    val none = stringResource(R.string.stat_no_value)
    val tiles = buildList {
        add(stringResource(R.string.stat_copies) to stats.copies.toString())
        add(stringResource(R.string.stat_unique) to stats.uniqueCards.toString())
        if (priced) {
            add(stringResource(R.string.stat_value) to (stats.total?.format() ?: none))
            add(stringResource(R.string.stat_average) to (stats.averagePerCopy?.format() ?: none))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {},
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** One of the most expensive cards: picture, name, set, condition, price of one and of the stack. */
@Composable
private fun ExpensiveRow(e: CollectionEntry, image: Any?, currency: String, onClick: () -> Unit) {
    val unit = e.priceIn(currency)?.price ?: return
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(width = 36.dp, height = 50.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.owned.quantity > 1) Text("${e.owned.quantity}x ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                Text(e.card.printedName ?: e.card.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                "${e.card.setCode} · ${e.card.setName} · #${e.card.collectorNumber}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                Chip(e.owned.condition.code)
                if (e.owned.finish != app.tcgcollectiontracker.domain.model.Finish.NONFOIL) {
                    Chip(stringResource(finishLabel(e.owned.finish, e.card.game)).lowercase(), VaultColors.Foil)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        // One copy: its price. Several: the stack's value, and what one copy is worth.
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.widthIn(max = 150.dp)) {
            Text((unit * e.owned.quantity).format(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (e.owned.quantity > 1) {
                Text(
                    stringResource(R.string.price_each, unit.format()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** How much of the value the most valuable cards hold: a headline, a donut with a legend, and the top tenth's share. */
@Composable
private fun Concentration(stats: CollectionStats.Stats) {
    val others = stringResource(R.string.all_others)
    val parts = stats.concentration.take(ChartColors.MAX_PARTS).mapIndexed { i, p ->
        DonutPart(
            label = p.entry?.let { it.card.printedName ?: it.card.name } ?: others,
            share = p.share,
            valueText = p.value.format(),
            color = if (p.entry == null) ChartColors.Other else ChartColors.Categorical[i],
        )
    }
    val headline = pluralStringResource(R.plurals.top_cards_share, stats.topCount, stats.topCount, percent(stats.topShare))
    ChartSection(
        stringResource(R.string.value_concentration),
        chart = {
            Column {
                // With every card among the top ones, the headline would only say "100 %".
                if (stats.concentration.any { it.entry == null }) {
                    Text(headline, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                }
                DonutChart(parts, description = headline + ". " + parts.joinToString("; ") { "${it.label} ${percent(it.share)}" })
                stats.topTenthShare?.let {
                    Text(
                        stringResource(R.string.top_tenth_share, percent(it)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        table = {
            Column {
                Text(headline, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                ChartTable(parts.map { listOf(it.label, it.valueText, percent(it.share)) })
                stats.topTenthShare?.let {
                    Text(stringResource(R.string.top_tenth_share, percent(it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
    )
}
