package app.cardvault.feature.addcard

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cardvault.R
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.domain.model.Lang
import app.cardvault.feature.finishLabel
import app.cardvault.ui.components.CardRow
import app.cardvault.ui.components.FlipCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddCardScreen(onDone: () -> Unit, vm: AddCardViewModel = hiltViewModel()) {
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    var picked by remember { mutableStateOf<Card?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.add_card)) },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OutlinedTextField(
                value = query,
                onValueChange = { vm.query.value = it },
                placeholder = { Text(stringResource(R.string.search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
            when (val r = results) {
                AddCardViewModel.Results.Idle -> Unit
                AddCardViewModel.Results.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                AddCardViewModel.Results.Error -> Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.search_error))
                    TextButton(onClick = vm::retry) { Text(stringResource(R.string.retry)) }
                }
                is AddCardViewModel.Results.Found ->
                    if (r.cards.isEmpty()) {
                        Text(stringResource(R.string.search_empty), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else LazyColumn {
                        items(r.cards, key = { it.printingId }) { card ->
                            CardRow(
                                imageModel = card.images.small,
                                name = card.printedName ?: card.name,
                                setCode = card.setCode,
                                setName = card.setName,
                                collectorNumber = card.collectorNumber,
                                condition = Condition.NEAR_MINT,
                                finish = card.finishes.firstOrNull() ?: Finish.NONFOIL,
                                languageCode = card.lang.code,
                                quantity = 1,
                                priceText = null,
                                onClick = { picked = card },
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        }
                    }
            }
        }
    }

    picked?.let { card ->
        ConfirmAddDialog(
            card = card,
            onDismiss = { picked = null },
            onConfirm = { lang, cond, finish, qty -> vm.add(card, lang, cond, finish, qty) { picked = null; onDone() } },
        )
    }
}

/** The confirm step: same popup the scanner will use. Nothing is saved until the user taps Add. */
@Composable
fun ConfirmAddDialog(
    card: Card,
    onDismiss: () -> Unit,
    onConfirm: (Lang, Condition, Finish, Int) -> Unit,
) {
    var lang by remember { mutableStateOf(card.lang) }
    var condition by remember { mutableStateOf(Condition.NEAR_MINT) }
    var finish by remember { mutableStateOf(card.finishes.firstOrNull() ?: Finish.NONFOIL) }
    var quantity by remember { mutableIntStateOf(1) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.confirm_add_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlipCard(
                    front = card.images.normal,
                    back = card.images.backNormal,
                    contentDescription = card.name,
                    noBackLabel = stringResource(R.string.card_back_missing),
                    modifier = Modifier.fillMaxWidth(0.6f).align(Alignment.CenterHorizontally),
                )
                Spacer(Modifier.height(12.dp))
                Text(card.printedName ?: card.name, style = MaterialTheme.typography.titleMedium)
                Text("${card.setName} (${card.setCode}) #${card.collectorNumber}", style = MaterialTheme.typography.bodySmall)

                Label(R.string.language)
                ChipRow(Lang.entries.filter { it != Lang.OTHER }, lang, { it.code.uppercase() }) { lang = it }
                Label(R.string.condition)
                ChipRow(Condition.entries, condition, { it.code }) { condition = it }
                Label(R.string.finish)
                val finishNames = Finish.entries.associateWith { stringResource(finishLabel(it)) }
                ChipRow(card.finishes.sortedBy { it.ordinal }, finish, { finishNames.getValue(it) }) { finish = it }
                Label(R.string.quantity)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { if (quantity > 1) quantity-- }) { Text("−") }
                    Text("$quantity", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { quantity++ }) { Text("+") }
                }
            }
        },
        confirmButton = { Button(onClick = { onConfirm(lang, condition, finish, quantity) }) { Text(stringResource(R.string.add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Label(res: Int) {
    Text(
        stringResource(res),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}
