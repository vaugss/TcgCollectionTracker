package app.tcgcollectiontracker.ui.components

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.em
import app.tcgcollectiontracker.domain.model.SymbolText
import coil3.compose.AsyncImage

/**
 * Running text, such as a card's rules, with each {symbol} drawn as a small image inside the line
 * ("{T}: Add {C}{C}."), so the paragraph wraps like plain text. Reminder text in parentheses is in
 * italics, as printed. A symbol without an image stays as its bracketed text. [symbolName] gives
 * each image the words a screen reader says ("tap", "white mana").
 */
@Composable
fun SymbolParagraph(
    text: String,
    symbolUrl: (String) -> String?,
    symbolName: (String) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
) {
    val parts = remember(text) { SymbolText.parse(text) }
    val urls = parts.filterIsInstance<SymbolText.Part.Symbol>().map { it.token }.distinct().associateWith(symbolUrl)
    val annotated = buildAnnotatedString {
        var depth = 0
        for ((i, part) in parts.withIndex()) {
            when (part) {
                is SymbolText.Part.Text -> for (ch in part.text) {
                    if (ch == '(') depth++
                    if (depth > 0) withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(ch) } else append(ch)
                    if (ch == ')' && depth > 0) depth--
                }
                is SymbolText.Part.Symbol ->
                    // Read aloud, symbols side by side ({C}{C}) need a pause between them.
                    if (urls[part.token] != null) {
                        val next = parts.getOrNull(i + 1)
                        appendInlineContent(part.token, symbolName(part.token) + if (next is SymbolText.Part.Symbol) ", " else "")
                    }
                    else append("{${part.token}}")
            }
        }
    }
    val inline = urls.filterValues { it != null }.mapValues { (token, url) ->
        InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
            AsyncImage(model = url, contentDescription = symbolName(token))
        }
    }
    Text(annotated, modifier, style = style, inlineContent = inline)
}

private inline fun AnnotatedString.Builder.withStyle(style: SpanStyle, block: AnnotatedString.Builder.() -> Unit) {
    val i = pushStyle(style)
    block()
    pop(i)
}
