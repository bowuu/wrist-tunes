package io.github.wristtunes.playback

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import com.google.android.horologist.audio.AudioOutput
import com.google.android.horologist.audio.SystemAudioRepository
import com.google.android.horologist.audio.VolumeState
import com.google.android.horologist.audio.ui.VolumeUiState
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

    fun currentVolumeUiState(): VolumeUiState {
        val state = volumeState.value
        val max = state.max.coerceAtLeast(1)
        val min = state.min.coerceIn(0, max - 1)
        val current = state.current.coerceIn(min, max)
        return VolumeUiState(current = current, max = max, min = min)
    }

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
            val isBleAudio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            isBleAudio ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                info.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                info.type == AudioDeviceInfo.TYPE_HEARING_AID ||
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                info.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                info.type == AudioDeviceInfo.TYPE_USB_HEADSET
        }
    }

    fun shouldPromptForBluetooth(requireBluetooth: Boolean): Boolean =
        requireBluetooth && !hasExternalAudioOutput()

    fun increaseVolume() {
        systemAudioRepository.increaseVolume()
        _volumeChangedEvents.tryEmit(Unit)
    }

    fun decreaseVolume() {
        systemAudioRepository.decreaseVolume()
        _volumeChangedEvents.tryEmit(Unit)
    }

    fun openBluetoothSettings() {
        val launchedViaHorologist = runCatching {
            systemAudioRepository.launchOutputSelection(closeOnConnect = true)
        }.isSuccess
        if (!launchedViaHorologist) {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun close() {
        systemAudioRepository.close()
    }
}
