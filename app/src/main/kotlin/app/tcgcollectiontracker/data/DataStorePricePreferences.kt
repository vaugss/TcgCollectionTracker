package app.tcgcollectiontracker.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.tcgcollectiontracker.domain.pricing.PricePreferences
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The app's one settings file (a second DataStore on the same file would fail). */
internal val Context.settings by preferencesDataStore("settings")

/** Keeps the chosen price currency; before there is one, it follows the device's country. */
class DataStorePricePreferences(private val context: Context) : PricePreferences {
    private val key = stringPreferencesKey("price_currency")

    override val currency: Flow<String> = context.settings.data.map { prefs ->
        prefs[key] ?: PricePreferences.defaultCurrency(Locale.getDefault().country)
    }

    override suspend fun setCurrency(currency: String) {
        context.settings.edit { it[key] = currency }
    }
}
