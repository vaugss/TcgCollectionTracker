package app.cardvault.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "collections")
data class CollectionEntity(
    @PrimaryKey val id: String,
    val name: String,
    val game: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/**
 * One owned stack. The card's catalog data is stored alongside as JSON ([cardJson]) so the
 * collection shows offline and survives the card source changing; the last price is cached too.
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
    @ColumnInfo(name = "price_minor") val priceMinor: Long? = null,
    @ColumnInfo(name = "price_currency") val priceCurrency: String? = null,
    @ColumnInfo(name = "price_broker") val priceBroker: String? = null,
    @ColumnInfo(name = "price_condition_specific") val priceConditionSpecific: Boolean? = null,
    @ColumnInfo(name = "price_fetched_at") val priceFetchedAt: Long? = null,
    @ColumnInfo(name = "price_url") val priceUrl: String? = null,
)
