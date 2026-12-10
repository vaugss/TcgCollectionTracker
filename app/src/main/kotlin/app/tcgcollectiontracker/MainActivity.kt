package app.tcgcollectiontracker

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import app.tcgcollectiontracker.ui.theme.TcgCollectionTrackerTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay

/** AppCompatActivity so per-app language selection also works below Android 13. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The system shows the logo while the app starts (Theme.TcgCollectionTracker.Starting).
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val coldStart = savedInstanceState == null
        setContent {
            TcgCollectionTrackerTheme {
                Box(Modifier.fillMaxSize()) {
                    TcgCollectionTrackerNavHost()
                    SplashPicture(show = coldStart)
                }
            }
        }
    }
}

/**
 * The full splash picture, shown briefly over the app on a cold start only. Android 12+ can only
 * put an icon in the system splash, so the picture follows it here. The app loads underneath.
 */
@Composable
private fun SplashPicture(show: Boolean) {
    var visible by rememberSaveable { mutableStateOf(show) }
    LaunchedEffect(Unit) {
        if (visible) {
            delay(SPLASH_MILLIS)
            visible = false
        }
    }
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = fadeOut(tween(FADE_MILLIS))) {
        // The picture is 9:16; taller screens get its own edge colours above and below.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SplashTop, SplashBottom)))) {
            Image(
                painterResource(R.drawable.splash_screen),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private const val SPLASH_MILLIS = 900L
private const val FADE_MILLIS = 250
private val SplashTop = Color(0xFF000628)
private val SplashBottom = Color(0xFF090739)
