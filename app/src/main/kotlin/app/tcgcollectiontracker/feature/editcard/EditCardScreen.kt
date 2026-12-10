package app.tcgcollectiontracker.feature.editcard

import app.tcgcollectiontracker.feature.finishLabel
import app.tcgcollectiontracker.lookupErrorText
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.feature.CopyOptionsEditor
import app.tcgcollectiontracker.feature.PrintingCarousel
import app.tcgcollectiontracker.feature.SectionLabel
import app.tcgcollectiontracker.feature.editcard.EditCardViewModel.Lookup
import app.tcgcollectiontracker.ui.components.CardRow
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
                    CopyOptionsEditor(options, card.finishes, card.game, vm::setOptions)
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
                is Lookup.Error -> item { Text(lookupErrorText(r.slowDownSeconds), Modifier.padding(16.dp)) }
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
                        finishLabel = stringResource(finishLabel(result.finishes.minByOrNull { it.ordinal } ?: Finish.NONFOIL, result.game)).lowercase(),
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
        is Lookup.Error -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(lookupErrorText(lookup.slowDownSeconds), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
        is Lookup.Found -> PrintingCarousel(lookup.cards, selectedId, onPick)
    }
}
