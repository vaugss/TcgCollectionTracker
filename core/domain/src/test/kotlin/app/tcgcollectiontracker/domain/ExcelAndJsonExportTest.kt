package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.export.CollectionsDocument
import app.tcgcollectiontracker.domain.export.CollectionsJson
import app.tcgcollectiontracker.domain.export.JsonExporter
import app.tcgcollectiontracker.domain.export.XlsxExporter
import app.tcgcollectiontracker.domain.export.XlsxWriter
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.*
import kotlinx.coroutines.test.runTest

class ExcelAndJsonExportTest {
    private val repo = FakeCollectionRepository()
    private var seq = 0

    private suspend fun add(collection: String, card: Card = testCard(), qty: Int = 1, eur: Long? = null, front: String? = null): String {
        val id = "o${++seq}"
        repo.addCard(OwnedCard(id, collection, card.printingId, Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, qty, front, null, Instant.EPOCH), card)
        if (eur != null) repo.savePrice(id, PriceQuote("cardmarket", Money(eur, "EUR"), false, Instant.ofEpochSecond(100), "https://example.test"))
        return id
    }

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val parts = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                parts[e.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        return parts
    }

    private fun parse(xml: String) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray()))

    @Test fun `excel has one sheet per collection, grouped rows and numbers as numbers`() = runTest {
        val a = repo.createCollection("Binder", GameId.MTG)
        val b = repo.createCollection("Trade <&> pile", GameId.MTG)
        add(a.id, qty = 2, eur = 150)
        add(a.id, qty = 1, eur = 150, front = "scan.webp")   // same kind of copy: one row of 3
        add(b.id, card = testCard("p2"), qty = 5)

        val out = ByteArrayOutputStream()
        XlsxExporter(repo, CardGameRegistry(emptyList())) { "EUR" }.export(listOf(a.id, b.id), out)
        val parts = unzip(out.toByteArray())

        assertTrue(setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/styles.xml",
            "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml").all { it in parts })
        parts.values.forEach { parse(it) }  // every part is well-formed XML

        val sheetNames = parse(parts.getValue("xl/workbook.xml")).getElementsByTagName("sheet")
        assertEquals(listOf("Binder", "Trade <&> pile"), (0 until sheetNames.length).map { sheetNames.item(it).attributes.getNamedItem("name").nodeValue })

        val sheet1 = parts.getValue("xl/worksheets/sheet1.xml")
        assertContains(sheet1, """<c r="A1" t="inlineStr" s="1"><is><t xml:space="preserve">Quantity</t>""")
        assertContains(sheet1, """<c r="A2"><v>3</v></c>""")
        assertContains(sheet1, """s="2"><v>1.50</v>""")
        assertFalse("Collection" in sheet1, "one sheet per collection: no collection column")
        assertEquals(2, parse(sheet1).getElementsByTagName("row").length)
    }

    @Test fun `sheet names follow Excel's rules`() {
        assertEquals(
            listOf("a_b_c", "A_B_C (2)", "Sheet", "x".repeat(31), "x".repeat(27) + " (2)"),
            XlsxWriter.sheetNames(listOf("a/b?c", "A:B*C", "  ", "x".repeat(40), "x".repeat(31))),
        )
        assertEquals(listOf("A", "Z", "AA", "AZ", "BA"), listOf(0, 25, 26, 51, 52).map(XlsxWriter::column))
        assertEquals("a &amp; b &lt;c&gt;", XlsxWriter.escape("a & b <c>\u0001"))
    }

    @Test fun `json keeps every stack and all its data`() = runTest {
        val c = repo.createCollection("Binder", GameId.MTG)
        add(c.id, qty = 2, eur = 199)
        add(c.id, qty = 1, front = "scan.webp")

        val out = ByteArrayOutputStream()
        JsonExporter(repo) { Instant.parse("2026-12-10T12:00:00Z") }.export(listOf(c.id), out)
        val text = out.toString(Charsets.UTF_8)
        val doc = CollectionsJson.json.decodeFromString(CollectionsDocument.serializer(), text)

        assertEquals(CollectionsDocument.SCHEMA_VERSION, doc.schemaVersion)
        val entries = doc.collections.single().entries
        assertEquals(listOf(2, 1), entries.map { it.quantity }, "stacks aren't grouped in JSON")
        assertEquals("Sol Ring", entries[0].card.name)
        assertEquals("1.99", entries[0].prices.single().amount)
        assertEquals("NEAR_MINT", text.substringAfter("\"condition\": \"").substringBefore('"'))
        assertFalse("scan.webp" in text, "photo paths only go into backups")
    }

    @Test fun `files name the market a price is from, and older files still read`() {
        val quote = PriceQuote("scryfall-tcgplayer", Money(300, "USD"), false, Instant.EPOCH)
        val entry = CollectionsJson.entry(
            CollectionEntry(OwnedCard("o", "c", "p1", Lang.EN, Condition.NEAR_MINT, Finish.NONFOIL, 1, null, null, Instant.EPOCH),
                testCard(), mapOf(quote.brokerId to quote)),
            withPhotos = false,
        )
        assertEquals("tcgplayer", entry.prices.single().broker)
        with(CollectionsJson) {
            assertEquals("scryfall-tcgplayer", entry.prices.single().toQuote(GameId.MTG).brokerId)
            assertEquals("tcgdex-cardmarket", entry.prices.single().copy(broker = "cardmarket").toQuote(GameId.POKEMON).brokerId)
            assertEquals("lorcast-tcgplayer", entry.prices.single().copy(broker = "lorcast-tcgplayer").toQuote(GameId.LORCANA).brokerId)
        }
    }
}
