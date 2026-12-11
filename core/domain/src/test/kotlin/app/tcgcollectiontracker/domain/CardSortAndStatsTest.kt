package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.*
import app.tcgcollectiontracker.domain.usecase.CardSort
import app.tcgcollectiontracker.domain.usecase.CardSorter
import app.tcgcollectiontracker.domain.usecase.CollectionStats
import app.tcgcollectiontracker.domain.usecase.SortKey
import java.time.Instant
import kotlin.test.*

class CardSortAndStatsTest {
    /** A game whose color is the "color" attribute and cost the "cost" attribute. */
    private val traits = object : GameTraits {
        override val colorOrder = listOf("white", "blue", "black")
        override val colorLabelKey = "sort_color"
        override val costLabelKey = "sort_mana_value"
        override val rarityOrder = listOf("common", "uncommon", "rare", "mythic")
        override fun colorGroup(card: Card) = (card.attributes["color"] as? AttrValue.Text)?.value
        override fun cost(card: Card) = (card.attributes["cost"] as? AttrValue.Number)?.value
        override val breakdowns = listOf(Breakdown("colors", "breakdown_colors", order = colorOrder) { colorGroup(it) })
    }

    private var seq = 0

    private fun entry(
        name: String, usd: Long? = null, qty: Int = 1, rarity: String? = "common", color: String? = null, cost: Double? = null,
        set: String = "AAA", number: String = "1", added: Long = 0, eur: Long? = null,
    ): CollectionEntry {
        val id = "o${++seq}"
        val attrs = buildMap<String, AttrValue> {
            color?.let { put("color", AttrValue.Text(it)) }
            cost?.let { put("cost", AttrValue.Number(it)) }
        }
        val card = CardSnapshot(GameId.MTG, "p$id", name, setCode = set, setName = "Set $set", collectorNumber = number, rarity = rarity, attributes = attrs)
        val prices = buildMap {
            usd?.let { put("tcgplayer", PriceQuote("tcgplayer", Money(it, "USD"), false, Instant.EPOCH)) }
            eur?.let { put("cardmarket", PriceQuote("cardmarket", Money(it, "EUR"), false, Instant.EPOCH)) }
        }
        return CollectionEntry(OwnedCard(id, "c", "p$id", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, qty, addedAt = Instant.ofEpochSecond(added)), card, prices)
    }

    private fun names(list: List<CollectionEntry>) = list.map { it.card.name }
    private fun sorted(entries: List<CollectionEntry>, key: SortKey, descending: Boolean = key.descendingByDefault) =
        names(CardSorter.sort(entries, CardSort(key, descending), "USD", traits))

    @Test fun `price sorts both ways, cards without a price last either way`() {
        val cards = listOf(entry("Cheap", usd = 10), entry("None"), entry("Dear", usd = 900), entry("Euro only", eur = 5000))
        assertEquals(listOf("Dear", "Cheap", "Euro only", "None"), sorted(cards, SortKey.PRICE, descending = true))
        assertEquals(listOf("Cheap", "Dear", "Euro only", "None"), sorted(cards, SortKey.PRICE, descending = false))
    }

    @Test fun `rarity follows the game's order, ties by name, unknown rarity with the rares`() {
        val cards = listOf(
            entry("b common"), entry("Mythic", rarity = "mythic"), entry("a common"), entry("Odd", rarity = "masterpiece"),
            entry("No rarity", rarity = null), entry("Rare", rarity = "Rare"),
        )
        assertEquals(listOf("Mythic", "Odd", "Rare", "a common", "b common", "No rarity"), sorted(cards, SortKey.RARITY))
        assertEquals(listOf("a common", "b common", "Odd", "Rare", "Mythic", "No rarity"), sorted(cards, SortKey.RARITY, descending = false))
    }

    @Test fun `color follows the game's order, then cost, and cost sorts both ways`() {
        val cards = listOf(
            entry("Black 1", color = "black", cost = 1.0), entry("White 3", color = "white", cost = 3.0),
            entry("Blue", color = "blue", cost = 2.0), entry("White 1", color = "white", cost = 1.0), entry("Land"),
        )
        assertEquals(listOf("White 1", "White 3", "Blue", "Black 1", "Land"), sorted(cards, SortKey.COLOR))
        assertEquals(listOf("Black 1", "White 1", "Blue", "White 3", "Land"), sorted(cards, SortKey.COST))
        assertEquals(listOf("White 3", "Blue", "Black 1", "White 1", "Land"), sorted(cards, SortKey.COST, descending = true))
    }

    @Test fun `set sorts collector numbers as numbers, name and date added work, same names keep set order`() {
        val cards = listOf(
            entry("Bolt", number = "10", added = 3), entry("Bolt", number = "9", added = 1), entry("Ace", set = "ZZZ", number = "2", added = 2),
        )
        assertEquals(listOf("Bolt" to "9", "Bolt" to "10", "Ace" to "2"),
            CardSorter.sort(cards, CardSort(SortKey.SET), "USD", traits).map { it.card.name to it.card.collectorNumber })
        assertEquals(listOf("Ace", "Bolt", "Bolt"), sorted(cards, SortKey.NAME))
        assertEquals(listOf("9", "10"), CardSorter.sort(cards, CardSort(SortKey.NAME), "USD", traits).drop(1).map { it.card.collectorNumber })
        assertEquals(listOf("Bolt", "Ace", "Bolt"), sorted(cards, SortKey.ADDED))
    }

