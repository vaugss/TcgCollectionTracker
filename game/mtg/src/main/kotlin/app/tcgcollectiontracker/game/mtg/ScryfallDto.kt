package app.tcgcollectiontracker.game.mtg

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Subset of Scryfall's card object (https://scryfall.com/docs/api/cards) that the app uses. */
@Serializable
internal data class ScryfallCard(
    val id: String,
    val name: String,
    val lang: String = "en",
    val set: String,
    @SerialName("set_name") val setName: String,
    @SerialName("collector_number") val collectorNumber: String,
    val rarity: String? = null,
    @SerialName("printed_name") val printedName: String? = null,
    @SerialName("mana_cost") val manaCost: String? = null,
    @SerialName("type_line") val typeLine: String? = null,
    @SerialName("oracle_text") val oracleText: String? = null,
    val power: String? = null,
    val toughness: String? = null,
    val loyalty: String? = null,
    val colors: List<String>? = null,
    val artist: String? = null,
    @SerialName("released_at") val releasedAt: String? = null,
    val finishes: List<String> = emptyList(),
    @SerialName("image_uris") val imageUris: ScryfallImages? = null,
    @SerialName("illustration_id") val illustrationId: String? = null,
    @SerialName("card_faces") val cardFaces: List<ScryfallFace>? = null,
    /** "normal", "split", "flip", "transform", "modal_dfc", "aftermath"… */
    val layout: String? = null,
    val prices: ScryfallPrices = ScryfallPrices(),
    @SerialName("scryfall_uri") val scryfallUri: String? = null,
    @SerialName("purchase_uris") val purchaseUris: Map<String, String>? = null,
    /** Where the printing exists: "paper", "mtgo", "arena". */
    val games: List<String>? = null,
    /** Printed only for MTGO or Arena. */
    val digital: Boolean = false,
) {
    /** A printing that exists as a physical card (an unknown [games] counts as paper). */
    val isPaper: Boolean get() = !digital && (games == null || "paper" in games)
}

@Serializable
internal data class ScryfallFace(
    val name: String,
    @SerialName("mana_cost") val manaCost: String? = null,
    @SerialName("type_line") val typeLine: String? = null,
    @SerialName("oracle_text") val oracleText: String? = null,
    @SerialName("image_uris") val imageUris: ScryfallImages? = null,
    @SerialName("illustration_id") val illustrationId: String? = null,
)

@Serializable
internal data class ScryfallImages(
    val small: String? = null,
    val normal: String? = null,
    val large: String? = null,
    @SerialName("art_crop") val artCrop: String? = null,
)

@Serializable
internal data class ScryfallPrices(
    val usd: String? = null,
    @SerialName("usd_foil") val usdFoil: String? = null,
    @SerialName("usd_etched") val usdEtched: String? = null,
    val eur: String? = null,
    @SerialName("eur_foil") val eurFoil: String? = null,
    val tix: String? = null,
)

@Serializable
internal data class ScryfallList(
    val data: List<ScryfallCard> = emptyList(),
    @SerialName("total_cards") val totalCards: Int? = null,
    @SerialName("has_more") val hasMore: Boolean = false,
    @SerialName("next_page") val nextPage: String? = null,
)
