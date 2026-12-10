package app.tcgcollectiontracker.feature.account

import java.text.Collator
import java.util.Locale

/** A country to pick, by its ISO 3166 code, named in the app's language. */
data class Country(val code: String, val name: String) {
    /** The country's flag, from the regional indicator letters of its code. */
    val flag: String get() = code.uppercase().map { Character.toChars(0x1F1E6 + (it - 'A')).concatToString() }.joinToString("")
}

object Countries {
    val codes: Set<String> = Locale.getISOCountries().toSet()

    fun all(locale: Locale = Locale.getDefault()): List<Country> {
        val collator = Collator.getInstance(locale)
        return codes.map { Country(it, name(it, locale)) }.sortedWith(compareBy(collator) { it.name })
    }

    fun name(code: String, locale: Locale = Locale.getDefault()): String =
        Locale.Builder().setRegion(code).build().getDisplayCountry(locale).ifBlank { code }
}
