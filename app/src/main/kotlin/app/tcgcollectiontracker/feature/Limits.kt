package app.tcgcollectiontracker.feature

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.limits.LimitExceededException
import app.tcgcollectiontracker.domain.limits.LimitExceededException.Limit
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.limits.TextInput
import java.text.NumberFormat

fun formatCount(n: Int): String = NumberFormat.getIntegerInstance().format(n)

/** What to tell the user when cards don't fit. */
@Composable
fun limitText(e: LimitExceededException): String = when (e.limit) {
    Limit.COLLECTION_COPIES ->
        if (e.room > 0) stringResource(R.string.limit_collection, formatCount(Limits.COLLECTION_COPIES), formatCount(e.room))
        else stringResource(R.string.limit_collection_full, formatCount(Limits.COLLECTION_COPIES))
    Limit.GAME_COPIES ->
        if (e.room > 0) stringResource(R.string.limit_game, formatCount(Limits.GAME_COPIES), formatCount(e.room))
        else stringResource(R.string.limit_game_full, formatCount(Limits.GAME_COPIES))
    Limit.STACK_QUANTITY -> stringResource(R.string.limit_stack, formatCount(Limits.STACK_QUANTITY), formatCount(e.room))
}

/** Explains a limit that was reached; nothing when [error] is null. */
@Composable
fun LimitDialog(error: LimitExceededException?, onDismiss: () -> Unit) {
    if (error == null) return
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.limit_title)) },
        text = { Text(limitText(error)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.ok)) } },
    )
}

/** The text a field keeps as the user types: cleaned and cut at [max] characters. */
fun limited(text: String, max: Int): String = TextInput.typing(text, max)

/** Says the field is full once it holds [max] characters. */
fun limitSupportingText(value: String, max: Int): (@Composable () -> Unit)? =
    if (value.length >= max) ({ Text(stringResource(R.string.text_limit, max)) }) else null

/** The card search field: at most [Limits.SEARCH] characters, cleaned while typing. */
@Composable
fun CardSearchField(value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(limited(it, Limits.SEARCH)) },
        placeholder = { Text(stringResource(R.string.search_hint)) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        supportingText = limitSupportingText(value, Limits.SEARCH),
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}
