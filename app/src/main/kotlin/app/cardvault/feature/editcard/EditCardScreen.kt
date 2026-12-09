package app.cardvault.feature.editcard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.cardvault.R
import app.cardvault.domain.model.Card
import app.cardvault.domain.model.Condition
import app.cardvault.domain.model.Finish
import app.cardvault.feature.CopyOptionsEditor
import app.cardvault.feature.SectionLabel
import app.cardvault.feature.editcard.EditCardViewModel.Lookup
import app.cardvault.ui.components.CardRow
import coil3.compose.AsyncImage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditCardScreen(onDone: () -> Unit, vm: EditCardViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val searchResults by vm.searchResults.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.edit_card)) },
                navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                    if (state.error) {
                        Text(stringResource(R.string.save_error), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                    }
                    Button(
                        onClick = { vm.save(onDone) },
                        enabled = state.card != null && !state.saving,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.save)) }
                }
            }
        },
    ) { padding ->
        val card = state.card
        val options = state.options
        if (card == null || options == null) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { CircularProgressIndicator() }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { SelectedCard(card) }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) { SectionLabel(R.string.printing) }
                Printings(state.printings, card.printingId, onPick = vm::pick, onRetry = vm::retryPrintings)
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    CopyOptionsEditor(options, card.finishes, vm::setOptions)
                    SectionLabel(R.string.wrong_card)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { vm.query.value = it },
                        placeholder = { Text(stringResource(R.string.search_hint)) },
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            when (val r = searchResults) {
                Lookup.Idle -> Unit
                Lookup.Loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
                Lookup.Error -> item { Text(stringResource(R.string.search_error), Modifier.padding(16.dp)) }
                is Lookup.Found -> if (r.cards.isEmpty()) {
                    item { Text(stringResource(R.string.search_empty), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                } else items(r.cards, key = { "s" + it.printingId }) { result ->
                    CardRow(
                        imageModel = result.images.small,
                        name = result.printedName ?: result.name,
                        setCode = result.setCode,
                        setName = result.setName,
                        collectorNumber = result.collectorNumber,
                        condition = Condition.NEAR_MINT,
                        finish = result.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL,
                        languageCode = result.lang.code,
                        quantity = null,
                        priceText = null,
                        onClick = { vm.pick(result) },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}

@Composable
private fun SelectedCard(card: Card) {
    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(
            model = card.images.normal,
            contentDescription = card.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.width(110.dp).aspectRatio(63f / 88f).clip(RoundedCornerShape(6.dp)),
        )
        Spacer(Modifier.width(16.dp))
        Column {
            Text(card.printedName ?: card.name, style = MaterialTheme.typography.titleLarge)
            Text("${card.setName} (${card.setCode})", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("#${card.collectorNumber} · ${card.lang.code.uppercase()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Printings(lookup: Lookup, selectedId: String, onPick: (Card) -> Unit, onRetry: () -> Unit) {
    when (lookup) {
        Lookup.Idle -> Unit
        Lookup.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        Lookup.Error -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.search_error), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
        is Lookup.Found -> LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(lookup.cards, key = { it.printingId }) { p ->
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
                        "${p.setCode} #${p.collectorNumber}",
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
}
