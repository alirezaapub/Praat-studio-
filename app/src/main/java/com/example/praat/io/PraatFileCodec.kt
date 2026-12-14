package com.example.praat.io

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.praat.model.*
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min

object PraatFileCodec {

    fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx) ?: "imported"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "imported"
    }

    fun readAudioUri(context: Context, uri: Uri, objectId: Int): SoundObject? {
        val name = queryDisplayName(context, uri).substringBeforeLast('.')
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (bytes.size >= 44 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") {
            decodeWav(bytes, objectId, name)?.let { return it }
        }
        return decodeViaMediaCodec(context, uri, objectId, name)
    }

    fun decodeWav(bytes: ByteArray, objectId: Int, name: String): SoundObject? {
        if (bytes.size < 44) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null

        var audioFormat = 1
        var channels = 1
        var sampleRate = 44100
        var bitsPerSample = 16
        var dataOffset = -1
        var dataSize = 0

        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4)
            val chunkSize = buf.getInt(pos + 4)
            val chunkDataPos = pos + 8
            if (chunkId == "fmt " && chunkSize >= 16 && chunkDataPos + 16 <= bytes.size) {
                audioFormat = buf.getShort(chunkDataPos).toInt() and 0xFFFF
                channels = buf.getShort(chunkDataPos + 2).toInt() and 0xFFFF
                sampleRate = buf.getInt(chunkDataPos + 4)
                bitsPerSample = buf.getShort(chunkDataPos + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = chunkDataPos
                dataSize = min(chunkSize, bytes.size - chunkDataPos)
                break
            }
            pos = chunkDataPos + chunkSize + (chunkSize and 1)
        }

        if (dataOffset < 0 || dataSize <= 0 || channels <= 0) return null
        val bytesPerSample = max(1, bitsPerSample / 8)
        val frameSize = bytesPerSample * channels
        val numFrames = dataSize / frameSize
        if (numFrames <= 0) return null

        val left = FloatArray(numFrames)
        val right = if (channels >= 2) FloatArray(numFrames) else null

        for (i in 0 until numFrames) {
            for (ch in 0 until min(channels, 2)) {
                val p = dataOffset + i * frameSize + ch * bytesPerSample
                val sample = when {
                    audioFormat == 3 && bitsPerSample == 32 -> buf.getFloat(p)
                    bitsPerSample == 16 -> buf.getShort(p).toFloat() / 32768f
                    bitsPerSample == 24 -> {
                        val b0 = bytes[p].toInt() and 0xFF
                        val b1 = bytes[p + 1].toInt() and 0xFF
                        val b2 = bytes[p + 2].toInt()
                        val v = (b2 shl 16) or (b1 shl 8) or b0
                        v.toFloat() / 8388608f
                    }
                    bitsPerSample == 32 -> buf.getInt(p).toFloat() / 2147483648f
                    bitsPerSample == 8 -> ((bytes[p].toInt() and 0xFF) - 128) / 128f
                    else -> 0f
                }.coerceIn(-1f, 1f)
                if (ch == 0) left[i] = sample else right?.set(i, sample)
            }
        }
        return SoundObject(objectId, name, sampleRate, left, right)
    }

    private fun decodeViaMediaCodec(context: Context, uri: Uri, objectId: Int, name: String): SoundObject? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var trackIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    trackIdx = i
                    format = f
                    break
                }
            }
            if (trackIdx < 0 || format == null) return null
            extractor.selectTrack(trackIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44100
            var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 1

            val codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(inBuf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx >= 0) {
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val chunk = ByteArray(info.size)
                        outBuf.position(info.offset)
                        outBuf.get(chunk)
                        pcmOut.write(chunk)
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
            }
            codec.stop()
            codec.release()

            val rawBytes = pcmOut.toByteArray()
            val shortCount = rawBytes.size / 2
            val frames = shortCount / max(1, channelCount)
            if (frames <= 0) return null
            val bb = ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN)
            val left = FloatArray(frames)
            val right = if (channelCount >= 2) FloatArray(frames) else null
            for (i in 0 until frames) {
                left[i] = (bb.getShort().toFloat() / 32768f).coerceIn(-1f, 1f)
                if (channelCount >= 2) {
                    right?.set(i, (bb.getShort().toFloat() / 32768f).coerceIn(-1f, 1f))
                    for (extra in 2 until channelCount) bb.getShort()
                }
            }
            SoundObject(objectId, name, sampleRate, left, right)
        } catch (_: Exception) {
            null
        } finally {
            extractor.release()
        }
    }

    fun writeWav(sound: SoundObject, output: OutputStream) {
        val channels = sound.channels
        val sampleRate = sound.sampleRate
        val numFrames = sound.samples.size
        val dataSize = numFrames * channels * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray())
        header.putInt(36 + dataSize)
        header.put("WAVE".toByteArray())
        header.put("fmt ".toByteArray())
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(sampleRate * channels * 2)
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray())
        header.putInt(dataSize)
        output.write(header.array())

        val buf = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until numFrames) {
            if (buf.remaining() < channels * 2) {
                output.write(buf.array(), 0, buf.position())
                buf.clear()
            }
            val l = (sound.samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
            buf.putShort(l)
            if (channels == 2) {
                val r = ((sound.rightSamples?.getOrNull(i) ?: sound.samples[i]).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                buf.putShort(r)
            }
        }
        if (buf.position() > 0) {
            output.write(buf.array(), 0, buf.position())
        }
        output.flush()
    }

    // ========================================================================
    // Official Praat .TextGrid Parser & Serializer (Long & Short text formats)
    // ========================================================================
    fun serializeTextGrid(tg: TextGridObject): String {
        val sb = StringBuilder()
        sb.appendLine("File type = \"ooTextFile\"")
        sb.appendLine("Object class = \"TextGrid\"")
        sb.appendLine()
        sb.appendLine("xmin = ${tg.xmin}")
        sb.appendLine("xmax = ${tg.xmax}")
        sb.appendLine("tiers? <exists>")
        sb.appendLine("size = ${tg.tiers.size}")
        sb.appendLine("item []:")
        tg.tiers.forEachIndexed { idx, tier ->
            sb.appendLine("    item [${idx + 1}]:")
            when (tier) {
                is IntervalTier -> {
                    sb.appendLine("        class = \"IntervalTier\"")
                    sb.appendLine("        name = \"${tier.name.replace("\"", "\"\"")}\"")
                    sb.appendLine("        xmin = ${tg.xmin}")
                    sb.appendLine("        xmax = ${tg.xmax}")
                    sb.appendLine("        intervals: size = ${tier.intervals.size}")
                    tier.intervals.forEachIndexed { iIdx, iv ->
                        sb.appendLine("        intervals [${iIdx + 1}]:")
                        sb.appendLine("            xmin = ${iv.xmin}")
                        sb.appendLine("            xmax = ${iv.xmax}")
                        sb.appendLine("            text = \"${iv.text.replace("\"", "\"\"")}\"")
                    }
                }
                is PointTier -> {
                    sb.appendLine("        class = \"TextTier\"")
                    sb.appendLine("        name = \"${tier.name.replace("\"", "\"\"")}\"")
                    sb.appendLine("        xmin = ${tg.xmin}")
                    sb.appendLine("        xmax = ${tg.xmax}")
                    sb.appendLine("        points: size = ${tier.points.size}")
                    tier.points.forEachIndexed { pIdx, pt ->
                        sb.appendLine("        points [${pIdx + 1}]:")
                        sb.appendLine("            number = ${pt.time}")
                        sb.appendLine("            mark = \"${pt.mark.replace("\"", "\"\"")}\"")
                    }
                }
            }
        }
        return sb.toString()
    }

    fun parseTextGrid(rawText: String, id: Int, name: String): TextGridObject? {
        val tokens = tokenizePraatText(rawText)
        if (tokens.size < 6) return null
        // Find xmin, xmax, size
        var i = 0
        fun nextDouble(): Double? {
            while (i < tokens.size) {
                val d = tokens[i++].toDoubleOrNull()
                if (d != null) return d
            }
            return null
        }
        fun nextString(): String? {
            while (i < tokens.size) {
                val t = tokens[i++]
                if (t.startsWith("\"") && t.endsWith("\"") && t.length >= 2) {
                    return t.substring(1, t.length - 1).replace("\"\"", "\"")
                }
            }
            return null
        }

        // Skip File type and Object class strings
        nextString() // ooTextFile
        nextString() // TextGrid
        val xmin = nextDouble() ?: 0.0
        val xmax = nextDouble() ?: 1.0
        val tierCount = nextDouble()?.toInt() ?: return null
        val tiers = ArrayList<TextGridTier>(tierCount)

        for (tIdx in 0 until tierCount) {
            val tierClass = nextString() ?: break
            val tierName = nextString() ?: "tier_${tIdx + 1}"
            nextDouble() // tier xmin
            nextDouble() // tier xmax
            val itemSize = nextDouble()?.toInt() ?: 0
            if (tierClass.equals("IntervalTier", ignoreCase = true)) {
                val intervals = ArrayList<TextInterval>(itemSize)
                for (k in 0 until itemSize) {
                    val iMin = nextDouble() ?: break
                    val iMax = nextDouble() ?: break
                    val iText = nextString() ?: ""
                    intervals.add(TextInterval(iMin, iMax, iText))
                }
                tiers.add(IntervalTier(tierName, intervals))
            } else {
                val points = ArrayList<TextPoint>(itemSize)
                for (k in 0 until itemSize) {
                    val pTime = nextDouble() ?: break
                    val pMark = nextString() ?: ""
                    points.add(TextPoint(pTime, pMark))
                }
                tiers.add(PointTier(tierName, points))
            }
        }
        if (tiers.isEmpty()) return null
        return TextGridObject(id, name, xmin, xmax, tiers)
    }

    private fun tokenizePraatText(text: String): List<String> {
        val tokens = ArrayList<String>()
        var idx = 0
        val n = text.length
        while (idx < n) {
            val c = text[idx]
            when {
                c.isWhitespace() -> idx++
                c == '"' -> {
                    val start = idx++
                    while (idx < n) {
                        if (text[idx] == '"') {
                            if (idx + 1 < n && text[idx + 1] == '"') {
                                idx += 2
                            } else {
                                idx++
                                break
                            }
                        } else {
                            idx++
                        }
                    }
                    tokens.add(text.substring(start, idx))
                }
                c.isDigit() || c == '-' || c == '.' -> {
                    val start = idx++
                    while (idx < n && (text[idx].isDigit() || text[idx] == '.' || text[idx] == 'e' || text[idx] == 'E' || text[idx] == '-' || text[idx] == '+')) {
                        idx++
                    }
                    val tok = text.substring(start, idx)
                    if (tok.toDoubleOrNull() != null) tokens.add(tok)
                }
                else -> idx++
            }
        }
        return tokens
    }

    fun serializeTableCsv(table: TableObject): String {
        val sb = StringBuilder()
        sb.appendLine(table.columns.joinToString(",") { escapeCsv(it) })
        for (row in table.rows) {
            sb.appendLine(row.joinToString(",") { escapeCsv(it) })
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else value
    }

    fun writeBitmapPng(bitmap: Bitmap, output: OutputStream) {
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
        output.flush()
    }

    fun readTextUri(context: Context, uri: Uri): String? {
        return context.contentResolver.openInputStream(uri)?.use { stream: InputStream ->
            stream.bufferedReader().readText()
        }
    }
}
