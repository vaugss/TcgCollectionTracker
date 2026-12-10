package app.tcgcollectiontracker.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One printing of a card in a game's catalog (not a physical copy: see [OwnedCard]). */
interface Card {
    val game: GameId
    /** Stable id of this printing in the game's card database (e.g. a Scryfall id). */
    val printingId: String
    val name: String
    /** Name as printed in [lang], when the database has it. */
    val printedName: String?
    val lang: Lang
    val setCode: String
    val setName: String
    val collectorNumber: String
    val rarity: String?
    val images: CardImages
    /** Finishes this printing exists in. */
    val finishes: Set<Finish>
    /** Game-specific fields, described by [app.tcgcollectiontracker.domain.game.CardGame.attributeSchema]. */
    val attributes: Map<String, AttrValue>
}

@Serializable
data class CardImages(
    val small: String? = null,
    val normal: String? = null,
    val large: String? = null,
    val artCrop: String? = null,
    /** Same for every printing that uses the same illustration (reprints with the same art). */
    val artId: String? = null,
    /** Back face image for double-faced cards; null when the back is the game's generic back. */
    val backNormal: String? = null,
    /**
     * Degrees to turn the image to read the rest of the card, clockwise: 90 for split cards,
     * -90 for aftermath, 180 for flip cards; 0 when the card reads as it is.
     */
    val turn: Int = 0,
)

@Serializable
sealed interface AttrValue {
    @Serializable @SerialName("text")
    data class Text(val value: String) : AttrValue

    @Serializable @SerialName("number")
    data class Number(val value: Double) : AttrValue

    @Serializable @SerialName("list")
    data class TextList(val values: List<String>) : AttrValue
}

fun AttrValue.display(): String = when (this) {
    is AttrValue.Text -> value
    is AttrValue.Number -> if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    is AttrValue.TextList -> values.joinToString(", ")
}

/**
 * Plain, serializable [Card]. Card-data sources map their API responses into this, and the
 * local database stores it so collections work offline.
 */
@Serializable
data class CardSnapshot(
    override val game: GameId,
    override val printingId: String,
    override val name: String,
    override val printedName: String? = null,
    override val lang: Lang = Lang.EN,
    override val setCode: String,
    override val setName: String,
    override val collectorNumber: String,
    override val rarity: String? = null,
    override val images: CardImages = CardImages(),
    override val finishes: Set<Finish> = setOf(Finish.NONFOIL),
    override val attributes: Map<String, AttrValue> = emptyMap(),
) : Card

fun Card.toSnapshot(): CardSnapshot = this as? CardSnapshot ?: CardSnapshot(
    game, printingId, name, printedName, lang, setCode, setName, collectorNumber,
    rarity, images, finishes, attributes,
)
