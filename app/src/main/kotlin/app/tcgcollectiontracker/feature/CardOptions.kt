package app.tcgcollectiontracker.feature

import app.tcgcollectiontracker.domain.limits.Limits
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang

/** What the user picks for a physical copy. Shared by the add and edit flows. */
data class CopyOptions(
    val language: Lang,
    val condition: Condition,
    val finish: Finish,
    val quantity: Int,
)

@Composable
fun CopyOptionsEditor(
    options: CopyOptions,
    availableFinishes: Set<Finish>,
    game: GameId?,
    onChange: (CopyOptions) -> Unit,
) {
    Column {
        SectionLabel(R.string.language)
        ChipRow(Lang.entries.filter { it != Lang.OTHER }, options.language, { it.code.uppercase() }) { onChange(options.copy(language = it)) }
        SectionLabel(R.string.condition)
        ChipRow(Condition.entries, options.condition, { it.code }) { onChange(options.copy(condition = it)) }
        SectionLabel(R.string.finish)
        val finishNames = Finish.entries.associateWith { stringResource(finishLabel(it, game)) }
        ChipRow(availableFinishes.sortedBy { it.ordinal }, options.finish, { finishNames.getValue(it) }) { onChange(options.copy(finish = it)) }
        SectionLabel(R.string.quantity)
        QuantityStepper(options.quantity, onChange = { onChange(options.copy(quantity = it)) })
    }
}

/** − n + control. [onChange] receives the new value; values below [min] are not offered. */
@Composable
fun QuantityStepper(quantity: Int, onChange: (Int) -> Unit, min: Int = 1, max: Int = Limits.STACK_QUANTITY) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { if (quantity > min) onChange(quantity - 1) }, enabled = quantity > min) { Text("−") }
        Text("$quantity", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleMedium)
        OutlinedButton(onClick = { if (quantity < max) onChange(quantity + 1) }, enabled = quantity < max) { Text("+") }
    }
}

@Composable
fun SectionLabel(res: Int) {
    Text(
        stringResource(res),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
    )
}

@Composable
fun <T> ChipRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { o ->
            FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
        }
    }
}
