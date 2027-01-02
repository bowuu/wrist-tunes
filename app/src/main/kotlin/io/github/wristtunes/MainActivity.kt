package io.github.wristtunes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.foundation.LocalAmbientModeManager
import androidx.wear.compose.foundation.rememberAmbientModeManager
import io.github.wristtunes.data.model.AccentColor
import io.github.wristtunes.data.offline.OfflineDownloadService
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
    private var openDownloadedOnStart by mutableStateOf(false)
    private var tileLaunchRequest by mutableStateOf<TileLaunchRequest?>(null)
    private var launchNonce = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        consumeLaunchIntent(intent)
        val supportsWearAmbient = supportsWearComposeAmbientMode()

        setContent {
            val accentColorFlow = remember(viewModel) {
                viewModel.settings.map { it.accentColor }.distinctUntilChanged()
            }
            val accentColor by accentColorFlow.collectAsStateWithLifecycle(initialValue = AccentColor.DEFAULT)
            val appContent: @androidx.compose.runtime.Composable () -> Unit = {
                WristTunesTheme(accentColor = accentColor) {
                    WristTunesNavHost(
                        viewModel = viewModel,
                        openPlayerOnStart = openPlayerOnStart,
                        onPlayerIntentHandled = { openPlayerOnStart = false },
                        openDownloadedOnStart = openDownloadedOnStart,
                        onDownloadedIntentHandled = { openDownloadedOnStart = false },
                        tileLaunchRequest = tileLaunchRequest,
                        onTileLaunchHandled = { tileLaunchRequest = null }
                    )
                }
            }
            if (supportsWearAmbient && LocalActivity.current != null) {
                val ambientModeManager = rememberAmbientModeManager()
                CompositionLocalProvider(LocalAmbientModeManager provides ambientModeManager) {
                    appContent()
                }
            } else {
                appContent()
            }
        }
    }

    override fun onPause() {
        // Guarantee a stuck screen-on flag can never linger on Now Playing or any paused screen.
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.keepScreenOn = false
        super.onPause()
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
        if (intent.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADED, false)) {
            openDownloadedOnStart = true
            intent.removeExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADED)
        }
    }

    private fun supportsWearComposeAmbientMode(): Boolean {
        cachedSupportsWearAmbient?.let { return it }
        val supported = Build.VERSION.SDK_INT >= 36 && runCatching {
            val sdkClass = Class.forName("com.google.wear.Sdk")
            val registryOwnerClass = Class.forName("com.google.wear.services.ambient.AmbientComponentState")
            val registryClass = Class.forName("com.google.wear.services.ambient.AmbientComponentState\$ActivityStateRegistry")
            val ambientManagerClass = Class.forName("com.google.wear.services.ambient.AmbientManager")
            val controllerClass = Class.forName("com.google.wear.services.ambient.AmbientManager\$Controller")
            val componentListenerClass = Class.forName("com.google.wear.services.ambient.AmbientManager\$AmbientComponentListener")
            val transitionListenerClass = Class.forName("com.google.wear.services.ambient.AmbientManager\$AmbientTransitionListener")
            val configDetailsClass = Class.forName("com.google.wear.services.ambient.AmbientManager\$ConfigurationDetails")
            val ambientOptionsClass = Class.forName("com.google.wear.services.ambient.AmbientOptions")

            val getWearManager = sdkClass.getMethod("getWearManager", Context::class.java, Class::class.java)
            registryOwnerClass.getMethod("makeActivityStateRegistry")
            registryClass.getMethod("onResume")
            registryClass.getMethod("onPause")
            ambientOptionsClass.getMethod(
                "makeActivityOptions",
                Activity::class.java,
                registryClass,
                componentListenerClass,
                transitionListenerClass
            )
            ambientManagerClass.getMethod("createController", Context::class.java, ambientOptionsClass)
            controllerClass.getMethod("destroy")
            configDetailsClass.getMethod("isBurnInProtectionEnabled")
            configDetailsClass.getMethod("isLowBitDepthEnabled")

            getWearManager.invoke(null, applicationContext, ambientManagerClass) != null
        }.getOrDefault(false)
        cachedSupportsWearAmbient = supported
        return supported
    }

    private companion object {
        @Volatile
        private var cachedSupportsWearAmbient: Boolean? = null
    }
}
