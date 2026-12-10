package app.tcgcollectiontracker.feature

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import app.tcgcollectiontracker.R
import app.tcgcollectiontracker.domain.model.GameId

/** What a screen reader says for one of [game]'s card {symbols}: "tap", "white mana", "lore". */
@Composable
fun rememberSymbolNames(game: GameId): (String) -> String {
    val res = LocalResources.current
    return remember(res, game) {
        when (game) {
            GameId.MTG -> { token -> symbolName(res, token) }
            GameId.LORCANA -> { token -> lorcanaSymbolName(res, token) }
            GameId.FAB -> { token -> fabSymbolName(res, token) }
            // Pokémon writes energy by type ("{Fire}").
            GameId.POKEMON -> { token -> res.getString(R.string.symbol_energy_of_type, token) }
        }
    }
}

private fun lorcanaSymbolName(res: Resources, token: String): String = when (token.uppercase()) {
    "I" -> res.getString(R.string.symbol_ink)
    "E" -> res.getString(R.string.symbol_exert)
    "L" -> res.getString(R.string.symbol_lore)
    "S" -> res.getString(R.string.symbol_strength)
    "W" -> res.getString(R.string.symbol_willpower)
    else -> token
}

/** Flesh and Blood's icons ({r} resource, {p} power, {d} defense...); case matters: {I} is intellect. */
private fun fabSymbolName(res: Resources, token: String): String = when (token) {
    "r" -> res.getString(R.string.symbol_resource)
    "p" -> res.getString(R.string.symbol_power)
    "d" -> res.getString(R.string.symbol_defense)
    "h" -> res.getString(R.string.symbol_life)
    "I" -> res.getString(R.string.symbol_intellect)
    "t" -> res.getString(R.string.symbol_tap)
    "u" -> res.getString(R.string.symbol_untap)
    else -> token
}

fun symbolName(res: Resources, token: String): String {
    val parts = token.uppercase().split('/')
    if (parts.size > 1 && parts.last() == "P") {
        return res.getString(R.string.symbol_phyrexian, symbolName(res, parts.dropLast(1).joinToString("/")))
    }
    if (parts.size == 2) {
        return res.getString(R.string.symbol_hybrid, symbolName(res, parts[0]), symbolName(res, parts[1]))
    }
    return when (val t = parts.single()) {
        "T" -> res.getString(R.string.symbol_tap)
        "Q" -> res.getString(R.string.symbol_untap)
        "E" -> res.getString(R.string.symbol_energy)
        "S" -> res.getString(R.string.symbol_snow)
        "C" -> res.getString(R.string.symbol_colorless)
        "W" -> res.getString(R.string.symbol_white)
        "U" -> res.getString(R.string.symbol_blue)
        "B" -> res.getString(R.string.symbol_black)
        "R" -> res.getString(R.string.symbol_red)
        "G" -> res.getString(R.string.symbol_green)
        "CHAOS" -> res.getString(R.string.symbol_chaos)
        else -> if (t.all { it.isDigit() } || t in setOf("X", "Y", "Z")) res.getString(R.string.symbol_generic, t) else t
    }
}
