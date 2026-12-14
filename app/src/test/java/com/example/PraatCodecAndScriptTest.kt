package com.example

import com.example.praat.io.PraatFileCodec
import com.example.praat.model.*
import com.example.praat.script.PraatScriptEngine
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

class PraatCodecAndScriptTest {

    @Test
    fun textGridRoundTripPreservesTiersAndIntervals() {
        val original = TextGridObject(
            id = 1,
            name = "test_utterance",
            xmin = 0.0,
            xmax = 1.2,
            tiers = listOf(
                IntervalTier(
                    "words",
                    listOf(
                        TextInterval(0.0, 0.5, "hello"),
                        TextInterval(0.5, 1.2, "praat")
                    )
                ),
                PointTier(
                    "events",
                    listOf(TextPoint(0.25, "burst"))
                )
            )
        )
        val serialized = PraatFileCodec.serializeTextGrid(original)
        val parsed = PraatFileCodec.parseTextGrid(serialized, 2, "test_utterance")
        assertNotNull(parsed)
        assertEquals(2, parsed!!.tiers.size)
        val tier0 = parsed.tiers[0] as IntervalTier
        assertEquals("words", tier0.name)
        assertEquals(2, tier0.intervals.size)
        assertEquals("hello", tier0.intervals[0].text)
        assertEquals("praat", tier0.intervals[1].text)
        val tier1 = parsed.tiers[1] as PointTier
        assertEquals("burst", tier1.points[0].mark)
    }

    @Test
    fun wavEncodeAndDecodeRoundTrip() {
        val sr = 16000
        val samples = FloatArray(1600) { i -> kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sr).toFloat() * 0.5f }
        val sound = SoundObject(1, "sine", sr, samples)
        val baos = ByteArrayOutputStream()
        PraatFileCodec.writeWav(sound, baos)
        val decoded = PraatFileCodec.decodeWav(baos.toByteArray(), 2, "sine")
        assertNotNull(decoded)
        assertEquals(sr, decoded!!.sampleRate)
        assertEquals(1600, decoded.samples.size)
        assertEquals(samples[100], decoded.samples[100], 0.001f)
    }

    @Test
    fun scriptEngineEvaluatesVariablesLoopsAndInfo() {
        val objects = mutableListOf<PraatObject>()
        val info = StringBuilder()
        var nextId = 1
        val engine = PraatScriptEngine(
            getObjects = { objects },
            addObject = { objects.add(it) },
            removeObjectById = { id -> objects.removeAll { it.id == id } },
            nextId = { nextId++ },
            appendInfo = { info.appendLine(it) },
            clearInfo = { info.clear() }
        )
        val script = """
            clearinfo
            sum = 0
            for i from 1 to 4
                sum = sum + i
            endfor
            writeInfoLine: "Sum = ", sum
        """.trimIndent()
        engine.execute(script, emptyList())
        assertTrue(info.toString().contains("Sum = 10"))
    }
}
