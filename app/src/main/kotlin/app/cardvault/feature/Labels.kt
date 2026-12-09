package app.cardvault.feature

import androidx.annotation.StringRes
import app.cardvault.R
import app.cardvault.domain.model.Finish

@StringRes
fun attributeLabel(labelKey: String): Int? = when (labelKey) {
    "attr_mana_cost" -> R.string.attr_mana_cost
    "attr_type_line" -> R.string.attr_type_line
    "attr_supertype" -> R.string.attr_supertype
    "attr_subtype" -> R.string.attr_subtype
    "attr_oracle_text" -> R.string.attr_oracle_text
    "attr_power" -> R.string.attr_power
    "attr_toughness" -> R.string.attr_toughness
    "attr_loyalty" -> R.string.attr_loyalty
    "attr_colors" -> R.string.attr_colors
    "attr_artist" -> R.string.attr_artist
    "attr_released" -> R.string.attr_released
    else -> null
}

@StringRes
fun finishLabel(finish: Finish): Int = when (finish) {
    Finish.NONFOIL -> R.string.finish_nonfoil
    Finish.FOIL -> R.string.finish_foil
    Finish.ETCHED -> R.string.finish_etched
}
