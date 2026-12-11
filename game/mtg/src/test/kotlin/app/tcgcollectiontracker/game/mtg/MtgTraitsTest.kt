package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.GameId
import kotlin.test.Test
import kotlin.test.assertEquals

class MtgTraitsTest {
    private fun card(cost: String? = null, colors: List<String>? = null, type: String = "Instant") = CardSnapshot(
        GameId.MTG, "x", "x", setCode = "s", setName = "s", collectorNumber = "1",
        attributes = buildMap {
            cost?.let { put(MtgAttributes.MANA_COST, AttrValue.Text(it)) }
            colors?.let { put(MtgAttributes.COLORS, AttrValue.TextList(it)) }
            put(MtgAttributes.TYPE_LINE, AttrValue.Text(type))
        },
    )

    @Test fun `mana value counts generic, colored, hybrid and X like the rules do`() {
        assertEquals(4.0, MtgTraits.manaValue("{2}{W}{U}"))
        assertEquals(1.0, MtgTraits.manaValue("{X}{R}"))
        assertEquals(6.0, MtgTraits.manaValue("{2/W}{2/W}{2/W}"))
        assertEquals(2.0, MtgTraits.manaValue("{G/U}{B/P}"))
        assertEquals(3.0, MtgTraits.manaValue("{1}{U}{U} // {3}{U}{U}{U}"))
        assertEquals(0.0, MtgTraits.cost(card(type = "Land")))
    }

    @Test fun `colors in WUBRG, then multicolor, colorless and lands`() {
        assertEquals("blue", MtgTraits.colorGroup(card(colors = listOf("U"))))
        assertEquals("multicolor", MtgTraits.colorGroup(card(colors = listOf("W", "U"))))
        assertEquals("colorless", MtgTraits.colorGroup(card(colors = emptyList(), type = "Artifact")))
        assertEquals("land", MtgTraits.colorGroup(card(colors = emptyList(), type = "Land — Forest")))
        // A double-faced card's colors from its front's cost.
        assertEquals("green", MtgTraits.colorGroup(card(cost = "{1}{G} // {3}{U}")))
    }

    @Test fun `main type picks the most telling one`() {
        assertEquals("creature", MtgTraits.mainType(card(type = "Artifact Creature — Golem")))
        assertEquals("land", MtgTraits.mainType(card(type = "Legendary Land")))
        assertEquals("instant", MtgTraits.mainType(card(type = "Kindred Instant — Elf")))
    }
}
