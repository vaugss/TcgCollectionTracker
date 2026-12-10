package app.tcgcollectiontracker.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import app.tcgcollectiontracker.domain.game.SymbolBadge
import app.tcgcollectiontracker.domain.model.SymbolText
import coil3.compose.AsyncImage

/**
 * Running text, such as a card's rules, with each {symbol} drawn inside the line ("{T}: Add
 * {C}{C}."), so the paragraph wraps like plain text: as its image from [symbolUrl], else as a
 * small disc from [symbolBadge], else as its bracketed text. Reminder text in parentheses is in
 * italics, as printed. [symbolName] gives each symbol the words a screen reader says ("tap").
 */
@Composable
fun SymbolParagraph(
    text: String,
    symbolUrl: (String) -> String?,
    symbolName: (String) -> String,
    modifier: Modifier = Modifier,
    symbolBadge: (String) -> SymbolBadge? = { null },
    style: TextStyle = LocalTextStyle.current,
) {
    val parts = remember(text) { SymbolText.parse(text) }
    val tokens = parts.filterIsInstance<SymbolText.Part.Symbol>().map { it.token }.distinct()
    val urls = tokens.associateWith(symbolUrl)
    val badges = tokens.filter { urls[it] == null }.associateWith(symbolBadge)
    fun drawn(token: String) = urls[token] != null || badges[token] != null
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
                    if (drawn(part.token)) {
                        val next = parts.getOrNull(i + 1)
                        appendInlineContent(part.token, symbolName(part.token) + if (next is SymbolText.Part.Symbol) ", " else "")
                    }
                    else append("{${part.token}}")
            }
        }
    }
    val inline = tokens.filter(::drawn).associateWith { token ->
        InlineTextContent(Placeholder(1.05.em, 1.05.em, PlaceholderVerticalAlign.TextCenter)) {
            val url = urls[token]
            if (url != null) AsyncImage(model = url, contentDescription = symbolName(token))
            else Badge(badges.getValue(token)!!, symbolName(token))
        }
    }
    Text(annotated, modifier, style = style, inlineContent = inline)
}

@Composable
private fun Badge(badge: SymbolBadge, description: String) {
    BoxWithConstraints(
        Modifier.fillMaxSize().background(Color(badge.color), CircleShape).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        // The mark takes most of the disc, whatever the text size around it.
        val size = with(LocalDensity.current) { (maxHeight * 0.68f).toSp() }
        Text(
            badge.label,
            color = Color(badge.textColor),
            fontWeight = FontWeight.Bold,
            style = TextStyle(fontSize = size, lineHeight = size, platformStyle = PlatformTextStyle(includeFontPadding = false)),
        )
    }
}

private inline fun AnnotatedString.Builder.withStyle(style: SpanStyle, block: AnnotatedString.Builder.() -> Unit) {
    val i = pushStyle(style)
    block()
    pop(i)
}
