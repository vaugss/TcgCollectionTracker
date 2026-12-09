package app.cardvault

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import app.cardvault.ui.theme.CardVaultTheme
import dagger.hilt.android.AndroidEntryPoint

/** AppCompatActivity so per-app language selection also works below Android 13. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CardVaultTheme { CardVaultNavHost() }
        }
    }
}
