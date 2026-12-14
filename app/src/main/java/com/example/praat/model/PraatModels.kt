package com.example.praat.model

import kotlin.math.max

enum class PraatObjectType(val badge: String) {
    SOUND("Sound"),
    PITCH("Pitch"),
    FORMANT("Formant"),
    INTENSITY("Intensity"),
    SPECTROGRAM("Spectrogram"),
    SPECTRUM("Spectrum"),
    HARMONICITY("Harmonicity"),
    POINT_PROCESS("PointProcess"),
    MFCC("MFCC"),
    TEXT_GRID("TextGrid"),
    TABLE("Table"),
    MATRIX("Matrix")
}

sealed interface PraatObject {
    val id: Int
    val name: String
    val type: PraatObjectType
    val summary: String
}

data class SoundObject(
    override val id: Int,
    override val name: String,
    val sampleRate: Int,
    val samples: FloatArray,
    val rightSamples: FloatArray? = null
) : PraatObject {
    override val type = PraatObjectType.SOUND
    val durationSec: Double get() = samples.size.toDouble() / max(1, sampleRate)
    val channels: Int get() = if (rightSamples != null) 2 else 1
    override val summary: String
        get() = String.format("%.3f s • %d Hz • %s", durationSec, sampleRate, if (channels == 2) "Stereo" else "Mono")

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SoundObject) return false
        return id == other.id && name == other.name && sampleRate == other.sampleRate &&
            samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int = 31 * id + name.hashCode()
}

data class PitchObject(
    override val id: Int,
    override val name: String,
    val dt: Double,
    val t1: Double,
    val floorHz: Double,
    val ceilingHz: Double,
    val f0: FloatArray,
    val strength: FloatArray
) : PraatObject {
    override val type = PraatObjectType.PITCH
    val voicedCount: Int get() = f0.count { it > 0f }
    val meanF0: Double
        get() {
            val voiced = f0.filter { it > 0f }
            return if (voiced.isEmpty()) 0.0 else voiced.average()
        }
    override val summary: String
        get() = String.format("%d frames (%d voiced) • mean %.1f Hz", f0.size, voicedCount, meanF0)

    override fun equals(other: Any?): Boolean = (other as? PitchObject)?.id == id && (other as? PitchObject)?.name == name
    override fun hashCode(): Int = 31 * id + name.hashCode()
}

data class FormantFrameData(
    val time: Float,
    val nFormants: Int,
    val frequencies: FloatArray,
    val bandwidths: FloatArray
)

data class FormantObject(
    override val id: Int,
    override val name: String,
    val dt: Double,
    val t1: Double,
    val maxFormantHz: Double,
    val frames: List<FormantFrameData>
) : PraatObject {
    override val type = PraatObjectType.FORMANT
    override val summary: String
        get() = String.format("%d frames • ceiling %.0f Hz", frames.size, maxFormantHz)
}

data class IntensityObject(
    override val id: Int,
    override val name: String,
    val dt: Double,
    val t1: Double,
    val db: FloatArray
) : PraatObject {
    override val type = PraatObjectType.INTENSITY
    val meanDb: Double
        get() {
            val valid = db.filter { it > -150f }
            return if (valid.isEmpty()) 0.0 else valid.average()
        }
    override val summary: String
        get() = String.format("%d frames • mean %.1f dB", db.size, meanDb)

    override fun equals(other: Any?): Boolean = (other as? IntensityObject)?.id == id
    override fun hashCode(): Int = id
}

data class SpectrogramObject(
    override val id: Int,
    override val name: String,
    val numFrames: Int,
    val numBins: Int,
    val dt: Double,
    val t1: Double,
    val df: Double,
    val maxFreqHz: Double,
    val dbValues: FloatArray
) : PraatObject {
    override val type = PraatObjectType.SPECTROGRAM
    override val summary: String
        get() = String.format("%d×%d • 0–%.0f Hz", numFrames, numBins, maxFreqHz)

    override fun equals(other: Any?): Boolean = (other as? SpectrogramObject)?.id == id
    override fun hashCode(): Int = id
}

