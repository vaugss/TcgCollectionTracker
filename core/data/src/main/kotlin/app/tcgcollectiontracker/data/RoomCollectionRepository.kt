package app.tcgcollectiontracker.data

import app.tcgcollectiontracker.data.db.CollectionDao
import app.tcgcollectiontracker.data.db.CollectionEntity
import app.tcgcollectiontracker.data.db.OwnedCardEntity
import app.tcgcollectiontracker.data.db.OwnedWithPrices
import app.tcgcollectiontracker.data.db.PriceEntity
import app.tcgcollectiontracker.data.db.TombstoneEntity
import app.tcgcollectiontracker.domain.collection.CollectionRepository
import app.tcgcollectiontracker.domain.model.*
import java.time.Clock
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * Collections in Room. Every change is stamped for sync: the time it was made and a "not pushed
 * yet" flag, and deleting a synced collection or card leaves a tombstone so the cloud deletes it
 * too. New collections belong to [owner], the signed-in account (null when signed out).
 */
class RoomCollectionRepository(
    private val dao: CollectionDao,
    private val clock: Clock = Clock.systemUTC(),
    private val owner: () -> String? = { null },
) : CollectionRepository {
    private val json = Json { ignoreUnknownKeys = true }

    override fun observeCollections(): Flow<List<CardCollection>> =
        dao.observeCollections().map { list -> list.map { it.toDomain() } }

    override fun observeEntries(collectionId: String): Flow<List<CollectionEntry>> =
        dao.observeOwned(collectionId).map { list -> list.map { it.toEntry() } }

    override suspend fun collection(id: String) = dao.collection(id)?.toDomain()

    override suspend fun entries(collectionId: String) = dao.owned(collectionId).map { it.toEntry() }

    override suspend fun entry(ownedId: String) = dao.ownedById(ownedId)?.toEntry()

    override suspend fun createCollection(name: String, game: GameId): CardCollection {
        val now = now()
        val entity = CollectionEntity(UUID.randomUUID().toString(), name.trim(), game.name, now, updatedAt = now, ownerUid = owner())
        dao.insertCollection(entity)
        return entity.toDomain()
    }

    override suspend fun restoreCollection(collection: CardCollection) {
        dao.clearTombstone(collection.id)
        dao.insertCollection(
            CollectionEntity(collection.id, collection.name, collection.game.name, collection.createdAt.toEpochMilli(),
                updatedAt = now(), ownerUid = owner())
        )
    }

    override suspend fun renameCollection(id: String, name: String) = dao.renameCollection(id, name.trim(), now())

    override suspend fun deleteCollection(id: String) {
        dao.ownerOf(id)?.let { dao.saveTombstone(TombstoneEntity(id, "COLLECTION", id, it, now())) }
        dao.deleteCollection(id)
    }

    override suspend fun findStack(key: StackKey): OwnedCard? =
        dao.findStack(key.collectionId, key.printingId, key.language.name, key.condition.name, key.finish.name)?.toOwned()

    override suspend fun addCard(owned: OwnedCard, card: Card) {
        val snapshot = card.toSnapshot()
        dao.clearTombstone(owned.id)
        dao.insertOwned(
            OwnedCardEntity(
                id = owned.id,
                collectionId = owned.collectionId,
                printingId = owned.printingId,
                language = owned.language.name,
                condition = owned.condition.name,
                finish = owned.finish.name,
                quantity = owned.quantity,
                frontImagePath = owned.frontImagePath,
                backImagePath = owned.backImagePath,
                addedAt = owned.addedAt.toEpochMilli(),
                cardJson = json.encodeToString(CardSnapshot.serializer(), snapshot),
                cardName = snapshot.name,
                updatedAt = now(),
            )
        )
    }

    override suspend fun updateCard(owned: OwnedCard) {
        val current = dao.ownedById(owned.id)?.owned ?: return
        dao.updateOwned(
            current.copy(
                language = owned.language.name,
                condition = owned.condition.name,
                finish = owned.finish.name,
                quantity = owned.quantity,
                frontImagePath = owned.frontImagePath,
                backImagePath = owned.backImagePath,
                updatedAt = now(),
                dirty = true,
            )
        )
    }

    override suspend fun replacePrinting(ownedId: String, card: Card) {
        val snapshot = card.toSnapshot()
        dao.replacePrinting(ownedId, snapshot.printingId, json.encodeToString(CardSnapshot.serializer(), snapshot), snapshot.name, now())
    }

    override suspend fun removeCard(ownedId: String) {
        val owned = dao.ownedById(ownedId)?.owned ?: return
        dao.ownerOf(owned.collectionId)?.let { dao.saveTombstone(TombstoneEntity(ownedId, "ENTRY", owned.collectionId, it, now())) }
        dao.deleteOwned(ownedId)
    }

    override suspend fun entriesInCollection(collectionId: String) = dao.entriesInCollection(collectionId)

    override suspend fun entriesInGame(game: GameId) = dao.entriesInGame(game.name)

    override suspend fun savePrice(ownedId: String, quote: PriceQuote) = dao.savePrice(
        PriceEntity(
            ownedCardId = ownedId,
            brokerId = quote.brokerId,
            amountMinor = quote.price.amountMinor,
            currency = quote.price.currency,
            conditionSpecific = quote.conditionSpecific,
            fetchedAt = quote.fetchedAt.toEpochMilli(),
            url = quote.url,
        )
    )

    private fun now() = Instant.now(clock).toEpochMilli()

    private fun CollectionEntity.toDomain() =
        CardCollection(id, name, GameId.valueOf(game), Instant.ofEpochMilli(createdAt))

    private fun OwnedCardEntity.toOwned() = OwnedCard(
        id = id,
        collectionId = collectionId,
        printingId = printingId,
        language = Lang.valueOf(language),
        condition = Condition.valueOf(condition),
        finish = Finish.valueOf(finish),
        quantity = quantity,
        frontImagePath = frontImagePath,
        backImagePath = backImagePath,
        addedAt = Instant.ofEpochMilli(addedAt),
    )

    private fun OwnedWithPrices.toEntry(): CollectionEntry {
        val quotes = prices.associate { p ->
            p.brokerId to PriceQuote(
                brokerId = p.brokerId,
                price = Money(p.amountMinor, p.currency),
                conditionSpecific = p.conditionSpecific,
                fetchedAt = Instant.ofEpochMilli(p.fetchedAt),
                url = p.url,
            )
        }
        return CollectionEntry(owned.toOwned(), json.decodeFromString(CardSnapshot.serializer(), owned.cardJson), quotes)
    }
}
