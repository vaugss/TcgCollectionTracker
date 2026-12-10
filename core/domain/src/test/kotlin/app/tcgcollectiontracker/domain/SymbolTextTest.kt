package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.model.SymbolText
import app.tcgcollectiontracker.domain.model.SymbolText.Part.Symbol
import app.tcgcollectiontracker.domain.model.SymbolText.Part.Text
import kotlin.test.Test
import kotlin.test.assertEquals

class SymbolTextTest {
    @Test fun `splits rules text into text and symbols`() {
        assertEquals(listOf(Symbol("T"), Text(": Add "), Symbol("C"), Symbol("C"), Text(".")), SymbolText.parse("{T}: Add {C}{C}."))
    }

    @Test fun `adjacent symbols stay separate`() {
        assertEquals(listOf(Symbol("2"), Symbol("W"), Symbol("W")), SymbolText.parse("{2}{W}{W}"))
    }

    @Test fun `hybrid and Phyrexian symbols keep their slashes`() {
        assertEquals(
            listOf(Symbol("W/U"), Text(" "), Symbol("2/B"), Text(" "), Symbol("G/P"), Text(" "), Symbol("W/U/P"), Text(" "), Symbol("CHAOS")),
            SymbolText.parse("{W/U} {2/B} {G/P} {W/U/P} {CHAOS}"),
        )
    }

    @Test fun `unmatched or empty braces are plain text`() {
        assertEquals(listOf(Text("Pay {T or more")), SymbolText.parse("Pay {T or more"))
        assertEquals(listOf(Text("{} and {")), SymbolText.parse("{} and {"))
        assertEquals(listOf(Text("{"), Symbol("T"), Text("}")), SymbolText.parse("{{T}}"))
    }

    @Test fun `text without symbols is one part, empty text none`() {
        assertEquals(listOf(Text("Flying")), SymbolText.parse("Flying"))
        assertEquals(emptyList(), SymbolText.parse(""))
    }
}