data class SpectrumObject(
    override val id: Int,
    override val name: String,
    val df: Double,
    val maxFreqHz: Double,
    val dbValues: FloatArray
) : PraatObject {
    override val type = PraatObjectType.SPECTRUM
    override val summary: String
        get() = String.format("%d bins • %.1f Hz/bin", dbValues.size, df)

    override fun equals(other: Any?): Boolean = (other as? SpectrumObject)?.id == id
    override fun hashCode(): Int = id
}

data class HarmonicityObject(
    override val id: Int,
    override val name: String,
    val dt: Double,
    val t1: Double,
    val hnrDb: FloatArray
) : PraatObject {
    override val type = PraatObjectType.HARMONICITY
    val meanHnr: Double
        get() {
            val valid = hnrDb.filter { it > -100f }
            return if (valid.isEmpty()) 0.0 else valid.average()
        }
    override val summary: String
        get() = String.format("%d frames • mean %.1f dB HNR", hnrDb.size, meanHnr)

    override fun equals(other: Any?): Boolean = (other as? HarmonicityObject)?.id == id
    override fun hashCode(): Int = id
}

data class PointProcessObject(
    override val id: Int,
    override val name: String,
    val durationSec: Double,
    val pulses: FloatArray
) : PraatObject {
    override val type = PraatObjectType.POINT_PROCESS
    override val summary: String
        get() = String.format("%d glottal pulses • %.3f s", pulses.size, durationSec)

    override fun equals(other: Any?): Boolean = (other as? PointProcessObject)?.id == id
    override fun hashCode(): Int = id
}

data class MfccObject(
    override val id: Int,
    override val name: String,
    val numFrames: Int,
    val numCoeffs: Int,
    val dt: Double,
    val t1: Double,
    val coeffs: FloatArray
) : PraatObject {
    override val type = PraatObjectType.MFCC
    override val summary: String
        get() = String.format("%d frames × %d coefficients", numFrames, numCoeffs)

    override fun equals(other: Any?): Boolean = (other as? MfccObject)?.id == id
    override fun hashCode(): Int = id
}

data class TextInterval(
    val xmin: Double,
    val xmax: Double,
    val text: String
)

data class TextPoint(
    val time: Double,
    val mark: String
)

sealed interface TextGridTier {
    val name: String
}

data class IntervalTier(
    override val name: String,
    val intervals: List<TextInterval>
) : TextGridTier

data class PointTier(
    override val name: String,
    val points: List<TextPoint>
) : TextGridTier

data class TextGridObject(
    override val id: Int,
    override val name: String,
    val xmin: Double,
    val xmax: Double,
    val tiers: List<TextGridTier>
) : PraatObject {
    override val type = PraatObjectType.TEXT_GRID
    override val summary: String
        get() = String.format("%d tiers • %.3f s", tiers.size, xmax - xmin)
}

data class TableObject(
    override val id: Int,
    override val name: String,
    val columns: List<String>,
    val rows: List<List<String>>
) : PraatObject {
    override val type = PraatObjectType.TABLE
    override val summary: String
        get() = String.format("%d rows × %d columns", rows.size, columns.size)
}

data class MatrixObject(
    override val id: Int,
    override val name: String,
    val rows: Int,
    val cols: Int,
    val xmin: Double,
    val xmax: Double,
    val data: FloatArray
) : PraatObject {
    override val type = PraatObjectType.MATRIX
    override val summary: String
        get() = String.format("%d×%d matrix", rows, cols)

    override fun equals(other: Any?): Boolean = (other as? MatrixObject)?.id == id
    override fun hashCode(): Int = id
}

data class LiveTelemetryFrame(
    val f0Hz: Float = 0f,
    val rmsDb: Float = -100f,
    val f1Hz: Float = 0f,
    val f2Hz: Float = 0f,
    val f3Hz: Float = 0f,
    val peakAbs: Float = 0f,
    val spectrumDb: FloatArray = FloatArray(0),
    val waveformPreview: FloatArray = FloatArray(0)
)
