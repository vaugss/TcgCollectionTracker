package app.tcgcollectiontracker.domain.export

import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.game.CardGameRegistry
import app.tcgcollectiontracker.domain.model.Money
import java.io.OutputStream
import java.math.BigDecimal

/**
 * Exports collections as CSV (RFC 4180, UTF-8 with a byte-order mark so spreadsheet apps read
 * accents right), with the rows and columns of [ExportTable]. Exporting several collections adds
 * a Collection column.
 */
class CsvExporter(
    private val repository: CollectionRepository,
    games: CardGameRegistry,
    private val currency: suspend () -> String,
) : Exporter {
    override val format = ExportFormat.CSV
    private val table = ExportTable(repository, games)

    override suspend fun export(collectionIds: List<String>, out: OutputStream) {
        val collections = collectionIds.mapNotNull { repository.collection(it) }
        val currency = currency()
        val rows = collections.flatMap { table.rows(it, currency) }
        val t = table.table(rows, withCollection = collections.size > 1, currency)
        val text = StringBuilder("﻿")
        text.appendRow(t.header.map(::safeText))
        t.rows.forEach { row -> text.appendRow(row.map { if (it is Cell.Text) safeText(it.text) else it.text }) }
        out.write(text.toString().toByteArray(Charsets.UTF_8))
        out.flush()
    }

    companion object {
        /** Money as a plain decimal with a point ("12.34"), which spreadsheets read as a number. */
        fun decimal(m: Money): String = BigDecimal.valueOf(m.amountMinor, 2).toPlainString()

        /**
         * Text that a spreadsheet would run as a formula (starting with =, +, -, @, a tab or a
         * carriage return) gets a leading apostrophe, so a card or collection name can't become
         * a formula when the file is opened (CSV formula injection). Numbers are left alone.
         */
        fun safeText(value: String): String =
            if (value.isNotEmpty() && value[0] in FORMULA_START) "'$value" else value

        private val FORMULA_START = charArrayOf('=', '+', '-', '@', '\t', '\r')

        /** One CSV field: quoted when it holds a comma, quote or line break, with quotes doubled. */
        fun field(value: String): String =
            if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + value.replace("\"", "\"\"") + "\"" else value

        private fun StringBuilder.appendRow(fields: List<String>) {
            fields.joinTo(this, ",") { field(it) }
            append("\r\n")
        }
    }
}
