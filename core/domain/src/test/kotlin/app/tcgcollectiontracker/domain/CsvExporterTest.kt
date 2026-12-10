package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.export.CsvExporter
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.*
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class CsvExporterTest {
    private val repo = FakeCollectionRepository()
    private val exporter = CsvExporter(repo, CardGameRegistry(emptyList())) { currency }
    private var currency = "EUR"
    private var seq = 0

    private suspend fun add(
        collection: String, card: Card = testCard(), qty: Int = 1,
        condition: Condition = Condition.NEAR_MINT, finish: Finish = Finish.NONFOIL, lang: Lang = Lang.EN,
        front: String? = null, price: Long? = null, at: Long = 0, usd: Long? = null,
    ): String {
        val id = "o${++seq}"
        repo.addCard(OwnedCard(id, collection, card.printingId, lang, condition, finish, qty, front, null, Instant.EPOCH), card)
        if (price != null) repo.savePrice(id, PriceQuote("cardmarket", Money(price, "EUR"), false, Instant.ofEpochSecond(at)))
        if (usd != null) repo.savePrice(id, PriceQuote("tcgplayer", Money(usd, "USD"), false, Instant.ofEpochSecond(at)))
        return id
    }

    private suspend fun export(vararg ids: String): String =
        ByteArrayOutputStream().also { exporter.export(ids.toList(), it) }.toString(Charsets.UTF_8)

    private fun rows(csv: String) = csv.removePrefix("﻿").split("\r\n").filter { it.isNotEmpty() }

    @Test fun `same printing, language, finish and condition make one row with the quantities added`() = runTest {
        val c = repo.createCollection("Binder", GameId.MTG)
        add(c.id, qty = 2)
        add(c.id, qty = 1, front = "scan.webp")        // its own photo: still the same kind of copy
        add(c.id, qty = 4, condition = Condition.PLAYED)
        add(c.id, qty = 1, finish = Finish.FOIL)
        add(c.id, qty = 1, lang = Lang.DE)
        add(c.id, qty = 5, card = testCard("p2"))       // another printing

        val r = rows(export(c.id))
        assertEquals("Quantity,Name,Set code,Set name,Collector number,Language,Finish,Condition,Price,Currency", r[0])
        val body = r.drop(1).map { it.split(",") }
        assertEquals(5, body.size)
        assertEquals(listOf(3, 1, 1, 4, 5).sorted(), body.map { it[0].toInt() }.sorted())
        assertTrue(body.any { it[0] == "3" && it[5] == "en" && it[6] == "nonfoil" && it[7] == "NM" })
        assertTrue(body.any { it[0] == "4" && it[7] == "PL" })
    }

    @Test fun `a grouped row takes the latest price`() = runTest {
        val c = repo.createCollection("Binder", GameId.MTG)
        add(c.id, qty = 2, price = 150, at = 10)
        add(c.id, qty = 1, front = "scan.webp", price = 199, at = 20)
        val row = rows(export(c.id))[1].split(",")
        assertEquals(listOf("3", "1.99", "EUR"), listOf(row[0]) + row.takeLast(2))
    }

    @Test fun `prices are in the preferred currency, left empty when there is none`() = runTest {
        val c = repo.createCollection("Binder", GameId.MTG)
        add(c.id, price = 120, usd = 149)
        add(c.id, card = testCard("p2"), price = 80)
        currency = "USD"
        val body = rows(export(c.id)).drop(1).map { it.split(",").takeLast(2) }
        assertEquals(listOf(listOf("1.49", "USD"), listOf("", "")), body)
        currency = "EUR"
        assertEquals(listOf(listOf("1.20", "EUR"), listOf("0.80", "EUR")), rows(export(c.id)).drop(1).map { it.split(",").takeLast(2) })
    }

    @Test fun `fields with commas, quotes and line breaks are quoted`() {
        assertEquals("plain", CsvExporter.field("plain"))
        assertEquals("\"Teferi, Time Raveler\"", CsvExporter.field("Teferi, Time Raveler"))
        assertEquals("\"the \"\"Ring\"\"\"", CsvExporter.field("the \"Ring\""))
        assertEquals("\"line\nbreak\"", CsvExporter.field("line\nbreak"))
    }

    @Test fun `starts with a byte-order mark and names the collection when several are exported`() = runTest {
        val a = repo.createCollection("Binder", GameId.MTG)
        val b = repo.createCollection("Deck, red", GameId.MTG)
        add(a.id); add(b.id, qty = 2)
        val csv = export(a.id, b.id)
        assertTrue(csv.startsWith("﻿Collection,Quantity,Name"))
        assertEquals(listOf("Binder,1", "\"Deck, red\",2"), rows(csv).drop(1).map { it.substringBefore(",Sol Ring") })
    }
}
