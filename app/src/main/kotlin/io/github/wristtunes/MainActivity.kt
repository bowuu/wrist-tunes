package io.github.wristtunes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.github.wristtunes.playback.PlaybackService
import io.github.wristtunes.ui.navigation.WristTunesNavHost
import io.github.wristtunes.ui.state.WristTunesViewModel
import io.github.wristtunes.ui.theme.WristTunesTheme

class MainActivity : ComponentActivity() {

    private val viewModel: WristTunesViewModel by viewModels()
    private var openPlayerOnStart by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        openPlayerOnStart = intent?.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false) == true

        setContent {
            WristTunesTheme {
                WristTunesNavHost(
                    viewModel = viewModel,
                    openPlayerOnStart = openPlayerOnStart,
                    onPlayerIntentHandled = { openPlayerOnStart = false }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false)) {
            openPlayerOnStart = true
        }
    }
}
