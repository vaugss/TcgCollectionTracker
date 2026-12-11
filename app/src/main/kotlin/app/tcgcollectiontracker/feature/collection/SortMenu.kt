package app.tcgcollectiontracker.feature.collection

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.usecase.CardSort
import app.tcgcollectiontracker.domain.usecase.SortKey
import app.tcgcollectiontracker.feature.attributeLabel
import app.tcgcollectiontracker.feature.sortLabelRes

/** What a sort is called, with the game's own name for color and cost ("Ink", "Mana value"). */
@Composable
fun sortLabel(key: SortKey, colorLabelKey: String?, costLabelKey: String?): String = when (key) {
    SortKey.ADDED -> stringResource(R.string.sort_added)
    SortKey.NAME -> stringResource(R.string.sort_name)
    SortKey.SET -> stringResource(R.string.sort_set)
    SortKey.PRICE -> stringResource(R.string.sort_price)
    SortKey.RARITY -> stringResource(R.string.sort_rarity)
    SortKey.COLOR -> colorLabelKey?.let(::sortLabelRes)?.let { stringResource(it) } ?: stringResource(R.string.sort_color)
    SortKey.COST -> costLabelKey?.let { k -> sortLabelRes(k) ?: attributeLabel(k) }?.let { stringResource(it) } ?: stringResource(R.string.attr_cost)
}

/**
 * The sort choices: the current one checked, with an arrow for its direction. Picking it again
 * turns the order around; another starts in its most useful direction.
 */
@Composable
fun SortMenu(
    expanded: Boolean,
    current: CardSort,
    keys: List<SortKey>,
    colorLabelKey: String?,
    costLabelKey: String?,
    onDismiss: () -> Unit,
    onPick: (SortKey) -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        for (key in keys) {
            val selected = key == current.key
            DropdownMenuItem(
                text = { Text(sortLabel(key, colorLabelKey, costLabelKey)) },
                leadingIcon = { if (selected) Icon(Icons.Default.Check, null) },
                trailingIcon = {
                    if (selected) {
                        Icon(
                            if (current.descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                            stringResource(if (current.descending) R.string.sort_descending else R.string.sort_ascending),
                        )
                    }
                },
                onClick = { onPick(key) },
            )
        }
    }
}
