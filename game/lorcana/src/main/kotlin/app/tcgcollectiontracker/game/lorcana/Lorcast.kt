package app.tcgcollectiontracker.game.lorcana

import app.tcgcollectiontracker.domain.limits.StoredData
import app.tcgcollectiontracker.domain.limits.TextInput
import app.tcgcollectiontracker.domain.limits.Limits
import app.tcgcollectiontracker.domain.net.UrlPath
import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.card.CardPage
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.CardImages
import app.tcgcollectiontracker.domain.model.CardSnapshot
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId
import app.tcgcollectiontracker.domain.model.Lang
import app.tcgcollectiontracker.game.common.PacedHttpClient
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Lorcast (https://lorcast.com/docs/api), Lorcana's card database: asks for 50–100 ms between
 * requests and answers kept at least a day. [pacing] stretches that by half, like Scryfall's.
 */
object Lorcast {
    const val BASE_URL = "https://api.lorcast.com/v0/"
    val PACING = PacedHttpClient.Pacing(gapMillis = 150, cooldownMillis = 45_000)
    internal val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false }
}

@Serializable
internal data class LorcastResults(val results: List<LorcastCard> = emptyList())

@Serializable
internal data class LorcastCard(
    val id: String,
    val name: String,
    val version: String? = null,
    val layout: String? = null,
    @SerialName("released_at") val releasedAt: String? = null,
    @SerialName("image_uris") val imageUris: ImageUris? = null,
    val cost: Int? = null,
    val inkwell: Boolean? = null,
    val ink: String? = null,
    val inks: List<String>? = null,
    val type: List<String> = emptyList(),
    val classifications: List<String>? = null,
    val text: String? = null,
    @SerialName("move_cost") val moveCost: Int? = null,
    val strength: Int? = null,
    val willpower: Int? = null,
    val lore: Int? = null,
    val rarity: String? = null,
    val illustrators: List<String>? = null,
    @SerialName("collector_number") val collectorNumber: String,
    val lang: String? = null,
    @SerialName("flavor_text") val flavorText: String? = null,
    val set: LorcastSet,
    /** Daily TCGplayer market prices in USD; numbers (the docs say strings: both are read). */
    val prices: Map<String, JsonElement?> = emptyMap(),
    @SerialName("purchase_uris") val purchaseUris: Map<String, String?>? = null,
) {
    @Serializable data class ImageUris(val digital: Sizes? = null)
    @Serializable data class Sizes(val small: String? = null, val normal: String? = null, val large: String? = null)

    fun price(key: String): Double? = (prices[key] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() }
}

@Serializable
internal data class LorcastSet(val id: String? = null, val code: String, val name: String)

internal object LorcastMapper {
    /** Lorcana names a card by name and version ("Elsa - Spirit of Winter"), as players write it. */
    fun fullName(name: String, version: String?) = if (version.isNullOrBlank()) name else "$name - $version"

