package app.tcgcollectiontracker.domain.export

import app.tcgcollectiontracker.domain.net.PriceLinks
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.CardCollection
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.CollectionEntry
import app.tcgcollectiontracker.domain.model.Condition
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.domain.model.Money
import app.tcgcollectiontracker.domain.model.OwnedCard
import app.tcgcollectiontracker.domain.model.PriceQuote
import app.tcgcollectiontracker.domain.model.toSnapshot
import java.io.OutputStream
import java.math.BigDecimal
import java.time.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Collections as JSON, with everything the app knows: every stored stack (not grouped), the full
 * card data, quantity, condition, language, finish, all prices and the times things were added
 * and priced. Times are ISO 8601 (UTC). [schemaVersion] goes up whenever the shape changes in a
 * way older readers wouldn't understand. Backups use the same shape, plus scan photo paths.
 */
@Serializable
data class CollectionsDocument(
    val schemaVersion: Int = SCHEMA_VERSION,
    val app: String = "TcgCollectionTracker",
    val exportedAt: String,
    val collections: List<CollectionJson>,
) {
    companion object {
        const val SCHEMA_VERSION = 1
    }
}

@Serializable
data class CollectionJson(
    val id: String,
    val name: String,
    val game: GameId,
    val createdAt: String,
    val entries: List<EntryJson>,
)

@Serializable
data class EntryJson(
    val id: String,
    val quantity: Int,
    val language: Lang,
    val condition: Condition,
    val finish: Finish,
    val addedAt: String,
    val card: CardSnapshot,
    val prices: List<PriceJson> = emptyList(),
    /** Scan photos, as paths inside a backup file. Not in plain exports. */
    val frontImage: String? = null,
    val backImage: String? = null,
)

@Serializable
data class PriceJson(
    /** The market the price is from ("tcgplayer", "cardmarket"); see [CollectionsJson.market]. */
    val broker: String,
    /** The price as a decimal ("12.34"). */
    val amount: String,
    val currency: String,
    val conditionSpecific: Boolean,
    val fetchedAt: String,
    val url: String? = null,
)

object CollectionsJson {
    val json = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
    }

    fun collection(c: CardCollection, entries: List<CollectionEntry>, withPhotos: Boolean) = CollectionJson(
        id = c.id,
        name = c.name,
        game = c.game,
        createdAt = c.createdAt.toString(),
        entries = entries.map { e -> entry(e, withPhotos) },
    )

    fun entry(e: CollectionEntry, withPhotos: Boolean) = EntryJson(
        id = e.owned.id,
        quantity = e.owned.quantity,
        language = e.owned.language,
        condition = e.owned.condition,
        finish = e.owned.finish,
        addedAt = e.owned.addedAt.toString(),
        card = e.card.toSnapshot(),
        prices = e.prices.values.sortedBy { it.brokerId }.map { p ->
            PriceJson(market(p.brokerId), BigDecimal.valueOf(p.price.amountMinor, 2).toPlainString(), p.price.currency,
                p.conditionSpecific, p.fetchedAt.toString(), PriceLinks.clean(p.url))
        },
        frontImage = e.owned.frontImagePath.takeIf { withPhotos },
        backImage = e.owned.backImagePath.takeIf { withPhotos },
    )

    fun CollectionJson.toCollection() = CardCollection(id, name, game, Instant.parse(createdAt))

    /** The stack in [collectionId], with photo paths as given (the caller maps them). */
    fun EntryJson.toOwned(collectionId: String, front: String? = frontImage, back: String? = backImage) = OwnedCard(
        id = id, collectionId = collectionId, printingId = card.printingId, language = language, condition = condition,
        finish = finish, quantity = quantity, frontImagePath = front, backImagePath = back, addedAt = Instant.parse(addedAt),
    )

    /**
     * The market a price is from, as files name it: the app's broker id without the database it
     * reads prices from ("scryfall-tcgplayer" is "tcgplayer"), which files don't show.
     */
    fun market(brokerId: String) = brokerId.substringAfter('-')

    /** Where the app reads each game's prices from, to turn a market back into a broker id. */
    private val PRICE_DATABASE = mapOf(GameId.MTG to "scryfall", GameId.POKEMON to "tcgdex", GameId.LORCANA to "lorcast")

    /** The broker id for a price of a [game] card; files made before markets were used hold the id itself. */
    fun brokerId(broker: String, game: GameId) =
        if ('-' in broker) broker else PRICE_DATABASE[game]?.let { "$it-$broker" } ?: broker

    fun PriceJson.toQuote(game: GameId) = PriceQuote(
        brokerId = brokerId(broker, game),
        price = requireNotNull(Money.parse(amount, currency)) { "Bad price $amount" },
        conditionSpecific = conditionSpecific,
        fetchedAt = Instant.parse(fetchedAt),
        url = url,
    )

    suspend fun read(repository: CollectionRepository, collectionIds: List<String>, withPhotos: Boolean, now: Instant) =
        CollectionsDocument(
            exportedAt = now.toString(),
            collections = collectionIds.mapNotNull { repository.collection(it) }.map { c ->
                collection(c, repository.entries(c.id), withPhotos)
            },
        )
}

/** Exports collections as [CollectionsDocument] JSON. */
class JsonExporter(
    private val repository: CollectionRepository,
    private val clock: () -> Instant = Instant::now,
) : Exporter {
    override val format = ExportFormat.JSON

    override suspend fun export(collectionIds: List<String>, out: OutputStream) {
        val doc = CollectionsJson.read(repository, collectionIds, withPhotos = false, now = clock())
        out.write(CollectionsJson.json.encodeToString(CollectionsDocument.serializer(), doc).toByteArray(Charsets.UTF_8))
        out.flush()
    }
}
