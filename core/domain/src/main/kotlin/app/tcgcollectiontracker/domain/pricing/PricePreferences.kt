package app.tcgcollectiontracker.domain.pricing

import kotlinx.coroutines.flow.Flow

/** Which currency prices are shown and exported in, as an ISO 4217 code ("USD", "EUR"). */
interface PricePreferences {
    val currency: Flow<String>
    suspend fun setCurrency(currency: String)

    companion object {
        /** Countries that pay in euro (the euro area as of 2026, plus the microstates and others using it). */
        private val EURO_COUNTRIES = setOf(
            "AT", "BE", "BG", "CY", "DE", "EE", "ES", "FI", "FR", "GR", "HR", "IE", "IT", "LT", "LU", "LV",
            "MT", "NL", "PT", "SI", "SK", "AD", "MC", "SM", "VA", "ME", "XK",
        )

        /** Until the user picks one: euro in euro countries, else dollars. */
        fun defaultCurrency(countryCode: String): String =
            if (countryCode.uppercase() in EURO_COUNTRIES) "EUR" else "USD"
    }
}
