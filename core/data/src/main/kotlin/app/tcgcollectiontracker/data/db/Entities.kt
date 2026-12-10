package app.tcgcollectiontracker.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val game: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * One owned stack. The card's catalog data is stored alongside as JSON ([cardJson]) so the
 * collection shows offline and survives the card source changing. Its prices are in [PriceEntity].
 */
@Entity(
    tableName = "owned_cards",
    foreignKeys = [ForeignKey(
        entity = CollectionEntity::class,
        parentColumns = ["id"],
        childColumns = ["collection_id"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [
        Index("collection_id"),
        Index(value = ["collection_id", "printing_id", "language", "condition", "finish"]),
    ],
)
data class OwnedCardEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "collection_id") val collectionId: String,
    @ColumnInfo(name = "printing_id") val printingId: String,
    val language: String,
    val condition: String,
    val finish: String,
    val quantity: Int,
    @ColumnInfo(name = "front_image") val frontImagePath: String?,
    @ColumnInfo(name = "back_image") val backImagePath: String?,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "card_json") val cardJson: String,
    /** Denormalized for sorting and search without parsing JSON. */
    @ColumnInfo(name = "card_name") val cardName: String,
)

/** The last price one broker gave for an owned stack (for Magic: TCGplayer in USD, Cardmarket in EUR). */
@Entity(
    tableName = "prices",
    primaryKeys = ["owned_card_id", "broker_id"],
    foreignKeys = [ForeignKey(
        entity = OwnedCardEntity::class,
        parentColumns = ["id"],
        childColumns = ["owned_card_id"],
        onDelete = ForeignKey.CASCADE,
    )],
)
data class PriceEntity(
    @ColumnInfo(name = "owned_card_id") val ownedCardId: String,
    @ColumnInfo(name = "broker_id") val brokerId: String,
    @ColumnInfo(name = "amount_minor") val amountMinor: Long,
    val currency: String,
    @ColumnInfo(name = "condition_specific") val conditionSpecific: Boolean,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
    val url: String?,
)

data class OwnedWithPrices(
    @Embedded val owned: OwnedCardEntity,
    @Relation(parentColumn = "id", entityColumn = "owned_card_id")
    val prices: List<PriceEntity>,
)
