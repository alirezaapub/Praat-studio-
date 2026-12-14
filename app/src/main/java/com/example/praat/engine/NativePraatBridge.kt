package com.example.praat.engine

import com.example.praat.model.*
import kotlin.math.abs

object NativePraatBridge {
    private var nativeLoaded = false

    init {
        try {
            System.loadLibrary("praat_ndk")
            nativeLoaded = true
        } catch (_: UnsatisfiedLinkError) {
            nativeLoaded = false
        }
    }

    val isNativeAvailable: Boolean get() = nativeLoaded

    private external fun nativeToPitch(
        samples: FloatArray, sampleRate: Double,
        timeStep: Double, pitchFloor: Double, pitchCeiling: Double,
        silenceThreshold: Double, voicingThreshold: Double,
        octaveCost: Double, octaveJumpCost: Double, voicedUnvoicedCost: Double,
        crossCorrelation: Boolean
    ): FloatArray

    private external fun nativeToFormantBurg(
        samples: FloatArray, sampleRate: Double,
        timeStep: Double, maxFormants: Int, maxFormantHz: Double,
        windowLengthSec: Double, preEmphasisHz: Double
    ): FloatArray

    private external fun nativeToIntensity(
        samples: FloatArray, sampleRate: Double,
        minPitchHz: Double, timeStep: Double, subtractMean: Boolean
    ): FloatArray

    private external fun nativeToHarmonicity(
        samples: FloatArray, sampleRate: Double,
        timeStep: Double, minPitchHz: Double, silenceThreshold: Double, periodsPerWindow: Double
    ): FloatArray

    private external fun nativeToSpectrogram(
        samples: FloatArray, sampleRate: Double,
        windowLengthSec: Double, maxFreqHz: Double, timeStep: Double,
        freqStepHz: Double, windowType: Int, preEmphasis: Boolean
    ): FloatArray

    private external fun nativeToSpectrum(
        samples: FloatArray, sampleRate: Double,
        maxFreqHz: Double, maxBins: Int
    ): FloatArray

    private external fun nativeToMfcc(
        samples: FloatArray, sampleRate: Double,
        numCoeffs: Int, windowLengthSec: Double, timeStep: Double
    ): FloatArray

    private external fun nativeToPointProcess(
        samples: FloatArray, sampleRate: Double,
        pitchFloor: Double, pitchCeiling: Double
    ): FloatArray

    private external fun nativeVoiceReport(
        samples: FloatArray, sampleRate: Double,
        pitchFloor: Double, pitchCeiling: Double
    ): String

    private external fun nativeSynthesizeFormula(
        formula: String, durationSec: Double, sampleRate: Double
    ): FloatArray

    private external fun nativeSynthesizeVowel(
        f0Hz: Double, f1Hz: Double, f2Hz: Double, f3Hz: Double, f4Hz: Double,
        durationSec: Double, sampleRate: Double
    ): FloatArray

    private external fun nativeFilterPassHannBand(
        samples: FloatArray, sampleRate: Double,
        fromFreqHz: Double, toFreqHz: Double, smoothingHz: Double
    ): FloatArray

    private external fun nativePsolaShift(
        samples: FloatArray, sampleRate: Double,
        pitchFactor: Double, durationFactor: Double,
        pitchFloor: Double, pitchCeiling: Double
    ): FloatArray

    private external fun nativeResample(
        samples: FloatArray, srcRate: Double, dstRate: Double
    ): FloatArray

    private external fun nativeAnalyzeLiveFrame(
        samples: FloatArray, sampleRate: Double,
        maxFreqHz: Double, spectrumBins: Int
    ): FloatArray

