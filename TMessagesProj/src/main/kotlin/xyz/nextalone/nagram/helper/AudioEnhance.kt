package xyz.nextalone.nagram.helper

import android.media.AudioRecord
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import xyz.nextalone.nagram.NaConfig

object AudioEnhance {
    var automaticGainControl: AutomaticGainControl? =
        null
    var acousticEchoCanceler: AcousticEchoCanceler? =
        null
    var noiseSuppressor: NoiseSuppressor? =
        null

    fun initVoiceEnhance(
        audioRecord: AudioRecord
    ) {
        releaseVoiceEnhance()
        if (!NaConfig.noiseSuppressAndVoiceEnhance.Bool()) return
        if (AutomaticGainControl.isAvailable()) {
            automaticGainControl = runCatching {
                AutomaticGainControl.create(
                    audioRecord.audioSessionId
                )?.also { it.enabled = true }
            }.getOrNull()
        }
        if (AcousticEchoCanceler.isAvailable()) {
            acousticEchoCanceler = runCatching {
                AcousticEchoCanceler.create(
                    audioRecord.audioSessionId
                )?.also { it.enabled = true }
            }.getOrNull()
        }
        if (NoiseSuppressor.isAvailable()) {
            noiseSuppressor = runCatching {
                NoiseSuppressor.create(
                    audioRecord.audioSessionId
                )?.also { it.enabled = true }
            }.getOrNull()
        }
    }

    fun releaseVoiceEnhance() {
        automaticGainControl?.let { runCatching { it.release() } }
        automaticGainControl = null
        acousticEchoCanceler?.let { runCatching { it.release() } }
        acousticEchoCanceler = null
        noiseSuppressor?.let { runCatching { it.release() } }
        noiseSuppressor = null
    }

    fun isAvailable(): Boolean {
        return AutomaticGainControl.isAvailable() || NoiseSuppressor.isAvailable() || AcousticEchoCanceler.isAvailable()
    }
}
