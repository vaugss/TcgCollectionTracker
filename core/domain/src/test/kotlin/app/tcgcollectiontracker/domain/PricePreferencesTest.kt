package app.tcgcollectiontracker.domain

import app.tcgcollectiontracker.domain.pricing.PricePreferences
import kotlin.test.Test
import kotlin.test.assertEquals

class PricePreferencesTest {
    @Test fun `euro countries default to euro, everyone else to dollars`() {
        listOf("DE", "pt", "FR", "ES", "IT", "NL", "IE", "BG", "HR").forEach {
            assertEquals("EUR", PricePreferences.defaultCurrency(it), it)
        }
        listOf("US", "BR", "GB", "CH", "PL", "JP", "").forEach {
            assertEquals("USD", PricePreferences.defaultCurrency(it), it)
        }
    }
}
