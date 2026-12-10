package app.tcgcollectiontracker.domain.model

/** Card text with {symbols} in it, such as a mana cost "{1}{W}{U}", split into text and symbols. */
object SymbolText {
    sealed interface Part {
        data class Text(val text: String) : Part
        /** The text between the braces, e.g. "W" or "W/U". */
        data class Symbol(val token: String) : Part
    }

    private val symbol = Regex("""\{([^{}]+)\}""")

    fun parse(text: String): List<Part> = buildList {
        var last = 0
        for (m in symbol.findAll(text)) {
            if (m.range.first > last) add(Part.Text(text.substring(last, m.range.first)))
            add(Part.Symbol(m.groupValues[1]))
            last = m.range.last + 1
        }
        if (last < text.length) add(Part.Text(text.substring(last)))
    }
}
