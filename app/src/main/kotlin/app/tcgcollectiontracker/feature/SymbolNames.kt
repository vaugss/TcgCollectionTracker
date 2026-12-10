package app.tcgcollectiontracker.feature

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import app.tcgcollectiontracker.R

/** What a screen reader says for a card {symbol}: "tap", "white mana", "white mana or blue mana". */
@Composable
fun rememberSymbolNames(): (String) -> String {
    val context = LocalContext.current
    return remember(context) { { token -> symbolName(context, token) } }
}

fun symbolName(context: Context, token: String): String {
    val parts = token.uppercase().split('/')
    if (parts.size > 1 && parts.last() == "P") {
        return context.getString(R.string.symbol_phyrexian, symbolName(context, parts.dropLast(1).joinToString("/")))
    }
    if (parts.size == 2) {
        return context.getString(R.string.symbol_hybrid, symbolName(context, parts[0]), symbolName(context, parts[1]))
    }
    return when (val t = parts.single()) {
        "T" -> context.getString(R.string.symbol_tap)
        "Q" -> context.getString(R.string.symbol_untap)
        "E" -> context.getString(R.string.symbol_energy)
        "S" -> context.getString(R.string.symbol_snow)
        "C" -> context.getString(R.string.symbol_colorless)
        "W" -> context.getString(R.string.symbol_white)
        "U" -> context.getString(R.string.symbol_blue)
        "B" -> context.getString(R.string.symbol_black)
        "R" -> context.getString(R.string.symbol_red)
        "G" -> context.getString(R.string.symbol_green)
        "CHAOS" -> context.getString(R.string.symbol_chaos)
        else -> if (t.all { it.isDigit() } || t in setOf("X", "Y", "Z")) context.getString(R.string.symbol_generic, t) else t
    }
}
