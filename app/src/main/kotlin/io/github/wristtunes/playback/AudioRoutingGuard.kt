package io.github.wristtunes.playback

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import com.google.android.horologist.audio.AudioOutput
import com.google.android.horologist.audio.SystemAudioRepository
import com.google.android.horologist.audio.VolumeState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Wraps Horologist's [SystemAudioRepository] (`AudioOutputRepository` + `VolumeRepository`)
 * with an [AudioManager] device check to protect users from accidental watch-speaker playback
 * and wire rotary crown/bezel input directly to media volume.
 */
class AudioRoutingGuard(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val systemAudioRepository: SystemAudioRepository = SystemAudioRepository.fromContext(context)

    val audioOutput: StateFlow<AudioOutput> = systemAudioRepository.audioOutput
    val volumeState: StateFlow<VolumeState> = systemAudioRepository.volumeState

    private val _volumeChangedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val volumeChangedEvents: SharedFlow<Unit> = _volumeChangedEvents.asSharedFlow()

    /**
     * Returns true when a Bluetooth headset, BLE audio headset, hearing aid, or wired/USB headset
     * is currently connected.
     */
    fun hasExternalAudioOutput(): Boolean {
        val currentOutput = audioOutput.value
        if (currentOutput is AudioOutput.BluetoothHeadset || currentOutput.type == AudioOutput.TYPE_HEADPHONES) {
            return true
        }
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { info ->
            isExternalOutputType(info.type, Build.VERSION.SDK_INT)
        }
    }

    fun shouldPromptForBluetooth(requireBluetooth: Boolean): Boolean =
        shouldPromptSpeakerGuard(requireBluetooth, hasExternalAudioOutput())

    fun increaseVolume() {
        systemAudioRepository.increaseVolume()
        _volumeChangedEvents.tryEmit(Unit)
    }

    fun decreaseVolume() {
        systemAudioRepository.decreaseVolume()
        _volumeChangedEvents.tryEmit(Unit)
    }

    // Launched from Application context (non-Activity), where Android requires FLAG_ACTIVITY_NEW_TASK.
    @SuppressLint("WearRecents")
    fun openBluetoothSettings() {
        val launchedViaHorologist = runCatching {
            systemAudioRepository.launchOutputSelection(closeOnConnect = true)
        }.isSuccess
        if (!launchedViaHorologist) {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                // No Bluetooth settings activity available on this device.
            }
        }
    }

    fun close() {
        systemAudioRepository.close()
    }

    companion object {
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
