package app.tcgcollectiontracker

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

/**
 * Debug builds use a debug token: the first run logs it (tag DebugAppCheckProvider), and it is
 * registered in the Firebase console under App Check → Apps → Manage debug tokens.
 */
object AppCheck {
    fun install(context: Context) {
        FirebaseApp.initializeApp(context)
        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