    fun toCard(c: LorcastCard): CardSnapshot {
        val attrs = buildMap {
            fun text(key: String, v: String?) { if (!v.isNullOrBlank()) put(key, AttrValue.Text(v)) }
            fun number(key: String, v: Int?) { if (v != null) put(key, AttrValue.Number(v.toDouble())) }
            val inks = c.inks?.takeIf { it.isNotEmpty() } ?: listOfNotNull(c.ink)
            if (inks.isNotEmpty()) put(LorcanaAttributes.INK, AttrValue.TextList(inks))
            number(LorcanaAttributes.COST, c.cost)
            c.inkwell?.let { put(LorcanaAttributes.INKWELL, AttrValue.Text(if (it) "✓" else "✗")) }
            if (c.type.isNotEmpty()) put(LorcanaAttributes.TYPE, AttrValue.TextList(c.type))
            c.classifications?.takeIf { it.isNotEmpty() }?.let { put(LorcanaAttributes.CLASSIFICATIONS, AttrValue.TextList(it)) }
            // Lorcast's text has Windows line ends in places and spaces before them.
            text(LorcanaAttributes.TEXT, c.text?.replace("\r\n", "\n")?.lines()?.joinToString("\n") { it.trimEnd() }?.replace(Regex("\n{2,}"), "\n"))
            number(LorcanaAttributes.STRENGTH, c.strength)
            number(LorcanaAttributes.WILLPOWER, c.willpower)
            number(LorcanaAttributes.LORE, c.lore)
            number(LorcanaAttributes.MOVE_COST, c.moveCost)
            text(LorcanaAttributes.FLAVOR, c.flavorText)
            c.illustrators?.takeIf { it.isNotEmpty() }?.let { put(LorcanaAttributes.ARTIST, AttrValue.TextList(it)) }
            text(LorcanaAttributes.RELEASED, c.releasedAt)
        }
        val img = c.imageUris?.digital
        return CardSnapshot(
            game = GameId.LORCANA,
            printingId = c.id,
            name = fullName(c.name, c.version),
            lang = Lang.fromCode(c.lang),
            setCode = c.set.code,
            setName = c.set.name,
            collectorNumber = c.collectorNumber,
            rarity = c.rarity?.replace('_', ' '),
            images = CardImages(
                small = img?.small, normal = img?.normal, large = img?.large,
                // Locations are printed sideways.
                turn = if (c.layout == "landscape") 90 else 0,
            ),
            finishes = finishes(c),
            attributes = attrs,
        )
    }

    /**
     * Every Lorcana card comes in normal and foil, except the ones only printed foil
     * (Enchanted, Iconic, Epic): those have only a foil price.
     */
    private fun finishes(c: LorcastCard): Set<Finish> =
        if (c.rarity in FOIL_ONLY || (c.price("usd") == null && c.price("usd_foil") != null)) setOf(Finish.FOIL)
        else setOf(Finish.NONFOIL, Finish.FOIL)

    private val FOIL_ONLY = setOf("Enchanted", "Iconic", "Epic")
}

/** Lorcana's cards on Lorcast. English only: Lorcast has no other languages yet. */
class LorcastCardDataSource(private val http: PacedHttpClient) : CardDataSource {
    override val game = GameId.LORCANA

    /** Lorcast doesn't page: every match comes at once, so page 2 on is empty. */
    override suspend fun search(query: String, page: Int): CardPage {
        val query = TextInput.clean(query, Limits.SEARCH)
        if (query.isBlank() || page > 1) return CardPage(emptyList(), 0, false)
        val cards = searchCards(query.trim())
        return CardPage(cards, cards.size, false)
    }

    private suspend fun searchCards(q: String): List<Card> {
        val body = http.get("cards/search", listOf("q" to q, "unique" to "prints")) ?: return emptyList()
        return Lorcast.JSON.decodeFromString<LorcastResults>(body).results
            .sortedWith(compareByDescending<LorcastCard> { it.releasedAt }.thenBy { it.collectorNumber.toIntOrNull() ?: Int.MAX_VALUE })
            .map(LorcastMapper::toCard)
    }

    override suspend fun byPrinting(setCode: String, collectorNumber: String, lang: Lang?): Card? =
        UrlPath.of("cards", setCode, collectorNumber.trim().trimStart('0').ifEmpty { "0" })?.let { card(it) }

    override suspend fun byId(printingId: String): Card? = UrlPath.of("cards", printingId)?.let { card(it) }

    internal suspend fun raw(printingId: String): LorcastCard? =
        UrlPath.of("cards", printingId)?.let { http.get(it) }?.let { Lorcast.JSON.decodeFromString<LorcastCard>(it) }

    private suspend fun card(path: String): Card? =
        http.get(path)?.let { LorcastMapper.toCard(Lorcast.JSON.decodeFromString<LorcastCard>(it)) }

    override suspend fun printingsOf(name: String): List<Card> {
        val parts = TextInput.clean(name, StoredData.CARD_NAME).split(" - ", limit = 2)
        val q = buildString {
            append("n:\"").append(parts[0].replace("\"", "")).append('"')
            parts.getOrNull(1)?.let { append(" v:\"").append(it.replace("\"", "")).append('"') }
        }
        return searchCards(q)
    }
}
