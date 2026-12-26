package io.github.wristtunes

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.playback.PlaybackService
import io.github.wristtunes.tile.WristTunesTileService
import io.github.wristtunes.ui.navigation.TileLaunchRequest
import io.github.wristtunes.ui.navigation.WristTunesNavHost
import io.github.wristtunes.ui.state.WristTunesViewModel
import io.github.wristtunes.ui.theme.WristTunesTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

class MainActivity : ComponentActivity() {

    private val viewModel: WristTunesViewModel by viewModels()
    private var openPlayerOnStart by mutableStateOf(false)
    private var tileLaunchRequest by mutableStateOf<TileLaunchRequest?>(null)
    private var launchNonce = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        consumeLaunchIntent(intent)

        setContent {
            val accentColorFlow = remember(viewModel) {
                viewModel.settings.map { it.accentColor }.distinctUntilChanged()
            }
            val accentColor by accentColorFlow.collectAsStateWithLifecycle(initialValue = AccentColor.DEFAULT)
            WristTunesTheme(accentColor = accentColor) {
                WristTunesNavHost(
                    viewModel = viewModel,
                    openPlayerOnStart = openPlayerOnStart,
                    onPlayerIntentHandled = { openPlayerOnStart = false },
                    tileLaunchRequest = tileLaunchRequest,
                    onTileLaunchHandled = { tileLaunchRequest = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        if (intent == null) return
        val tileAction = intent.getStringExtra(WristTunesTileService.EXTRA_TILE_ACTION)
        if (!tileAction.isNullOrBlank()) {
            val playlistKey = intent.getStringExtra(WristTunesTileService.EXTRA_TILE_PLAYLIST_KEY)
            tileLaunchRequest = TileLaunchRequest(
                action = tileAction,
                playlistKey = playlistKey,
                nonce = ++launchNonce
            )
            intent.removeExtra(WristTunesTileService.EXTRA_TILE_ACTION)
            intent.removeExtra(WristTunesTileService.EXTRA_TILE_PLAYLIST_KEY)
        }
        if (intent.getBooleanExtra(PlaybackService.EXTRA_OPEN_PLAYER, false)) {
            openPlayerOnStart = true
            intent.removeExtra(PlaybackService.EXTRA_OPEN_PLAYER)
        }
    }
}
