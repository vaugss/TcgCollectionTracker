package app.tcgcollectiontracker.domain.export

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.AttributeDef
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.CardCollection
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.Money
import app.tcgcollectiontracker.domain.model.display
import java.io.OutputStream
import java.math.BigDecimal

/**
 * Exports collections as CSV (RFC 4180, UTF-8 with a byte-order mark so spreadsheet apps read
 * accents right), one row per kind of copy: copies of the same printing (so the same name, set,
 * number and card details) in the same language, finish and condition are one row with their
 * quantities added up, even when some of them were stored separately with their own scan photos.
 *
 * Columns: the collection (only when exporting several), quantity, card and copy details, the
 * game's own [app.tcgcollectiontracker.domain.game.CardGame.exportAttributes] (for Magic, the type line),
 * then the unit price and its currency. Prices are in the user's preferred [currency] only; a
 * card with no price in it has empty price cells rather than one in another currency.
 */
class CsvExporter(
    private val repository: CollectionRepository,
    private val games: CardGameRegistry,
    private val currency: suspend () -> String,
) : Exporter {
    override val format = ExportFormat.CSV

    /** One row of the export: a kind of copy and how many of it the collection holds. */
    data class Row(val collection: CardCollection, val entry: CollectionEntry, val quantity: Int)

    private data class GroupKey(
        val collectionId: String,
        val game: GameId,
        val printingId: String,
        val language: Lang,
        val finish: Finish,
        val condition: Condition,
    )

    override suspend fun export(collectionIds: List<String>, out: OutputStream) {
        val collections = collectionIds.mapNotNull { repository.collection(it) }
        val currency = currency()
        val rows = collections.flatMap { c -> group(c, repository.entries(c.id), currency) }
        write(rows, withCollection = collections.size > 1, currency, out)
    }

    /** [entries] of [collection] grouped into rows, in name order. */
    fun group(collection: CardCollection, entries: List<CollectionEntry>, currency: String): List<Row> =
        entries
            .groupBy { e -> GroupKey(collection.id, e.card.game, e.card.printingId, e.owned.language, e.owned.finish, e.owned.condition) }
            .values
            .map { same ->
                // Same printing, so the same price sources; keep the most recent price.
                val priced = same.filter { it.priceIn(currency) != null }.maxByOrNull { it.priceIn(currency)!!.fetchedAt }
                Row(collection, priced ?: same.first(), same.sumOf { it.owned.quantity })
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { r: Row -> r.entry.card.name }
                .thenBy { it.entry.card.setCode }.thenBy { it.entry.card.collectorNumber }
                .thenBy { it.entry.owned.language.ordinal }.thenBy { it.entry.owned.finish.ordinal }
                .thenBy { it.entry.owned.condition.ordinal })

    fun write(rows: List<Row>, withCollection: Boolean, currency: String, out: OutputStream) {
        // Game columns: every game in the export, each in its own order.
        val attributes: List<AttributeDef> = rows.map { it.entry.card.game }.distinct()
            .filter(games::isSupported)
            .flatMap { games[it].exportAttributes }
            .distinctBy { it.exportColumn }
        val header = buildList {
            if (withCollection) add("Collection")
            addAll(listOf("Quantity", "Name", "Set code", "Set name", "Collector number", "Language", "Finish", "Condition"))
            addAll(attributes.map { it.exportColumn })
            addAll(listOf("Price", "Currency"))
        }
        val text = StringBuilder("﻿")
        text.appendRow(header)
        for (r in rows) {
            val card = r.entry.card
            val owned = r.entry.owned
            val values = if (games.isSupported(card.game)) games[card.game].displayAttributes(card) else card.attributes
            val price = r.entry.priceIn(currency)
            text.appendRow(buildList {
                if (withCollection) add(r.collection.name)
                add(r.quantity.toString())
                add(card.name)
                add(card.setCode.uppercase())
                add(card.setName)
                add(card.collectorNumber)
                add(owned.language.code)
                add(owned.finish.name.lowercase())
                add(owned.condition.code)
                addAll(attributes.map { def -> values[def.key]?.display().orEmpty() })
                add(price?.price?.let(::decimal).orEmpty())
                add(price?.price?.currency.orEmpty())
            })
        }
        out.write(text.toString().toByteArray(Charsets.UTF_8))
        out.flush()
    }

    companion object {
        /** Money as a plain decimal with a point ("12.34"), which spreadsheets read as a number. */
        fun decimal(m: Money): String = BigDecimal.valueOf(m.amountMinor, 2).toPlainString()

        /** One CSV field: quoted when it holds a comma, quote or line break, with quotes doubled. */
        fun field(value: String): String =
            if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

        private fun StringBuilder.appendRow(fields: List<String>) {
            fields.joinTo(this, ",") { field(it) }
            append("\r\n")
        }
    }
}
