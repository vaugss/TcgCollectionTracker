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
import app.tcgcollectiontracker.domain.model.display
import java.math.BigDecimal

/** One spreadsheet cell: text, or a number spreadsheets can add up. */
sealed interface Cell {
    val text: String

    data class Text(override val text: String) : Cell
    /** [money] numbers are shown with two decimals. */
    data class Number(val value: BigDecimal, val money: Boolean = false) : Cell {
        override val text: String get() = value.toPlainString()
    }
}

/** A header row and the rows under it. */
data class Table(val header: List<String>, val rows: List<List<Cell>>)

/**
 * The rows the CSV and Excel exports share: one row per kind of copy, so copies of the same
 * printing (the same name, set, number and card details) in the same language, finish and
 * condition are one row with their quantities added up, even when some were stored separately
 * with their own scan photos.
 *
 * Columns: the collection (only when asked), quantity, card and copy details, the game's own
 * [app.tcgcollectiontracker.domain.game.CardGame.exportAttributes] (for Magic, the type line),
 * then the unit price and its currency. Prices are in the user's preferred currency only; a card
 * with no price in it has empty price cells rather than one in another currency.
 */
class ExportTable(private val repository: CollectionRepository, private val games: CardGameRegistry) {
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

    /** The rows of [collection], read from the repository. */
    suspend fun rows(collection: CardCollection, currency: String): List<Row> =
        group(collection, repository.entries(collection.id), currency)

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

    fun table(rows: List<Row>, withCollection: Boolean, currency: String): Table {
        // Game columns: every game in the export, each in its own order. Games share a column of
        // the same name ("Type"), each filling it from its own attribute.
        val columns: List<String> = rows.map { it.entry.card.game }.distinct()
            .filter(games::isSupported)
            .flatMap { games[it].exportAttributes }
            .map { it.exportColumn }
            .distinct()
        val header = buildList {
            if (withCollection) add("Collection")
            addAll(listOf("Quantity", "Name", "Set code", "Set name", "Collector number", "Language", "Finish", "Condition"))
            addAll(columns)
            addAll(listOf("Price", "Currency"))
        }
        val body = rows.map { r ->
            val card = r.entry.card
            val owned = r.entry.owned
            val values = if (games.isSupported(card.game)) games[card.game].displayAttributes(card) else card.attributes
            val defs: Map<String, AttributeDef> =
                if (games.isSupported(card.game)) games[card.game].exportAttributes.associateBy { it.exportColumn } else emptyMap()
            val price = r.entry.priceIn(currency)?.price
            buildList<Cell> {
                if (withCollection) add(Cell.Text(r.collection.name))
                add(Cell.Number(BigDecimal(r.quantity)))
                add(Cell.Text(card.name))
                add(Cell.Text(card.setCode.uppercase()))
                add(Cell.Text(card.setName))
                add(Cell.Text(card.collectorNumber))
                add(Cell.Text(owned.language.code))
                add(Cell.Text(owned.finish.name.lowercase()))
                add(Cell.Text(owned.condition.code))
                addAll(columns.map { column -> Cell.Text(defs[column]?.let { values[it.key] }?.display().orEmpty()) })
                add(price?.let { Cell.Number(BigDecimal.valueOf(it.amountMinor, 2), money = true) } ?: Cell.Text(""))
                add(Cell.Text(price?.currency.orEmpty()))
            }
        }
        return Table(header, body)
    }
}
