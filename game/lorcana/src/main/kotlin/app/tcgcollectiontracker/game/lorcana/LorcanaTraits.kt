package app.tcgcollectiontracker.game.lorcana

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card

/** Lorcana cards by ink, ink cost, rarity and card type. */
object LorcanaTraits : GameTraits {
    const val DUAL_INK = "multicolor"
    override val colorOrder = listOf("amber", "amethyst", "emerald", "ruby", "sapphire", "steel", DUAL_INK)
    override val colorLabelKey = "sort_ink"
    override val costLabelKey = "attr_cost"
    override val rarityOrder = listOf("promo", "common", "uncommon", "rare", "super rare", "legendary", "epic", "enchanted", "iconic")

    override val breakdowns = listOf(
        Breakdown("ink", "breakdown_inks", order = colorOrder) { colorGroup(it) },
        Breakdown("types", "breakdown_card_types") { type(it) },
    )

    override fun colorGroup(card: Card): String? {
        val inks = (card.attributes[LorcanaAttributes.INK] as? AttrValue.TextList)?.values.orEmpty()
        return when (inks.size) {
            0 -> null
            1 -> inks.single().lowercase()
            else -> DUAL_INK
        }
    }

    override fun cost(card: Card): Double? = (card.attributes[LorcanaAttributes.COST] as? AttrValue.Number)?.value

    fun type(card: Card): String? = when (val t = card.attributes[LorcanaAttributes.TYPE]) {
        is AttrValue.TextList -> t.values.firstOrNull()
        is AttrValue.Text -> t.value.substringBefore(" ")
        else -> null
    }?.lowercase()
}
