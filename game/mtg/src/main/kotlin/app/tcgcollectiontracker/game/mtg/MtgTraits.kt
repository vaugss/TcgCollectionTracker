package app.tcgcollectiontracker.game.mtg

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card

/** Magic's colors (WUBRG, then multicolor, colorless and lands), mana value, rarities and card types. */
object MtgTraits : GameTraits {
    private val COLOR_NAMES = linkedMapOf("W" to "white", "U" to "blue", "B" to "black", "R" to "red", "G" to "green")
    const val MULTICOLOR = "multicolor"
    const val COLORLESS = "colorless"
    const val LAND = "land"

    /** One {symbol} of a mana cost; the closing brace escaped, as Android's regex engine needs. */
    private val SYMBOL = Regex("""\{([^}]*)\}""")

    override val colorOrder = COLOR_NAMES.values.toList() + listOf(MULTICOLOR, COLORLESS, LAND)
    override val colorLabelKey = "sort_color"
    override val costLabelKey = "sort_mana_value"
    override val rarityOrder = listOf("common", "uncommon", "rare", "mythic", "special", "bonus")

    /** Main card types, most telling first: an artifact creature counts as a creature. */
    private val TYPE_PRIORITY = listOf(
        "Creature", "Planeswalker", "Battle", "Instant", "Sorcery", "Artifact", "Enchantment", "Land", "Kindred", "Tribal",
    )

    override val breakdowns = listOf(
        Breakdown(
            "colors", "breakdown_colors", order = colorOrder,
            symbols = COLOR_NAMES.entries.associate { (letter, name) -> name to "{$letter}" } + (COLORLESS to "{C}"),
        ) { colorGroup(it) },
        Breakdown("types", "breakdown_card_types") { mainType(it) },
    )

    override fun colorGroup(card: Card): String {
        val colors = colors(card)
        return when {
            colors.size > 1 -> MULTICOLOR
            colors.size == 1 -> COLOR_NAMES.getValue(colors.single())
            "Land" in typeLine(card) -> LAND
            else -> COLORLESS
        }
    }

    override fun cost(card: Card): Double = manaValue((card.attributes[MtgAttributes.MANA_COST] as? AttrValue.Text)?.value)

    fun mainType(card: Card): String? {
        val words = typeLine(card).substringBefore(" — ").substringBefore(" // ").split(' ')
        return TYPE_PRIORITY.firstOrNull { it in words }?.lowercase() ?: words.lastOrNull { it.isNotBlank() }?.lowercase()
    }

    /** The card's colors as letters; from its mana cost when the data has no colors (a double-faced card's front). */
    private fun colors(card: Card): Set<String> {
        (card.attributes[MtgAttributes.COLORS] as? AttrValue.TextList)?.values?.let { return it.filter(COLOR_NAMES::containsKey).toSet() }
        val cost = (card.attributes[MtgAttributes.MANA_COST] as? AttrValue.Text)?.value.orEmpty().substringBefore(" // ")
        return SYMBOL.findAll(cost).flatMap { m -> m.groupValues[1].split('/') }.filter(COLOR_NAMES::containsKey).toSet()
    }

    private fun typeLine(card: Card) = (card.attributes[MtgAttributes.TYPE_LINE] as? AttrValue.Text)?.value
        ?: (card.attributes[MtgAttributes.CARD_TYPES] as? AttrValue.Text)?.value.orEmpty()

    /**
     * Mana value of a mana cost such as "{2}{W}{U}" (4): numbers count as themselves, X as
     * nothing, a hybrid symbol as its larger half ("{2/W}" is 2), half mana as a half. A
     * double-faced card counts its front.
     */
    fun manaValue(cost: String?): Double = SYMBOL.findAll(cost.orEmpty().substringBefore(" // "))
        .sumOf { m -> m.groupValues[1].split('/').maxOf(::symbolValue) }

    private fun symbolValue(s: String): Double = when {
        s.toIntOrNull() != null -> s.toDouble()
        s in setOf("X", "Y", "Z") -> 0.0
        s.startsWith("H") -> 0.5
        s == "P" -> 0.0
        else -> 1.0
    }
}
