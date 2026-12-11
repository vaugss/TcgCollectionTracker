package app.tcgcollectiontracker.game.pokemon

import app.tcgcollectiontracker.domain.game.Breakdown
import app.tcgcollectiontracker.domain.game.GameTraits
import app.tcgcollectiontracker.domain.model.AttrValue
import app.tcgcollectiontracker.domain.model.Card

/** Pokémon cards by energy type, HP, rarity and category (Pokémon, Trainer, Energy). */
object PokemonTraits : GameTraits {
    override val colorOrder = listOf(
        "grass", "fire", "water", "lightning", "psychic", "fighting", "darkness", "metal", "fairy", "dragon", "colorless",
    )
    override val colorLabelKey = "sort_energy_type"
    override val costLabelKey = "attr_hp"
    override val rarityOrder = listOf(
        "common", "uncommon", "rare", "rare holo", "holo rare", "rare holo v", "rare holo vmax", "rare holo vstar",
        "double rare", "ace spec rare", "radiant rare", "amazing rare", "ultra rare", "illustration rare", "shiny rare",
        "special illustration rare", "shiny ultra rare", "hyper rare", "secret rare", "black white rare", "mega hyper rare",
    )

    override val breakdowns = listOf(
        Breakdown("energy", "breakdown_energy_types", order = colorOrder) { colorGroup(it) },
        Breakdown("category", "breakdown_card_category") { category(it) },
    )

    /** The first energy type; Trainers and Energy cards have none. */
    override fun colorGroup(card: Card): String? =
        (card.attributes[PokemonAttributes.TYPES] as? AttrValue.TextList)?.values?.firstOrNull()?.lowercase()

    override fun cost(card: Card): Double? = when (val hp = card.attributes[PokemonAttributes.HP]) {
        is AttrValue.Number -> hp.value
        is AttrValue.Text -> hp.value.toDoubleOrNull()
        else -> null
    }

    /** "Pokémon", "Trainer" or "Energy", without the trainer or energy kind. */
    fun category(card: Card): String? = (card.attributes[PokemonAttributes.CATEGORY] as? AttrValue.Text)?.value
        ?.substringBefore(" · ")?.replace("Pokemon", "Pokémon")?.lowercase()
}
