package app.tcgcollectiontracker.feature.collections

import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.feature.limitSupportingText
import app.tcgcollectiontracker.feature.limited
import androidx.compose.material.icons.filled.BarChart

import androidx.compose.material.icons.filled.AccountCircle
import app.tcgcollectiontracker.feature.account.SyncStatusIcon
import app.tcgcollectiontracker.feature.ExportMenuItems
import app.tcgcollectiontracker.feature.backup.BackupMenuItems
import app.tcgcollectiontracker.feature.backup.rememberBackupActions
import app.tcgcollectiontracker.feature.exportFileName
import app.tcgcollectiontracker.feature.rememberExportPicker
import app.tcgcollectiontracker.domain.export.ExportFormat
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.GameId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionsScreen(
    onOpen: (String) -> Unit,
    onAccount: (() -> Unit)?,
    onGameDashboard: (GameId) -> Unit,
    vm: CollectionsViewModel = hiltViewModel(),
) {
    val groups by vm.groups.collectAsStateWithLifecycle()
    val pendingDelete by vm.pendingDelete.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val exported = stringResource(R.string.export_all_done)
    val exportFailed = stringResource(R.string.export_all_failed)
    val exportTo = rememberExportPicker { format, uri ->
        vm.exportAll(format, { context.contentResolver.openOutputStream(uri) }) { ok ->
            scope.launch { snackbar.showSnackbar(if (ok) exported else exportFailed) }
        }
    }
    val allName = stringResource(R.string.export_all_file_name)
    val backup = rememberBackupActions(snackbar)

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.collections_title)) },
                actions = {
                    val syncStatus by vm.syncStatus.collectAsStateWithLifecycle()
                    if (onAccount != null) SyncStatusIcon(syncStatus, Modifier.padding(end = 4.dp))
                    if (onAccount != null) IconButton(onClick = onAccount) {
                        Icon(Icons.Default.AccountCircle, stringResource(R.string.account_title))
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.more_options)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            ExportMenuItems(
                                enabled = !groups.isNullOrEmpty(),
                                labelFor = { f -> EXPORT_ALL_LABELS.getValue(f) },
                            ) { format ->
                                menu = false
                                exportTo(format, exportFileName(allName, format))
                            }
                            HorizontalDivider()
                            BackupMenuItems(backup) { menu = false }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { creating = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text(stringResource(R.string.new_collection)) },
            )
        },
    ) { padding ->
        val data = groups
        when {
            data == null -> Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            data.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), Alignment.Center) {
                Text(stringResource(R.string.collections_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
                data.forEach { (game, collections) ->
                    item(key = "header-$game") {
                        // The game's name, with its dashboard across all its collections.
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                vm.gameName(game).uppercase(),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (vm.isSupported(game)) {
                                IconButton(onClick = { onGameDashboard(game) }) {
                                    Icon(
                                        Icons.Default.BarChart,
                                        stringResource(R.string.dashboard_for, vm.gameName(game)),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    items(collections, key = { it.id }) { c ->
                        ListItem(
                            headlineContent = { Text(c.name) },
                            trailingContent = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    var menu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { menu = true }) {
                                            Icon(Icons.Default.MoreVert, stringResource(R.string.more_options))
                                        }
                                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                            DropdownMenuItem(
                                                text = { Text(stringResource(R.string.delete_collection)) },
                                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                                onClick = { menu = false; vm.askDelete(c) },
                                            )
                                        }
                                    }
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                                }
                            },
                            modifier = Modifier.clickable { onOpen(c.id) },
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    }
                }
            }
        }
    }

    pendingDelete?.let { p ->
        DeleteCollectionDialog(p.collection.name, p.cardCount, onConfirm = vm::confirmDelete, onDismiss = vm::cancelDelete)
    }

    if (creating) {
        NewCollectionDialog(
            gameName = vm::gameName,
            isSupported = vm::isSupported,
            onDismiss = { creating = false },
            onCreate = { name, game -> vm.create(name, game); creating = false },
        )
    }
}

@Composable
private fun NewCollectionDialog(
    gameName: (GameId) -> String,
    isSupported: (GameId) -> Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, GameId) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var game by remember { mutableStateOf(GameId.MTG) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_collection)) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = limited(it, Limits.COLLECTION_NAME) },
                    label = { Text(stringResource(R.string.collection_name)) },
                    supportingText = limitSupportingText(name, Limits.COLLECTION_NAME),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.game), style = MaterialTheme.typography.labelSmall)
                GameId.entries.forEach { g ->
                    val enabled = isSupported(g)
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = game == g, enabled = enabled, onClick = { game = g }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = game == g, onClick = null, enabled = enabled)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (enabled) gameName(g) else "${gameName(g)} (${stringResource(R.string.coming_soon)})",
                            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(name, game) }, enabled = name.isNotBlank()) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

private val EXPORT_ALL_LABELS = mapOf(
    ExportFormat.CSV to R.string.export_all_csv,
    ExportFormat.XLSX to R.string.export_all_xlsx,
    ExportFormat.JSON to R.string.export_all_json,
)
