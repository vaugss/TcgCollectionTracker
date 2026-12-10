package app.tcgcollectiontracker.feature.scan

import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.feature.CopyOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanSessionTest {
    private fun card(id: String) = CardSnapshot(
        game = GameId.MTG, printingId = id, name = "Sol Ring", setCode = "cmm", setName = "Commander Masters",
        collectorNumber = id, finishes = setOf(Finish.NONFOIL, Finish.FOIL),
    )
    private val nm = CopyOptions(Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1)

    @Test fun `the same copy scanned twice is one row with quantity 2`() {
        var s = ScanSession<String>()
        s = s.add("photo1", card("a"), nm, emptyList()).first
        assertEquals(1, s.quantityOf(card("a"), nm))
        val (after, row) = s.add("photo2", card("a"), nm, emptyList())
        assertEquals(1, after.cards.size)
        assertEquals(2, row.options.quantity)
        assertEquals("photo1", row.photo)      // the first photo stays
        assertEquals(2, after.totalCards)
    }

    @Test fun `another printing, condition, language or finish is a new row`() {
        var s = ScanSession<String>()
        s = s.add("p", card("a"), nm, emptyList()).first
        s = s.add("p", card("b"), nm, emptyList()).first
        s = s.add("p", card("a"), nm.copy(condition = Condition.PLAYED), emptyList()).first
        s = s.add("p", card("a"), nm.copy(language = Lang.DE), emptyList()).first
        s = s.add("p", card("a"), nm.copy(finish = Finish.FOIL), emptyList()).first
        assertEquals(5, s.cards.size)
        assertNull(s.quantityOf(card("c"), nm))
    }

    @Test fun `an edit that makes two rows equal folds them into the earlier one`() {
        var s = ScanSession<String>()
        s = s.add("p1", card("a"), nm, emptyList()).first
        val played = s.add("p2", card("a"), nm.copy(condition = Condition.PLAYED, quantity = 2), emptyList())
        s = played.first
        val (after, kept) = s.update(played.second.id, card("a"), nm.copy(quantity = 2))
        assertEquals(listOf(0), after.cards.map { it.id })
        assertEquals(0, kept)
        assertEquals(3, after.cards.single().options.quantity)
    }

    @Test fun `an edit that changes nothing else keeps the row`() {
        var s = ScanSession<String>()
        s = s.add("p1", card("a"), nm, emptyList()).first
        val (after, kept) = s.update(0, card("b"), nm.copy(quantity = 4))
        assertEquals(0, kept)
        assertEquals("b", after.cards.single().card.printingId)
        assertEquals(4, after.totalCards)
        assertEquals(0, after.remove(0).cards.size)
    }
}
