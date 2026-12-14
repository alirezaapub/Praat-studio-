package com.example.praat.audio

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import com.example.praat.engine.NativePraatBridge
import com.example.praat.model.LiveTelemetryFrame
import com.example.praat.model.SoundObject
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class AndroidAudioEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var recordJob: Job? = null
    private var playJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null

    private val _isMonitoring = MutableStateFlow(false)
    val isMonitoring: StateFlow<Boolean> = _isMonitoring.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordedDurationSec = MutableStateFlow(0.0)
    val recordedDurationSec: StateFlow<Double> = _recordedDurationSec.asStateFlow()

    private val _liveTelemetry = MutableStateFlow(LiveTelemetryFrame())
    val liveTelemetry: StateFlow<LiveTelemetryFrame> = _liveTelemetry.asStateFlow()

    private val _liveSpectrogramHistory = MutableStateFlow<List<FloatArray>>(emptyList())
    val liveSpectrogramHistory: StateFlow<List<FloatArray>> = _liveSpectrogramHistory.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackCursorSec = MutableStateFlow<Double?>(null)
    val playbackCursorSec: StateFlow<Double?> = _playbackCursorSec.asStateFlow()

    private val _micError = MutableStateFlow<String?>(null)
    val micError: StateFlow<String?> = _micError.asStateFlow()

    private val recordedChunks = Collections.synchronizedList(ArrayList<FloatArray>())
    var currentSampleRate: Int = 44100
        private set

    @SuppressLint("MissingPermission")
    fun startLiveMonitor(sampleRate: Int = 44100, startRecordingImmediately: Boolean = false) {
        if (_isMonitoring.value) {
            if (startRecordingImmediately) _isRecording.value = true
            return
        }
        _micError.value = null

        val candidateRates = listOf(sampleRate, 16000, 48000, 8000).distinct()
        val candidateSources = listOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.DEFAULT
        )

        var initializedRecord: AudioRecord? = null
        var negotiatedRate = sampleRate

        outer@ for (rate in candidateRates) {
            val minBuf = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) continue
            val bufBytes = max(minBuf * 2, 4096)

            for (src in candidateSources) {
                val candidate = try {
                    AudioRecord(
                        src,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufBytes
                    )
                } catch (_: Exception) {
                    null
                }
                if (candidate != null) {
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        initializedRecord = candidate
                        negotiatedRate = rate
                        break@outer
                    } else {
                        try {
                            candidate.release()
                        } catch (_: Exception) {
                        }
                    }
                }
            }
        }

        val rec = initializedRecord
        if (rec == null) {
            _micError.value = "AudioRecord could not initialize on this device or emulator."
            return
        }

        currentSampleRate = negotiatedRate
        audioRecord = rec
        recordedChunks.clear()
        _recordedDurationSec.value = 0.0
        _liveSpectrogramHistory.value = emptyList()
        _isMonitoring.value = true
        _isRecording.value = startRecordingImmediately

        try {
            rec.startRecording()
        } catch (_: Exception) {
            _isMonitoring.value = false
            _isRecording.value = false
            _micError.value = "Failed to start microphone recording stream."
            try {
                rec.release()
            } catch (_: Exception) {
            }
            audioRecord = null
            return
        }

        recordJob = scope.launch {
            val readBuffer = ShortArray(1024)
            val analysisWindowSize = 2048
            val ringWindow = FloatArray(analysisWindowSize)
            var ringPos = 0
            var totalRecordedSamples = 0L
            var lastUiEmitMs = 0L
            val specHistory = ArrayDeque<FloatArray>(160)

            while (isActive && _isMonitoring.value) {
                val readCount = rec.read(readBuffer, 0, readBuffer.size)
                if (readCount > 0) {
                    val floatChunk = FloatArray(readCount)
                    for (i in 0 until readCount) {
                        val f = readBuffer[i] / 32768f
                        floatChunk[i] = f
                        ringWindow[ringPos] = f
                        ringPos = (ringPos + 1) % analysisWindowSize
                    }
                    if (_isRecording.value) {
                        recordedChunks.add(floatChunk)
                        totalRecordedSamples += readCount
                        _recordedDurationSec.value = totalRecordedSamples.toDouble() / negotiatedRate
                    }

                    val now = System.currentTimeMillis()
                    if (now - lastUiEmitMs >= 33L) {
                        lastUiEmitMs = now
                        // Unwrap ring buffer chronologically
                        val ordered = FloatArray(analysisWindowSize)
                        val firstPart = analysisWindowSize - ringPos
                        System.arraycopy(ringWindow, ringPos, ordered, 0, firstPart)
                        System.arraycopy(ringWindow, 0, ordered, firstPart, ringPos)

                        val frame = NativePraatBridge.analyzeLiveFrame(
                            samples = ordered,
                            sampleRate = negotiatedRate,
                            maxFreqHz = 5000.0,
                            spectrumBins = 80
                        )
                        _liveTelemetry.value = frame
                        if (frame.spectrumDb.isNotEmpty()) {
                            if (specHistory.size >= 140) specHistory.removeFirst()
                            specHistory.addLast(frame.spectrumDb)
                            _liveSpectrogramHistory.value = specHistory.toList()
                        }
                    }
                } else if (readCount < 0) {
                    _micError.value = "Microphone stream interrupted (code $readCount)."
                    _isMonitoring.value = false
                    _isRecording.value = false
                    break
                }
            }
        }
    }

    fun toggleRecording(record: Boolean) {
        if (record && !_isRecording.value) {
            recordedChunks.clear()
            _recordedDurationSec.value = 0.0
        }
        _isRecording.value = record
    }

    fun stopLiveMonitorAndBuildSound(id: Int, name: String): SoundObject? {
        val samples = extractRecordedSamples()
        stopLiveMonitor()
        if (samples.isEmpty()) return null
        return SoundObject(id = id, name = name, sampleRate = currentSampleRate, samples = samples)
    }

    fun commitRecordingKeepMonitoring(id: Int, name: String): SoundObject? {
        _isRecording.value = false
        val samples = extractRecordedSamples()
        recordedChunks.clear()
        _recordedDurationSec.value = 0.0
        if (samples.isEmpty()) return null
        return SoundObject(id = id, name = name, sampleRate = currentSampleRate, samples = samples)
    }

    private fun extractRecordedSamples(): FloatArray {
        val snapshot = synchronized(recordedChunks) { recordedChunks.toList() }
        val total = snapshot.sumOf { it.size }
        if (total == 0) return FloatArray(0)
        val out = FloatArray(total)
        var offset = 0
        for (chunk in snapshot) {
            System.arraycopy(chunk, 0, out, offset, chunk.size)
            offset += chunk.size
        }
        return out
    }

    fun stopLiveMonitor() {
        _isMonitoring.value = false
        _isRecording.value = false
        recordJob?.cancel()
        recordJob = null
        try {
            audioRecord?.stop()
        } catch (_: Exception) {
        }
        try {
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
    }

    fun playSoundRange(sound: SoundObject, startSec: Double, endSec: Double) {
        stopPlayback()
        val sr = sound.sampleRate
        val startIdx = max(0, (startSec * sr).roundToInt())
        val endIdx = min(sound.samples.size, (endSec * sr).roundToInt())
        val count = endIdx - startIdx
        if (count <= 0) return

        val pcm = ShortArray(count)
        for (i in 0 until count) {
            pcm[i] = (sound.samples[startIdx + i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
        }

        val minBuf = AudioTrack.getMinBufferSize(
            sr,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (_: Exception) {
            null
        } ?: return

        audioTrack = track
        _isPlaying.value = true
        _playbackCursorSec.value = startSec

        playJob = scope.launch {
            try {
                track.play()
                val chunkSize = 1024
                var offset = 0
                while (isActive && offset < pcm.size) {
                    val toWrite = min(chunkSize, pcm.size - offset)
                    val written = track.write(pcm, offset, toWrite)
                    if (written <= 0) break
                    offset += written
                    _playbackCursorSec.value = startSec + offset.toDouble() / sr
                }
                val totalMs = ((count.toDouble() / sr) * 1000.0).toLong().coerceAtMost(250L)
                delay(totalMs)
            } catch (_: Exception) {
            } finally {
                _isPlaying.value = false
                _playbackCursorSec.value = null
                try {
                    track.stop()
                    track.release()
                } catch (_: Exception) {
                }
                if (audioTrack === track) audioTrack = null
            }
        }
    }

    fun stopPlayback() {
        playJob?.cancel()
        playJob = null
        _isPlaying.value = false
        _playbackCursorSec.value = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    fun release() {
        stopLiveMonitor()
        stopPlayback()
        scope.cancel()
    }
}
