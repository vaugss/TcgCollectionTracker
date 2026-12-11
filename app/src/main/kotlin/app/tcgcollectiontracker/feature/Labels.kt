package app.tcgcollectiontracker.feature

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.Finish
import app.tcgcollectiontracker.domain.model.GameId

@StringRes
fun attributeLabel(labelKey: String): Int? = when (labelKey) {
    "attr_mana_cost" -> R.string.attr_mana_cost
    "attr_type_line" -> R.string.attr_type_line
    "attr_supertype" -> R.string.attr_supertype
    "attr_oracle_text" -> R.string.attr_oracle_text
    "attr_power" -> R.string.attr_power
    "attr_toughness" -> R.string.attr_toughness
    "attr_loyalty" -> R.string.attr_loyalty
    "attr_colors" -> R.string.attr_colors
    "attr_artist" -> R.string.attr_artist
    "attr_released" -> R.string.attr_released
    "attr_ink" -> R.string.attr_ink
    "attr_cost" -> R.string.attr_cost
    "attr_inkwell" -> R.string.attr_inkwell
    "attr_classifications" -> R.string.attr_classifications
    "attr_strength" -> R.string.attr_strength
    "attr_willpower" -> R.string.attr_willpower
    "attr_lore" -> R.string.attr_lore
    "attr_move_cost" -> R.string.attr_move_cost
    "attr_flavor_text" -> R.string.attr_flavor_text
    "attr_hp" -> R.string.attr_hp
    "attr_energy_type" -> R.string.attr_energy_type
    "attr_stage" -> R.string.attr_stage
    "attr_evolves_from" -> R.string.attr_evolves_from
    "attr_attacks" -> R.string.attr_attacks
    "attr_weakness" -> R.string.attr_weakness
    "attr_resistance" -> R.string.attr_resistance
    "attr_retreat" -> R.string.attr_retreat
    "attr_regulation_mark" -> R.string.attr_regulation_mark
    "attr_category" -> R.string.attr_category
    "attr_pitch" -> R.string.attr_pitch
    "attr_defense" -> R.string.attr_defense
    "attr_life" -> R.string.attr_life
    "attr_intellect" -> R.string.attr_intellect
    "attr_print_run" -> R.string.attr_print_run
    else -> null
}

/** What [game] calls [finish]: Pokémon's foil is "Holo", Flesh and Blood's "Rainbow foil". */
@StringRes
fun finishLabel(finish: Finish, game: GameId? = null): Int = when (finish) {
    Finish.NONFOIL -> R.string.finish_nonfoil
    Finish.FOIL -> when (game) {
        GameId.POKEMON -> R.string.finish_holo
        GameId.FAB -> R.string.finish_rainbow_foil
        else -> R.string.finish_foil
    }
    Finish.ETCHED -> R.string.finish_etched
    Finish.REVERSE_HOLO -> R.string.finish_reverse_holo
    Finish.COLD_FOIL -> R.string.finish_cold_foil
    Finish.GOLD_FOIL -> R.string.finish_gold_foil
}

/** The game's name for its color and cost sorts, when it isn't a card field's own label. */
@StringRes
fun sortLabelRes(labelKey: String): Int? = when (labelKey) {
    "sort_color" -> R.string.sort_color
    "sort_energy_type" -> R.string.sort_energy_type
    "sort_ink" -> R.string.sort_ink
    "sort_pitch" -> R.string.sort_pitch
    "sort_mana_value" -> R.string.sort_mana_value
    else -> null
}

/** Title of a dashboard breakdown. */
@StringRes
fun breakdownLabelRes(labelKey: String): Int? = when (labelKey) {
    "breakdown_colors" -> R.string.breakdown_colors
    "breakdown_card_types" -> R.string.breakdown_card_types
    "breakdown_energy_types" -> R.string.breakdown_energy_types
    "breakdown_card_category" -> R.string.breakdown_card_category
    "breakdown_inks" -> R.string.breakdown_inks
    "breakdown_pitch" -> R.string.breakdown_pitch
    "breakdown_class" -> R.string.breakdown_class
    "breakdown_sets" -> R.string.breakdown_sets
    else -> null
}

/** Groups the app has a translated name for (colors, rarities, card types). */
@StringRes
private fun groupLabelRes(key: String): Int? = when (key) {
    "white" -> R.string.group_white
    "blue" -> R.string.group_blue
    "black" -> R.string.group_black
    "red" -> R.string.group_red
    "green" -> R.string.group_green
    "yellow" -> R.string.group_yellow
    "multicolor" -> R.string.group_multicolor
    "colorless" -> R.string.group_colorless
    "land" -> R.string.group_land
    "other" -> R.string.group_other
    "none" -> R.string.group_none
    "generic" -> R.string.group_generic
    "common" -> R.string.group_common
    "uncommon" -> R.string.group_uncommon
    "rare" -> R.string.group_rare
    "mythic" -> R.string.group_mythic
    "creature" -> R.string.group_creature
    "planeswalker" -> R.string.group_planeswalker
    "battle" -> R.string.group_battle
    "instant" -> R.string.group_instant
    "sorcery" -> R.string.group_sorcery
    "artifact" -> R.string.group_artifact
    "enchantment" -> R.string.group_enchantment
    "trainer" -> R.string.group_trainer
    "energy" -> R.string.group_energy
    "character" -> R.string.group_character
    "action" -> R.string.group_action
    "item" -> R.string.group_item
    "location" -> R.string.group_location
    else -> null
}

/**
 * A dashboard group's name: translated when the app knows it, else as the card data writes it
 * ("Fire", "Super rare", "Pokémon"), each word capitalized. Set names are kept as they are.
 */
@Composable
fun groupLabel(key: String, keepCase: Boolean = false): String =
    groupLabelRes(key)?.let { stringResource(it) }
        ?: if (keepCase) key else key.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }
