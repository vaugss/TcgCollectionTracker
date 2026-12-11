package app.tcgcollectiontracker.domain.game

import app.tcgcollectiontracker.domain.model.Card

/**
 * How a game's cards are told apart for sorting and for the dashboard: its "color" (Magic's
 * colors, a Pokémon's energy type, Lorcana's ink, Flesh and Blood's pitch), its cost, how rare
 * each rarity is, and the breakdowns worth charting.
 *
 * Group keys are lowercase words ("white", "fire", "amethyst", "red"); the app shows a translated
 * name when it has one ("group_white") and the key, capitalized, otherwise.
 */
interface GameTraits {
    /** The card's color group, or null when it has none the game knows. */
    fun colorGroup(card: Card): String? = null

    /** Color groups in the game's own order (Magic: white, blue, black, red, green, then the rest). */
    val colorOrder: List<String> get() = emptyList()

    /** String resource naming the color for this game ("Color", "Energy type", "Ink", "Pitch"); null: no color sort. */
    val colorLabelKey: String? get() = null

    /** Breaks ties between cards of the same color group (Flesh and Blood: the class). */
    fun colorTieBreak(card: Card): String? = null

    /** The card's cost (Magic's mana value), or null when it has none. */
    fun cost(card: Card): Double? = null

    /** String resource naming the cost ("Mana value", "Cost", "HP"); null: no cost sort. */
    val costLabelKey: String? get() = null

    /** Rarities from most common to rarest, lowercase as the card data gives them. */
    val rarityOrder: List<String> get() = emptyList()

    /** Breakdowns the dashboard charts for this game, besides rarity and set. */
    val breakdowns: List<Breakdown> get() = emptyList()

    /**
     * How rare [rarity] is: its place in [rarityOrder], higher is rarer. A rarity the list
     * doesn't know ranks with the plain rares; no rarity ranks below everything.
     */
    fun rarityRank(rarity: String?): Int {
        val r = rarity?.trim()?.lowercase()?.replace('_', ' ') ?: return -1
        val i = rarityOrder.indexOf(r)
        return if (i >= 0) i else rarityOrder.indexOf("rare").coerceAtLeast(0)
    }

    companion object {
        val NONE = object : GameTraits {}
    }
}

/**
 * One way to group a game's cards on the dashboard ("Colors", "Card types").
 * [symbols] marks group keys that are best shown as the game's symbols (Magic's mana).
 */
data class Breakdown(
    val id: String,
    /** String resource for its title. */
    val labelKey: String,
    /** Group order when the groups have one (colors); null to rank them by count. */
    val order: List<String>? = null,
    /** The {symbol} to draw beside each group, if any (Magic: "white" → "{W}"). */
    val symbols: Map<String, String> = emptyMap(),
    val groupOf: (Card) -> String?,
)
