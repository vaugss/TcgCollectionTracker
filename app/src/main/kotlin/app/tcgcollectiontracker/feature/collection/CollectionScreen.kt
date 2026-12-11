package app.tcgcollectiontracker.feature.collection

import app.tcgcollectiontracker.feature.LimitDialog
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.platform.LocalContext
import app.tcgcollectiontracker.feature.collections.DeleteCollectionDialog
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.display
import app.tcgcollectiontracker.feature.QuantityStepper
import app.tcgcollectiontracker.feature.ExportMenuItems
import app.tcgcollectiontracker.feature.rememberExportPicker
import app.tcgcollectiontracker.feature.attributeLabel
import app.tcgcollectiontracker.feature.finishLabel
import app.tcgcollectiontracker.ui.components.CardRow
import app.tcgcollectiontracker.ui.components.FlipCard
import app.tcgcollectiontracker.ui.components.SymbolTextView
import app.tcgcollectiontracker.ui.components.SymbolParagraph
import app.tcgcollectiontracker.feature.rememberSymbolNames
import app.tcgcollectiontracker.ui.components.format
import app.tcgcollectiontracker.ui.theme.VaultColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionScreen(
    onBack: () -> Unit,
    onAddCard: () -> Unit,
    onScan: () -> Unit,
    onEditCard: (ownedId: String) -> Unit,
    onDashboard: () -> Unit,
    vm: CollectionViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val limit by vm.limit.collectAsStateWithLifecycle()
    LimitDialog(limit) { vm.limit.value = null }
    // Track the open card by id so the sheet shows live values (e.g. after a quantity change).
    var selectedId by rememberSaveable { mutableStateOf(vm.initialCard) }
    val selected = selectedId?.let { id -> state.entries?.firstOrNull { it.owned.id == id } }
    val snackbar = remember { SnackbarHostState() }
    val updatedText = state.lastRefreshCount?.let { stringResource(R.string.prices_updated, it) }

    LaunchedEffect(updatedText) {
        if (updatedText != null) { snackbar.showSnackbar(updatedText); vm.consumeRefreshMessage() }
    }

    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val exported = stringResource(R.string.export_done)
    val exportFailed = stringResource(R.string.export_failed)
    // The system file picker decides where the export goes.
    val exportTo = rememberExportPicker { format, uri ->
        vm.export(format, { context.contentResolver.openOutputStream(uri) }) { ok ->
            scope.launch { snackbar.showSnackbar(if (ok) exported else exportFailed) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(state.collection?.name.orEmpty()) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (state.refreshing) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp), strokeWidth = 2.dp)
                    } else if (vm.availableBrokers.isNotEmpty()) {
                        IconButton(onClick = vm::refresh) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.refresh_prices))
                        }
                    }
                    IconButton(onClick = onDashboard, enabled = state.collection != null) {
                        Icon(Icons.Default.BarChart, stringResource(R.string.dashboard))
                    }
                    Box {
                        val sortName = sortLabel(state.sort.key, vm.colorLabelKey, vm.costLabelKey)
                        val direction = stringResource(if (state.sort.descending) R.string.sort_descending else R.string.sort_ascending)
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, stringResource(R.string.sorted_by, sortName, direction))
                        }
                        SortMenu(sortMenu, state.sort, vm.sortKeys, vm.colorLabelKey, vm.costLabelKey, onDismiss = { sortMenu = false }) {
                            vm.sortBy(it); sortMenu = false
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            ExportMenuItems(enabled = state.collection != null) { format ->
                                menu = false
                                exportTo(format, vm.exportFileName(format))
                            }
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.delete_collection)) },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                enabled = state.collection != null,
                                onClick = { menu = false; confirmDelete = true },
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SmallFloatingActionButton(onClick = onAddCard) {
                    Icon(Icons.Default.Search, stringResource(R.string.add_card))
                }
                ExtendedFloatingActionButton(
                    onClick = onScan,
                    icon = { Icon(Icons.Default.CameraAlt, null) },
                    text = { Text(stringResource(R.string.scan)) },
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val entries = state.entries
        if (entries == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp, top = padding.calculateTopPadding())) {
            item { SummaryHeader(state, vm.currencies, vm::setCurrency, priced = vm.availableBrokers.isNotEmpty()) }
            items(entries, key = { it.owned.id }) { e ->
                CardRow(
                    imageModel = vm.thumbnail(e),
                    name = e.card.printedName ?: e.card.name,
                    setCode = e.card.setCode,
                    setName = e.card.setName,
                    collectorNumber = e.card.collectorNumber,
                    condition = e.owned.condition,
                    finish = e.owned.finish,
                    finishLabel = stringResource(finishLabel(e.owned.finish, e.card.game)).lowercase(),
                    languageCode = e.owned.language.code,
                    quantity = e.owned.quantity,
                    priceText = e.priceIn(state.currency)?.price?.format(),
                    onClick = { selectedId = e.owned.id },
                    nameDecoration = vm.headlineSymbols(e)?.let { cost ->
                        { SymbolTextView(cost, symbolUrl = { vm.symbolUrl(e, it) }, symbolSize = 15.dp) }
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
    }

    val collection = state.collection
    if (confirmDelete && collection != null) {
        DeleteCollectionDialog(
            collection.name,
            state.summary?.cardCount ?: 0L,
            onConfirm = { confirmDelete = false; vm.delete(onDone = onBack) },
            onDismiss = { confirmDelete = false },
        )
    }

    selected?.let { entry ->
        CardDetailSheet(
            entry, vm,
            onDismiss = { selectedId = null },
            onEdit = { selectedId = null; onEditCard(entry.owned.id) },
            onRemove = { vm.remove(entry); selectedId = null },
        )
    }
}

@Composable
private fun SummaryHeader(
    state: CollectionViewModel.UiState,
    currencies: List<String>,
    onCurrency: (String) -> Unit,
    /** False for a game no price source covers (Flesh and Blood): only the card count then. */
    priced: Boolean = true,
) {
    val summary = state.summary ?: return
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().padding(16.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            if (priced) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.total_value), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        summary.total?.format() ?: "—",
                        style = MaterialTheme.typography.titleLarge,
                        color = VaultColors.Positive,
                    )
                }
                if (currencies.size > 1) CurrencyChoice(currencies, state.currency, onCurrency)
            }
            if (priced) Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.cards_count, summary.cardCount), style = MaterialTheme.typography.bodySmall)
            if (priced && summary.unpricedCount > 0) {
                Text(
                    stringResource(R.string.unpriced_count, summary.unpricedCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = VaultColors.Warning,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CardDetailSheet(
    entry: CollectionEntry,
    vm: CollectionViewModel,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CardPicture(entry, vm)
            Spacer(Modifier.height(16.dp))
            Text(entry.card.printedName ?: entry.card.name, style = MaterialTheme.typography.titleLarge)
            if (entry.card.printedName != null) {
                Text(entry.card.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(12.dp))

            DetailLine(stringResource(R.string.edition), "${entry.card.setName} (${entry.card.setCode}) #${entry.card.collectorNumber}")
            DetailLine(stringResource(R.string.condition), entry.owned.condition.code)
            DetailLine(stringResource(R.string.language), entry.owned.language.code.uppercase())
            DetailLine(stringResource(R.string.finish), stringResource(finishLabel(entry.owned.finish, entry.card.game)))
            var confirmRemove by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.quantity), Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // min = 0 so "−" stays enabled at 1: dropping to zero asks to remove the card.
                QuantityStepper(entry.owned.quantity, min = 0, onChange = { q ->
                    if (q < 1) confirmRemove = true else vm.setQuantity(entry, q)
                })
            }
            if (confirmRemove) {
                AlertDialog(
                    onDismissRequest = { confirmRemove = false },
                    title = { Text(stringResource(R.string.remove_confirm_title)) },
                    text = { Text(stringResource(R.string.remove_confirm_text, entry.card.printedName ?: entry.card.name)) },
                    confirmButton = { TextButton(onClick = { confirmRemove = false; onRemove() }) { Text(stringResource(R.string.remove)) } },
                    dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            vm.priceLines(entry).forEach { (source, price) -> DetailLine(source, price) }

            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outline)
            val names = rememberSymbolNames(entry.card.game)
            vm.details(entry).forEach { (def, value) ->
                val label = attributeLabel(def.labelKey)?.let { stringResource(it) } ?: def.key
                if (def.renderAsSymbols) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SymbolTextView(
                            value.display(),
                            symbolUrl = { vm.symbolUrl(entry, it) },
                            modifier = Modifier.weight(1f),
                            symbolSize = 20.dp,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else if (def.textWithSymbols) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(label, Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SymbolParagraph(
                            value.display(),
                            symbolUrl = { vm.symbolUrl(entry, it) },
                            symbolName = names,
                            modifier = Modifier.weight(1f),
                            symbolBadge = { vm.symbolBadge(entry, it) },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                } else {
                    DetailLine(label, value.display())
                }
            }
            Spacer(Modifier.height(16.dp))
            vm.priceSource(entry)?.let { source ->
                Text(stringResource(R.string.prices_note, source), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = onEdit) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.edit))
                }
                OutlinedButton(onClick = onRemove) { Text(stringResource(R.string.remove)) }
            }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, Modifier.width(120.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Normal)
    }
}

/** Switches the list, the total and exports between the currencies there are prices in. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CurrencyChoice(currencies: List<String>, selected: String, onSelect: (String) -> Unit) {
    val label = stringResource(R.string.price_currency)
    SingleChoiceSegmentedButtonRow(Modifier.semantics { contentDescription = label }) {
        currencies.forEachIndexed { i, code ->
            SegmentedButton(
                selected = code == selected,
                onClick = { onSelect(code) },
                shape = SegmentedButtonDefaults.itemShape(i, currencies.size),
                icon = {},
            ) { Text(code) }
        }
    }
}

/**
 * The card's picture with buttons under it, each shown only when it does something: Flip (a back
 * to show: the user's scan of the back, or the second face of a double-faced card), Rotate (split,
 * aftermath and flip cards, as on Scryfall), and, for copies the user scanned, a switch between
 * their photo and the database's picture. Flip and Rotate act on whichever picture is shown.
 */
@Composable
private fun CardPicture(entry: CollectionEntry, vm: CollectionViewModel) {
    val hasScan = entry.owned.frontImagePath != null
    var showScan by remember(entry.owned.id) { mutableStateOf(hasScan) }
    var flipped by remember(entry.owned.id) { mutableStateOf(false) }
    var turned by remember(entry.owned.id) { mutableStateOf(false) }
    val front = if (showScan) vm.front(entry) else entry.card.images.normal
    val back = if (showScan) vm.back(entry) else entry.card.images.backNormal
    val turn = entry.card.images.turn

    FlipCard(
        front = front,
        back = back,
        contentDescription = entry.card.name,
        noBackLabel = stringResource(R.string.card_back_missing),
        flipped = flipped,
        onFlip = { flipped = !flipped; turned = false },
        turn = if (turned && !flipped) turn else 0,
        modifier = Modifier.fillMaxWidth(0.7f),
    )
    if (back == null && turn == 0 && !hasScan) return
    Spacer(Modifier.height(8.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), modifier = Modifier.fillMaxWidth()) {
        if (back != null) {
            AssistChip(
                onClick = { flipped = !flipped; turned = false },
                label = { Text(stringResource(R.string.card_flip)) },
                leadingIcon = { Icon(Icons.Default.Autorenew, null, Modifier.size(AssistChipDefaults.IconSize)) },
            )
        }
        if (turn != 0) {
            AssistChip(
                onClick = { turned = !turned; flipped = false },
                label = { Text(stringResource(R.string.card_rotate)) },
                leadingIcon = {
                    Icon(
                        if (turn < 0) Icons.AutoMirrored.Filled.RotateLeft else Icons.AutoMirrored.Filled.RotateRight,
                        null,
                        Modifier.size(AssistChipDefaults.IconSize),
                    )
                },
            )
        }
        if (hasScan) {
            AssistChip(
                onClick = { showScan = !showScan; flipped = false; turned = false },
                label = { Text(stringResource(if (showScan) R.string.card_show_database_image else R.string.card_show_my_photo)) },
                leadingIcon = {
                    Icon(if (showScan) Icons.Default.Image else Icons.Default.PhotoCamera, null, Modifier.size(AssistChipDefaults.IconSize))
                },
            )
        }
    }
}
