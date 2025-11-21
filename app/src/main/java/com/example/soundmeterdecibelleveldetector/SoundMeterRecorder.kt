package com.example.soundmeterdecibelleveldetector

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Records microphone input and converts the raw signal to decibel (dB) readings.
 */
class SoundMeterRecorder {
    private val sampleRate = 44100
    private val channelConfig = AudioFormat.CHANNEL_IN_MONO
    private val audioEncoding = AudioFormat.ENCODING_PCM_16BIT
    private val minBufferSize =
        AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioEncoding).let { size ->
            if (size == AudioRecord.ERROR || size == AudioRecord.ERROR_BAD_VALUE) {
                sampleRate
            } else {
                size
            }
        }

    private val bufferSizeInBytes = max(minBufferSize, sampleRate)

    private var audioRecord: AudioRecord? = null
    private var recordingJob: Job? = null

    fun start(scope: CoroutineScope, onLevelUpdate: (Float) -> Unit) {
        if (recordingJob?.isActive == true) return

        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            channelConfig,
            audioEncoding,
            bufferSizeInBytes
        )

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }

        audioRecord = recorder
        recorder.startRecording()

        recordingJob = scope.launch(Dispatchers.Default) {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val buffer = ShortArray(bufferSizeInBytes / 2)
            val maxAmplitude = Short.MAX_VALUE.toFloat()
            val minAmplitude = 1e-9f

            while (isActive && recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val read = recorder.read(buffer, 0, buffer.size)
                if (read > 0) {
                    var sum = 0f
                    for (index in 0 until read) {
                        val normalized = buffer[index] / maxAmplitude
                        sum += normalized * normalized
                    }
                    val mean = sum / read
                    val rms = sqrt(mean)
                    val db = (20f * log10(max(rms, minAmplitude)) + DB_OFFSET)
                        .coerceIn(0f, MAX_DB)

                    withContext(Dispatchers.Main) {
                        onLevelUpdate(db)
                    }
                }
            }
        }
    }

    fun stop() {
        recordingJob?.cancel()
        recordingJob = null
        audioRecord?.apply {
            try {
                if (recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    stop()
                }
            } catch (_: IllegalStateException) {
            } finally {
                release()
            }
        }
        audioRecord = null
    }

    companion object {
        private const val DB_OFFSET = 90f
        const val MAX_DB = 120f
    }
}