    @Test fun `picking the same key again turns the direction around, and the choice is saved and read back`() {
        val price = CardSort().select(SortKey.PRICE)
        assertTrue(price.descending)
        assertFalse(price.select(SortKey.PRICE).descending)
        assertEquals(CardSort(SortKey.NAME), price.select(SortKey.NAME))
        assertEquals(price, CardSort.decode(price.encode()))
        assertNull(CardSort.decode("NOPE:asc"))
        assertEquals(listOf(SortKey.ADDED, SortKey.NAME, SortKey.SET, SortKey.PRICE, SortKey.RARITY), SortKey.available(GameTraits.NONE))
    }

    @Test fun `stats count copies, unique cards, value and average over priced copies only`() {
        val cards = listOf(entry("A", usd = 100, qty = 3), entry("B", usd = 50), entry("C", qty = 2), entry("D", eur = 999))
        val s = CollectionStats.of(cards, "USD", traits)
        assertEquals(7, s.copies)
        assertEquals(4, s.uniqueCards)
        assertEquals(Money(350, "USD"), s.total)
        assertEquals(Money(88, "USD"), s.averagePerCopy) // 350 / 4 priced copies
        assertEquals(3, s.unpricedCopies)
        assertEquals(listOf("A", "B"), names(s.mostExpensive))
        val eur = CollectionStats.of(cards, "EUR", traits)
        assertEquals(Money(999, "EUR"), eur.total)
        assertEquals(6, eur.unpricedCopies)
    }

    @Test fun `concentration keeps the five most valuable stacks and folds the rest into all others`() {
        val cards = listOf(500L, 200, 100, 80, 60, 40, 20).mapIndexed { i, p -> entry("c$i", usd = p) } + entry("x", usd = 50, qty = 2)
        val s = CollectionStats.of(cards, "USD", traits)
        assertEquals(listOf("c0", "c1", "c2", "x", "c3"), s.concentration.mapNotNull { it.entry?.card?.name })
        val others = s.concentration.last()
        assertNull(others.entry)
        assertEquals(Money(120, "USD"), others.value)
        assertEquals(1.0, s.concentration.sumOf { it.share }, 1e-9)
        assertEquals(980.0 / 1100, s.topShare, 1e-9)
        assertEquals(5, s.topCount)
        // 9 priced copies: the top tenth is 1 copy, the 500 one.
        assertEquals(500.0 / 1100, s.topTenthShare!!, 1e-9)
    }

    @Test fun `no prices means no value figures, and few cards give few parts`() {
        val none = CollectionStats.of(listOf(entry("A"), entry("B", qty = 2)), "USD", traits)
        assertNull(none.total); assertNull(none.averagePerCopy); assertNull(none.topTenthShare)
        assertTrue(none.concentration.isEmpty())
        assertEquals(3, none.unpricedCopies)
        val two = CollectionStats.of(listOf(entry("A", usd = 300), entry("B", usd = 100)), "USD", traits)
        assertEquals(listOf(0.75, 0.25), two.concentration.map { it.share })
    }

    @Test fun `rarity bars are in the game's order with copies, unknown after, none last`() {
        val cards = listOf(
            entry("a", rarity = "rare", qty = 2), entry("b", rarity = "common", qty = 3), entry("c", rarity = null),
            entry("d", rarity = "Special"), entry("e", rarity = "mythic"),
        )
        assertEquals(
            listOf(CollectionStats.Bar("common", 3), CollectionStats.Bar("rare", 2), CollectionStats.Bar("mythic", 1),
                CollectionStats.Bar("special", 1), CollectionStats.Bar(CollectionStats.NONE, 1)),
            CollectionStats.of(cards, "USD", traits).byRarity,
        )
    }

    @Test fun `breakdowns keep their order, sets are ranked and fold into other past eight`() {
        val cards = listOf(entry("a", color = "black"), entry("b", color = "white", qty = 2), entry("c")) +
            (1..10).map { entry("s$it", set = "S%02d".format(it), qty = if (it == 10) 5 else 1) }
        val charts = CollectionStats.of(cards, "USD", traits).charts.associateBy { it.id }
        assertEquals(listOf("white" to 2L, "black" to 1L, CollectionStats.NONE to 15L), charts.getValue("colors").bars.map { it.key to it.copies })
        val sets = charts.getValue("sets").bars
        assertEquals(9, sets.size)
        assertEquals("Set S10" to 5L, sets.first().let { it.key to it.copies })
        assertEquals("Set AAA" to 4L, sets[1].let { it.key to it.copies })
        assertEquals(CollectionStats.Bar(CollectionStats.OTHER, 3L), sets.last())
        assertEquals(cards.sumOf { it.owned.quantity.toLong() }, sets.sumOf { it.copies })
    }
}
