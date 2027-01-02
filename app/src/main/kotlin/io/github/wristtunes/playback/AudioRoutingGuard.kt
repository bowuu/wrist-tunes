package io.github.wristtunes.playback

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface WatchAudioOutput {
    data class BluetoothHeadset(val name: String = "") : WatchAudioOutput
    data object Headphones : WatchAudioOutput
    data object Speaker : WatchAudioOutput
}

data class WatchVolumeState(
    val current: Int,
    val min: Int,
    val max: Int,
    val isMute: Boolean = false
)

/**
 * Monitors external audio output routing and media stream volume directly via [AudioManager]
 * to protect users from accidental watch-speaker playback and wire rotary bezel/crown input
 * to media volume with zero external toolkit dependencies.
 */
class AudioRoutingGuard(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _audioOutput = MutableStateFlow(detectCurrentOutput())
    val audioOutput: StateFlow<WatchAudioOutput> = _audioOutput.asStateFlow()

    private val _volumeState = MutableStateFlow(readVolumeState())
    val volumeState: StateFlow<WatchVolumeState> = _volumeState.asStateFlow()

    private val _volumeChangedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val volumeChangedEvents: SharedFlow<Unit> = _volumeChangedEvents.asSharedFlow()

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            _audioOutput.value = detectCurrentOutput()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            _audioOutput.value = detectCurrentOutput()
        }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_VOLUME_CHANGED) {
                val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, -1)
                if (streamType == -1 || streamType == AudioManager.STREAM_MUSIC) {
                    val previous = _volumeState.value
                    val next = readVolumeState()
                    _volumeState.value = next
                    if (next.current != previous.current || next.isMute != previous.isMute) {
                        _volumeChangedEvents.tryEmit(Unit)
                    }
                }
            }
        }
    }

    private var receiversRegistered = false

    init {
        audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
        try {
            ContextCompat.registerReceiver(
                context,
                volumeReceiver,
                IntentFilter(ACTION_VOLUME_CHANGED),
                ContextCompat.RECEIVER_EXPORTED
            )
            receiversRegistered = true
        } catch (_: Exception) {
            // Receiver registration unavailable in restricted contexts.
        }
    }

    /**
     * Returns true when a Bluetooth headset, BLE audio headset, hearing aid, or wired/USB headset
     * is currently connected.
     */
    fun hasExternalAudioOutput(): Boolean {
        val currentOutput = detectCurrentOutput()
        _audioOutput.value = currentOutput
        return currentOutput !is WatchAudioOutput.Speaker
    }

    fun shouldPromptForBluetooth(requireBluetooth: Boolean): Boolean =
        shouldPromptSpeakerGuard(requireBluetooth, hasExternalAudioOutput())

    fun increaseVolume() {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
        _volumeState.value = readVolumeState()
        _volumeChangedEvents.tryEmit(Unit)
    }

    fun decreaseVolume() {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
        _volumeState.value = readVolumeState()
        _volumeChangedEvents.tryEmit(Unit)
    }

    // Launched from Application context (non-Activity), where Android requires FLAG_ACTIVITY_NEW_TASK.
    @SuppressLint("WearRecents")
    fun openBluetoothSettings() {
        val pickerIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(EXTRA_CONNECTION_ONLY, true)
            putExtra(EXTRA_CLOSE_ON_CONNECT, true)
            putExtra(EXTRA_DEVICE_PICKER_FILTER_TYPE, FILTER_TYPE_AUDIO)
        }
        val launched = runCatching { context.startActivity(pickerIntent) }.isSuccess
        if (!launched) {
            val fallback = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(fallback)
            } catch (_: Exception) {
                // No Bluetooth settings activity available on this device.
            }
        }
    }

    fun close() {
        try {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
        } catch (_: Exception) {
            // Callback already unregistered.
        }
        if (receiversRegistered) {
            try {
                context.unregisterReceiver(volumeReceiver)
            } catch (_: IllegalArgumentException) {
                // Receiver already unregistered.
            }
            receiversRegistered = false
        }
    }

    private fun detectCurrentOutput(): WatchAudioOutput {
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        var hasWiredHeadphones = false
        for (info in outputs) {
            val type = info.type
            if (!isExternalOutputType(type, Build.VERSION.SDK_INT)) continue
            if (isBluetoothOutputType(type, Build.VERSION.SDK_INT)) {
                return WatchAudioOutput.BluetoothHeadset(info.productName?.toString().orEmpty())
            }
            hasWiredHeadphones = true
        }
        return if (hasWiredHeadphones) WatchAudioOutput.Headphones else WatchAudioOutput.Speaker
    }

    private fun readVolumeState(): WatchVolumeState {
        val min = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(min + 1)
        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(min, max)
        val isMute = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
        return WatchVolumeState(current = current, min = min, max = max, isMute = isMute)
    }

    companion object {
        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        private const val EXTRA_CONNECTION_ONLY = "EXTRA_CONNECTION_ONLY"
        private const val EXTRA_CLOSE_ON_CONNECT = "EXTRA_CLOSE_ON_CONNECT"
        private const val EXTRA_DEVICE_PICKER_FILTER_TYPE = "android.bluetooth.devicepicker.extra.FILTER_TYPE"
        private const val FILTER_TYPE_AUDIO = 1

        fun isExternalOutputType(type: Int, sdkInt: Int): Boolean {
            if (sdkInt >= Build.VERSION_CODES.S && isBleAudioOutputType(type)) {
                return true
            }
            return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                type == AudioDeviceInfo.TYPE_HEARING_AID ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                type == AudioDeviceInfo.TYPE_USB_HEADSET
        }

        private fun isBluetoothOutputType(type: Int, sdkInt: Int): Boolean {
            if (sdkInt >= Build.VERSION_CODES.S && isBleAudioOutputType(type)) {
                return true
            }
            return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                type == AudioDeviceInfo.TYPE_HEARING_AID
        }

        // Caller strictly guards this helper with `sdkInt >= Build.VERSION_CODES.S` (API 31).
        @SuppressLint("InlinedApi")
        private fun isBleAudioOutputType(type: Int): Boolean =
            type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                type == AudioDeviceInfo.TYPE_BLE_SPEAKER

        fun shouldPromptSpeakerGuard(
            requireBluetooth: Boolean,
            hasExternalOutput: Boolean
        ): Boolean = requireBluetooth && !hasExternalOutput
    }
}
