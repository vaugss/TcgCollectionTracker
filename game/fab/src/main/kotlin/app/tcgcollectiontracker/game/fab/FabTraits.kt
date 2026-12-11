package app.tcgcollectiontracker.game.fab

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card

/** Flesh and Blood cards by pitch (then class), resource cost, rarity and class. */
object FabTraits : GameTraits {
    private val PITCHES = mapOf(1 to "red", 2 to "yellow", 3 to "blue")
    override val colorOrder = PITCHES.values.toList()
    override val colorLabelKey = "sort_pitch"
    override val costLabelKey = "attr_cost"
    override val rarityOrder = listOf(
        "token", "basic", "promo", "common", "rare", "super rare", "majestic", "legendary", "fabled", "marvel",
    )

    /** Classes as the type line names them; a card naming none is generic. */
    private val CLASSES = listOf(
        "Adjudicator", "Assassin", "Bard", "Brute", "Guardian", "Illusionist", "Mechanologist", "Merchant", "Mystic", "Necromancer",
        "Ninja", "Pirate", "Ranger", "Runeblade", "Shapeshifter", "Thief", "Warrior", "Wizard",
    )
    const val GENERIC = "generic"

    override val breakdowns = listOf(
        Breakdown("pitch", "breakdown_pitch", order = colorOrder) { colorGroup(it) },
        Breakdown("class", "breakdown_class") { heroClass(it) },
    )

    override fun colorGroup(card: Card): String? = (card.attributes[FabAttributes.PITCH] as? AttrValue.Number)?.value?.toInt()?.let(PITCHES::get)

    override fun colorTieBreak(card: Card): String? = heroClass(card)

    override fun cost(card: Card): Double? = (card.attributes[FabAttributes.COST] as? AttrValue.Number)?.value

    fun heroClass(card: Card): String? {
        val type = (card.attributes[FabAttributes.TYPE] as? AttrValue.Text)?.value ?: return null
        val words = type.split(' ', ',', '/').toSet()
        return CLASSES.firstOrNull { it in words }?.lowercase() ?: GENERIC
    }
}
