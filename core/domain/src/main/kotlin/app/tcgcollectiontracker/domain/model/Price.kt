package app.tcgcollectiontracker.domain.model

import java.time.Instant

/** Money in minor units (cents) to avoid floating-point drift in totals. */
data class Money(val amountMinor: Long, val currency: String) {
    operator fun times(n: Int) = Money(Math.multiplyExact(amountMinor, n.toLong()), currency)
    operator fun plus(other: Money): Money {
        require(currency == other.currency) { "Cannot add $currency and ${other.currency}" }
        return Money(amountMinor + other.amountMinor, currency)
    }

    companion object {
        /** Parses a decimal string such as "12.34" as returned by most price APIs. */
        fun parse(decimal: String?, currency: String): Money? {
            val value = decimal?.trim()?.toBigDecimalOrNull() ?: return null
            return Money(value.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).longValueExact(), currency)
        }
    }
}

data class PriceQuote(
    val brokerId: String,
    val price: Money,
    /** True when the broker priced this exact condition and language; false for a generic near-mint price. */
    val conditionSpecific: Boolean,
    val fetchedAt: Instant,
    val url: String? = null,
)
