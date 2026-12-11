package app.tcgcollectiontracker

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.tcgcollectiontracker.domain.card.CardSourceRateLimitedException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Logs why a card lookup failed (the screens only say "could not reach the card database").
 * Returns how many seconds to wait when Scryfall asked us to slow down, else null.
 */
internal fun logLookupFailure(what: String, error: Throwable): Int? {
    if (error is CancellationException) throw error
    // Debug builds only: the message can hold the address of the lookup, with what was typed.
    if (BuildConfig.DEBUG) Log.w("CardLookup", "$what failed: ${error.message}", error)
    return (error as? CardSourceRateLimitedException)?.let { ((it.retryAfterMillis + 999) / 1000).toInt().coerceAtLeast(1) }
}

/** What to say when a lookup failed: Scryfall asked to slow down, or it could not be reached. */
@Composable
internal fun lookupErrorText(slowDownSeconds: Int?): String =
    if (slowDownSeconds == null) stringResource(R.string.search_error)
    else pluralStringResource(R.plurals.search_rate_limited, slowDownSeconds, slowDownSeconds)
