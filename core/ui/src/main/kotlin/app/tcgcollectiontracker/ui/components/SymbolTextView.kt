package app.tcgcollectiontracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.tcgcollectiontracker.domain.model.SymbolText
import coil3.compose.SubcomposeAsyncImage

/**
 * Draws text such as "{1}{W}{U}" with each {symbol} as a small image, the way the card prints it.
 * A symbol without an image (or one that fails to load) shows as its bracketed text.
 */
@Composable
fun SymbolTextView(
    text: String,
    symbolUrl: (String) -> String?,
    modifier: Modifier = Modifier,
    symbolSize: Dp = 18.dp,
    style: TextStyle = LocalTextStyle.current,
) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        SymbolText.parse(text).forEach { part ->
            when (part) {
                is SymbolText.Part.Text -> Text(part.text, style = style)
                is SymbolText.Part.Symbol -> {
                    val url = symbolUrl(part.token)
                    if (url == null) {
                        Text("{${part.token}}", style = style)
                    } else {
                        SubcomposeAsyncImage(
                            model = url,
                            contentDescription = part.token,
                            modifier = Modifier.size(symbolSize),
                            error = { Text("{${part.token}}", style = style) },
                        )
                    }
                }
            }
        }
    }
}
