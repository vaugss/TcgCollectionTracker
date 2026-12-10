package app.tcgcollectiontracker.ui.components

import app.tcgcollectiontracker.domain.model.Money
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

fun Money.format(locale: Locale = Locale.getDefault()): String {
    val f = NumberFormat.getCurrencyInstance(locale)
    runCatching { f.currency = Currency.getInstance(currency) }
    return f.format(amountMinor / 100.0)
}
