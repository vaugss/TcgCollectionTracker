package app.tcgcollectiontracker.feature

import androidx.annotation.StringRes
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