    fun computePitch(
        id: Int,
        sound: SoundObject,
        timeStep: Double = 0.0,
        pitchFloor: Double = 75.0,
        pitchCeiling: Double = 600.0,
        silenceThreshold: Double = 0.03,
        voicingThreshold: Double = 0.45,
        octaveCost: Double = 0.01,
        octaveJumpCost: Double = 0.35,
        voicedUnvoicedCost: Double = 0.14,
        crossCorrelation: Boolean = false
    ): PitchObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return PitchObject(id, sound.name, 0.01, 0.0, pitchFloor, pitchCeiling, FloatArray(0), FloatArray(0))
        }
        val raw = nativeToPitch(
            sound.samples, sound.sampleRate.toDouble(),
            timeStep, pitchFloor, pitchCeiling,
            silenceThreshold, voicingThreshold,
            octaveCost, octaveJumpCost, voicedUnvoicedCost, crossCorrelation
        )
        if (raw.size < 3) {
            return PitchObject(id, sound.name, 0.01, 0.0, pitchFloor, pitchCeiling, FloatArray(0), FloatArray(0))
        }
        val dt = raw[0].toDouble()
        val t1 = raw[1].toDouble()
        val count = raw[2].toInt().coerceAtLeast(0)
        val f0 = FloatArray(count)
        val str = FloatArray(count)
        for (i in 0 until count) {
            f0[i] = raw.getOrElse(3 + i) { 0f }
            str[i] = raw.getOrElse(3 + count + i) { 0f }
        }
        return PitchObject(id, sound.name, dt, t1, pitchFloor, pitchCeiling, f0, str)
    }

    fun computeFormantBurg(
        id: Int,
        sound: SoundObject,
        timeStep: Double = 0.0,
        maxFormants: Int = 5,
        maxFormantHz: Double = 5500.0,
        windowLengthSec: Double = 0.025,
        preEmphasisHz: Double = 50.0
    ): FormantObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return FormantObject(id, sound.name, 0.00625, 0.0, maxFormantHz, emptyList())
        }
        val raw = nativeToFormantBurg(
            sound.samples, sound.sampleRate.toDouble(),
            timeStep, maxFormants, maxFormantHz, windowLengthSec, preEmphasisHz
        )
        if (raw.size < 3) {
            return FormantObject(id, sound.name, 0.00625, 0.0, maxFormantHz, emptyList())
        }
        val dt = raw[0].toDouble()
        val t1 = raw[1].toDouble()
        val numFrames = raw[2].toInt().coerceAtLeast(0)
        val frames = ArrayList<FormantFrameData>(numFrames)
        for (i in 0 until numFrames) {
            val base = 3 + i * 12
            if (base + 11 >= raw.size) break
            val freqs = FloatArray(5) { k -> raw[base + 2 + k] }
            val bws = FloatArray(5) { k -> raw[base + 7 + k] }
            frames.add(
                FormantFrameData(
                    time = raw[base],
                    nFormants = raw[base + 1].toInt(),
                    frequencies = freqs,
                    bandwidths = bws
                )
            )
        }
        return FormantObject(id, sound.name, dt, t1, maxFormantHz, frames)
    }

    fun computeIntensity(
        id: Int,
        sound: SoundObject,
        minPitchHz: Double = 100.0,
        timeStep: Double = 0.0,
        subtractMean: Boolean = true
    ): IntensityObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return IntensityObject(id, sound.name, 0.01, 0.0, FloatArray(0))
        }
        val raw = nativeToIntensity(sound.samples, sound.sampleRate.toDouble(), minPitchHz, timeStep, subtractMean)
        if (raw.size < 3) return IntensityObject(id, sound.name, 0.01, 0.0, FloatArray(0))
        val count = raw[2].toInt().coerceAtLeast(0)
        val db = FloatArray(count) { i -> raw.getOrElse(3 + i) { -200f } }
        return IntensityObject(id, sound.name, raw[0].toDouble(), raw[1].toDouble(), db)
    }

    fun computeHarmonicity(
        id: Int,
        sound: SoundObject,
        timeStep: Double = 0.01,
        minPitchHz: Double = 75.0,
        silenceThreshold: Double = 0.1,
        periodsPerWindow: Double = 4.5
    ): HarmonicityObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return HarmonicityObject(id, sound.name, timeStep, 0.0, FloatArray(0))
        }
        val raw = nativeToHarmonicity(
            sound.samples, sound.sampleRate.toDouble(),
            timeStep, minPitchHz, silenceThreshold, periodsPerWindow
        )
        if (raw.size < 3) return HarmonicityObject(id, sound.name, timeStep, 0.0, FloatArray(0))
        val count = raw[2].toInt().coerceAtLeast(0)
        val hnr = FloatArray(count) { i -> raw.getOrElse(3 + i) { -200f } }
        return HarmonicityObject(id, sound.name, raw[0].toDouble(), raw[1].toDouble(), hnr)
    }

    fun computeSpectrogram(
        id: Int,
        sound: SoundObject,
        windowLengthSec: Double = 0.005,
        maxFreqHz: Double = 5000.0,
        timeStep: Double = 0.002,
        freqStepHz: Double = 20.0,
        windowType: Int = 0,
        preEmphasis: Boolean = true
    ): SpectrogramObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return SpectrogramObject(id, sound.name, 0, 0, timeStep, 0.0, freqStepHz, maxFreqHz, FloatArray(0))
        }
        val raw = nativeToSpectrogram(
            sound.samples, sound.sampleRate.toDouble(),
            windowLengthSec, maxFreqHz, timeStep, freqStepHz, windowType, preEmphasis
        )
        if (raw.size < 6) {
            return SpectrogramObject(id, sound.name, 0, 0, timeStep, 0.0, freqStepHz, maxFreqHz, FloatArray(0))
        }
        val numFrames = raw[0].toInt()
        val numBins = raw[1].toInt()
        val data = raw.copyOfRange(6, raw.size)
        return SpectrogramObject(
            id = id,
            name = sound.name,
            numFrames = numFrames,
            numBins = numBins,
            dt = raw[2].toDouble(),
            t1 = raw[3].toDouble(),
            df = raw[4].toDouble(),
            maxFreqHz = raw[5].toDouble(),
            dbValues = data
        )
    }

    fun computeSpectrum(
        id: Int,
        name: String,
        samples: FloatArray,
        sampleRate: Int,
        maxFreqHz: Double = 5000.0,
        maxBins: Int = 512
    ): SpectrumObject {
        if (!nativeLoaded || samples.size < 8) {
            return SpectrumObject(id, name, 20.0, maxFreqHz, FloatArray(0))
        }
        val raw = nativeToSpectrum(samples, sampleRate.toDouble(), maxFreqHz, maxBins)
        if (raw.size < 2) return SpectrumObject(id, name, 20.0, maxFreqHz, FloatArray(0))
        return SpectrumObject(id, name, raw[0].toDouble(), raw[1].toDouble(), raw.copyOfRange(2, raw.size))
    }

    fun computeMfcc(
        id: Int,
        sound: SoundObject,
        numCoeffs: Int = 12,
        windowLengthSec: Double = 0.015,
        timeStep: Double = 0.005
    ): MfccObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return MfccObject(id, sound.name, 0, numCoeffs, timeStep, 0.0, FloatArray(0))
        }
        val raw = nativeToMfcc(sound.samples, sound.sampleRate.toDouble(), numCoeffs, windowLengthSec, timeStep)
        if (raw.size < 4) return MfccObject(id, sound.name, 0, numCoeffs, timeStep, 0.0, FloatArray(0))
        return MfccObject(
            id = id,
            name = sound.name,
            numFrames = raw[0].toInt(),
            numCoeffs = raw[1].toInt(),
            dt = raw[2].toDouble(),
            t1 = raw[3].toDouble(),
            coeffs = raw.copyOfRange(4, raw.size)
        )
    }

    fun computePointProcess(
        id: Int,
        sound: SoundObject,
        pitchFloor: Double = 75.0,
        pitchCeiling: Double = 600.0
    ): PointProcessObject {
        if (!nativeLoaded || sound.samples.isEmpty()) {
            return PointProcessObject(id, sound.name, sound.durationSec, FloatArray(0))
        }
        val pulses = nativeToPointProcess(sound.samples, sound.sampleRate.toDouble(), pitchFloor, pitchCeiling)
        return PointProcessObject(id, sound.name, sound.durationSec, pulses)
    }

    fun computeVoiceReport(
        sound: SoundObject,
        pitchFloor: Double = 75.0,
        pitchCeiling: Double = 600.0
    ): String {
        if (!nativeLoaded || sound.samples.size < 256) {
            return "-- Voice report --\nInsufficient samples for voice analysis."
        }
        return nativeVoiceReport(sound.samples, sound.sampleRate.toDouble(), pitchFloor, pitchCeiling)
    }

    fun synthesizeFromFormula(formula: String, durationSec: Double, sampleRate: Int): FloatArray {
        if (!nativeLoaded) return FloatArray(0)
        return nativeSynthesizeFormula(formula, durationSec, sampleRate.toDouble())
    }

    fun synthesizeVowel(
        f0Hz: Double, f1Hz: Double, f2Hz: Double, f3Hz: Double, f4Hz: Double,
        durationSec: Double, sampleRate: Int
    ): FloatArray {
        if (!nativeLoaded) return FloatArray(0)
        return nativeSynthesizeVowel(f0Hz, f1Hz, f2Hz, f3Hz, f4Hz, durationSec, sampleRate.toDouble())
    }

    fun filterPassHannBand(
        samples: FloatArray,
        sampleRate: Int,
        fromFreqHz: Double,
        toFreqHz: Double,
        smoothingHz: Double
    ): FloatArray {
        if (!nativeLoaded || samples.isEmpty()) return samples
        return nativeFilterPassHannBand(samples, sampleRate.toDouble(), fromFreqHz, toFreqHz, smoothingHz)
    }

    fun psolaShift(
        samples: FloatArray,
        sampleRate: Int,
        pitchFactor: Double,
        durationFactor: Double,
        pitchFloor: Double = 75.0,
        pitchCeiling: Double = 600.0
    ): FloatArray {
        if (!nativeLoaded || samples.isEmpty()) return samples
        return nativePsolaShift(samples, sampleRate.toDouble(), pitchFactor, durationFactor, pitchFloor, pitchCeiling)
    }

    fun resample(samples: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (!nativeLoaded || samples.isEmpty()) return samples
        return nativeResample(samples, srcRate.toDouble(), dstRate.toDouble())
    }

    fun analyzeLiveFrame(
        samples: FloatArray,
        sampleRate: Int,
        maxFreqHz: Double = 5000.0,
        spectrumBins: Int = 96
    ): LiveTelemetryFrame {
        if (!nativeLoaded || samples.size < 256) {
            var peak = 0f
            for (s in samples) peak = maxOf(peak, abs(s))
            return LiveTelemetryFrame(peakAbs = peak, waveformPreview = samples)
        }
        val raw = nativeAnalyzeLiveFrame(samples, sampleRate.toDouble(), maxFreqHz, spectrumBins)
        if (raw.size < 6) return LiveTelemetryFrame(waveformPreview = samples)
        return LiveTelemetryFrame(
            f0Hz = raw[0],
            rmsDb = raw[1],
            f1Hz = raw[2],
            f2Hz = raw[3],
            f3Hz = raw[4],
            peakAbs = raw[5],
            spectrumDb = raw.copyOfRange(6, raw.size),
            waveformPreview = samples
        )
    }
}
