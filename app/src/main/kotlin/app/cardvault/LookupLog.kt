package app.cardvault

import android.util.Log
import kotlin.coroutines.cancellation.CancellationException

/** Logs why a card lookup failed (the screens only say "could not reach the card database"). */
internal fun logLookupFailure(what: String, error: Throwable) {
    if (error is CancellationException) throw error
    Log.w("CardLookup", "$what failed: ${error.message}", error)
}
