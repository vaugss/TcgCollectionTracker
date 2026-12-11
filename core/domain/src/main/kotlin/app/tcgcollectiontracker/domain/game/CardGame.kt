package app.tcgcollectiontracker.domain.game

import app.tcgcollectiontracker.domain.card.CardDataSource
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card
import app.tcgcollectiontracker.domain.model.GameId

/** Everything game-specific, plugged in per game module (Magic, Pokémon, Flesh and Blood, Lorcana...). */
interface CardGame {
    val id: GameId
    val displayName: String
    /** Game-specific card fields, in display order. Drives the card detail screen and exports. */
    val attributeSchema: List<AttributeDef>
    val cardDataSource: CardDataSource
    val recognizerHints: CardRecognizerHints

    /** Game-specific columns for exports, in order; by default the [attributeSchema]. */
    val exportAttributes: List<AttributeDef> get() = attributeSchema

    /** Attributes to show for [card]; a game can derive values that older saved cards lack. */
    fun displayAttributes(card: Card): Map<String, AttrValue> = card.attributes

    /**
     * Image for a symbol written as {token} in card text (a mana symbol, for example),
     * or null to show the token as text.
     */
    fun symbolImageUrl(token: String): String? = null

    /** A symbol with no image drawn as a small colored disc with a letter (Lorcana's lore, a Pokémon energy). */
    fun symbolBadge(token: String): SymbolBadge? = null

    /**
     * The markets this game's prices are from, named under them ("TCGplayer, Cardmarket"); null
     * when it has none. Never the database the app reads them from: the app does not show that.
     */
    val priceSource: String? get() = null

    /** Color, cost, rarity order and breakdowns, for sorting and the dashboard. */
    val traits: GameTraits get() = GameTraits.NONE
}

/** [label] on a disc of [color] (0xAARRGGBB), in [textColor]. */
data class SymbolBadge(val label: String, val color: Long, val textColor: Long = 0xFFFFFFFF)

data class AttributeDef(
    val key: String,
    /** Key into the app's string resources; the app falls back to [key] when missing. */
    val labelKey: String,
    val exportColumn: String = key,
    /** The value holds {symbols} that should be drawn with [CardGame.symbolImageUrl]. */
    val renderAsSymbols: Boolean = false,
    /** Running text (rules) whose {symbols} are drawn inside the lines. */
    val textWithSymbols: Boolean = false,
)

/** Tells the scanner where to look on this game's cards. Used from Phase 2. */
interface CardRecognizerHints {
    /** Regions as fractions of the card (0..1), measured on a portrait card. */
    val nameRegion: Region
    val infoLineRegion: Region
    /** The illustration, compared with each printing's art to tell editions apart; null to skip. */
    val artRegion: Region? get() = null
    /**
     * Where the set (expansion) symbol is printed, roughly: reprints with the same art often
     * differ only there. Null if the game prints none.
     */
    val setSymbolRegion: Region? get() = null
    /** Parses the info line text (set code, collector number, language) if the game prints one. */
    fun parseInfoLine(text: String): InfoLine?

    data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float)
    data class InfoLine(val setCode: String?, val collectorNumber: String?, val langCode: String?)
}

/** Lookup of the registered games. */
class CardGameRegistry(games: Iterable<CardGame>) {
    private val byId = games.associateBy { it.id }
    val available: List<CardGame> get() = byId.values.sortedBy { it.id.ordinal }
    operator fun get(id: GameId): CardGame =
        byId[id] ?: throw IllegalArgumentException("No card game registered for $id")
    fun isSupported(id: GameId) = id in byId
}
