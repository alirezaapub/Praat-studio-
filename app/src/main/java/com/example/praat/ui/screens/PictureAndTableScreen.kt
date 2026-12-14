package com.example.praat.ui.screens

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.praat.model.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAcousticSignals
import com.example.praat.viewmodel.StudioUiState
import com.example.praat.viewmodel.StudioViewModel
import kotlin.math.max
import kotlin.math.min

@Composable
fun PictureAndTableScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onExportPicturePng: (Bitmap) -> Unit,
    onExportTableCsv: (TableObject) -> Unit,
    modifier: Modifier = Modifier
) {
    var subMode by remember(state.inspectedTableId) {
        mutableIntStateOf(if (state.inspectedTableId != null && state.objects.any { it.id == state.inspectedTableId }) 1 else 0)
    }

    val pictureObjects = state.objects.filter { it.id in state.pictureObjectIds }
        .ifEmpty { state.objects.filter { it.id in state.selectedIds } }
        .ifEmpty { state.objects.take(2) }

    val tables = state.objects.filterIsInstance<TableObject>()
    val activeTable = tables.firstOrNull { it.id == state.inspectedTableId } ?: tables.lastOrNull()

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SingleChoiceSegmentedButtonRow {
                SegmentedButton(
                    selected = subMode == 0,
                    onClick = { subMode = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Praat Picture") }
                SegmentedButton(
                    selected = subMode == 1,
                    onClick = { subMode = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Table (${tables.size})") }
            }

            if (subMode == 0) {
                Button(
                    onClick = {
                        val bmp = renderPraatPictureBitmap(pictureObjects)
                        onExportPicturePng(bmp)
                    },
                    enabled = pictureObjects.isNotEmpty(),
                    modifier = Modifier.testTag("btn_export_picture_png")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export PNG")
                }
            } else if (activeTable != null) {
                Button(
                    onClick = { onExportTableCsv(activeTable) },
                    modifier = Modifier.testTag("btn_export_table_csv")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export CSV")
                }
            }
        }

        if (subMode == 0) {
            PraatPictureCanvasView(pictureObjects, modifier = Modifier.fillMaxWidth().weight(1f))
        } else {
            TableInspectorView(activeTable, modifier = Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun PraatPictureCanvasView(
    objects: List<PraatObject>,
    modifier: Modifier = Modifier
) {
    val sig = LocalAcousticSignals.current
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        if (objects.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Select any object and tap Draw to render in Praat Picture.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF475569)
                )
            }
            return@Surface
        }

        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Praat Picture — " + objects.joinToString(" + ") { "${it.type.badge} ${it.name}" },
                style = MaterialTheme.typography.labelLarge,
                color = Color(0xFF0F172A)
            )
            Canvas(modifier = Modifier.fillMaxSize().weight(1f)) {
                val padL = 48f
                val padR = 16f
                val padT = 16f
                val padB = 34f
                val pw = (size.width - padL - padR).coerceAtLeast(10f)
                val ph = (size.height - padT - padB).coerceAtLeast(10f)

                // Classic Praat Inner/Outer box
                drawRect(Color(0xFF0F172A), Offset(padL, padT), Size(pw, ph), style = Stroke(width = 2.5f))

                // Tick marks
                for (i in 0..4) {
                    val tx = padL + pw * (i / 4f)
                    drawLine(Color(0xFF0F172A), Offset(tx, padT + ph), Offset(tx, padT + ph + 8f), strokeWidth = 2f)
                    val ty = padT + ph * (i / 4f)
                    drawLine(Color(0xFF0F172A), Offset(padL - 8f, ty), Offset(padL, ty), strokeWidth = 2f)
                }

                val sound = objects.filterIsInstance<SoundObject>().firstOrNull()
                val pitch = objects.filterIsInstance<PitchObject>().firstOrNull()
                val formant = objects.filterIsInstance<FormantObject>().firstOrNull()
                val spectrum = objects.filterIsInstance<SpectrumObject>().firstOrNull()
                val spectrogram = objects.filterIsInstance<SpectrogramObject>().firstOrNull()
                val intensity = objects.filterIsInstance<IntensityObject>().firstOrNull()

                if (spectrogram != null && spectrogram.numFrames > 0) {
                    var maxDb = -100f
                    for (v in spectrogram.dbValues) if (v > maxDb) maxDb = v
                    val minDb = maxDb - 55f
                    val colStep = max(1, spectrogram.numFrames / 160)
                    val binStep = max(1, spectrogram.numBins / 64)
                    val cw = pw / (spectrogram.numFrames.toFloat() / colStep) + 1f
                    val ch = ph / (spectrogram.numBins.toFloat() / binStep) + 1f
                    var f = 0
                    while (f < spectrogram.numFrames) {
                        val x = padL + (f.toFloat() / spectrogram.numFrames) * pw
                        var b = 0
                        while (b < spectrogram.numBins) {
                            val norm = ((spectrogram.dbValues[f * spectrogram.numBins + b] - minDb) / 55f).coerceIn(0f, 1f)
                            if (norm > 0.05f) {
                                val y = padT + ph - (b.toFloat() / spectrogram.numBins) * ph - ch
                                val shade = 1f - norm
                                drawRect(Color(shade, shade, shade), Offset(x, y), Size(cw, ch))
                            }
                            b += binStep
                        }
                        f += colStep
                    }
                } else if (sound != null && sound.samples.isNotEmpty()) {
                    val midY = padT + ph * 0.5f
                    drawLine(Color(0xFFCBD5E1), Offset(padL, midY), Offset(padL + pw, midY), strokeWidth = 1f)
                    val cols = pw.toInt().coerceIn(64, 600)
                    for (c in 0 until cols) {
                        val i0 = (c.toLong() * sound.samples.size / cols).toInt()
                        val i1 = (((c + 1).toLong() * sound.samples.size / cols).toInt()).coerceAtLeast(i0 + 1).coerceAtMost(sound.samples.size)
                        var mn = 0f; var mx = 0f
                        for (k in i0 until i1 step max(1, (i1 - i0) / 12)) {
                            mn = min(mn, sound.samples[k])
                            mx = max(mx, sound.samples[k])
                        }
                        val x = padL + (c.toFloat() / cols) * pw
                        drawLine(Color(0xFF0284C7), Offset(x, midY - mx * ph * 0.45f), Offset(x, midY - mn * ph * 0.45f), strokeWidth = 1.5f)
                    }
                } else if (spectrum != null && spectrum.dbValues.isNotEmpty()) {
                    var mn = spectrum.dbValues.minOrNull() ?: -80f
                    var mx = spectrum.dbValues.maxOrNull() ?: 0f
                    if (mx - mn < 5f) mx = mn + 5f
                    val path = Path()
                    spectrum.dbValues.forEachIndexed { idx, db ->
                        val x = padL + (idx.toFloat() / max(1, spectrum.dbValues.size - 1)) * pw
                        val y = padT + ph * (1f - (db - mn) / (mx - mn))
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, Color(0xFF0284C7), style = Stroke(width = 3f))
                } else if (formant != null) {
                    // Vowel scatter F2 (right->left) vs F1 (top->bottom)
                    for (fr in formant.frames) {
                        val f1 = fr.frequencies.getOrNull(0) ?: 0f
                        val f2 = fr.frequencies.getOrNull(1) ?: 0f
                        if (f1 in 150f..1100f && f2 in 400f..2800f) {
                            val x = padL + ((2800f - f2) / 2400f).coerceIn(0f, 1f) * pw
                            val y = padT + ((f1 - 150f) / 950f).coerceIn(0f, 1f) * ph
                            drawCircle(Color(0xFFE11D48), radius = 4f, center = Offset(x, y))
                        }
                    }
                } else if (pitch != null && pitch.f0.isNotEmpty()) {
                    val path = Path()
                    var active = false
                    pitch.f0.forEachIndexed { idx, f0 ->
                        if (f0 > 0f) {
                            val x = padL + (idx.toFloat() / max(1, pitch.f0.size - 1)) * pw
                            val y = padT + ph * (1f - ((f0 - 50f) / 550f).coerceIn(0f, 1f))
                            if (!active) { path.moveTo(x, y); active = true } else path.lineTo(x, y)
                        } else active = false
                    }
                    drawPath(path, sig.pitch, style = Stroke(width = 3f))
                } else if (intensity != null && intensity.db.isNotEmpty()) {
                    val path = Path()
                    intensity.db.forEachIndexed { idx, db ->
                        val x = padL + (idx.toFloat() / max(1, intensity.db.size - 1)) * pw
                        val y = padT + ph * (1f - ((db - 20f) / 70f).coerceIn(0f, 1f))
                        if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, sig.intensity, style = Stroke(width = 3f))
                }
            }
        }
    }
}

@Composable
private fun TableInspectorView(table: TableObject?, modifier: Modifier = Modifier) {
    if (table == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(42.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No Table Selected", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Select a Pitch, Formant, Intensity, or TextGrid in Objects and tap Down to Table (CSV).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val scrollH = rememberScrollState()
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(10.dp)) {
            Text("${table.name} (${table.rows.size} rows)", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(scrollH)) {
                table.columns.forEach { col ->
                    Text(
                        text = col,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.width(105.dp).padding(vertical = 4.dp)
                    )
                }
            }
            HorizontalDivider()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(table.rows.take(250)) { row ->
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(scrollH)) {
                        row.forEach { cell ->
                            Text(
                                text = cell,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                modifier = Modifier.width(105.dp).padding(vertical = 4.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

private fun renderPraatPictureBitmap(objects: List<PraatObject>): Bitmap {
    val w = 1400
    val h = 840
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)

    val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(15, 23, 42)
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(15, 23, 42)
        textSize = 28f
        isFakeBoldText = true
    }

    val padL = 90f; val padT = 80f; val padR = 40f; val padB = 70f
    val rect = RectF(padL, padT, w - padR, h - padB)
    canvas.drawText("Praat Picture — " + objects.joinToString(" + ") { it.name }, padL, 48f, titlePaint)
    canvas.drawRect(rect, boxPaint)

    val sound = objects.filterIsInstance<SoundObject>().firstOrNull()
    if (sound != null && sound.samples.isNotEmpty()) {
        val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.rgb(2, 132, 199)
            strokeWidth = 2f
        }
        val midY = rect.centerY()
        val pw = rect.width()
        val ph = rect.height()
        val cols = 900
        for (c in 0 until cols) {
            val i0 = (c.toLong() * sound.samples.size / cols).toInt()
            val i1 = (((c + 1).toLong() * sound.samples.size / cols).toInt()).coerceAtLeast(i0 + 1).coerceAtMost(sound.samples.size)
            var mn = 0f; var mx = 0f
            for (k in i0 until i1 step max(1, (i1 - i0) / 16)) {
                mn = min(mn, sound.samples[k])
                mx = max(mx, sound.samples[k])
            }
            val x = rect.left + (c.toFloat() / cols) * pw
            canvas.drawLine(x, midY - mx * ph * 0.45f, x, midY - mn * ph * 0.45f, wavePaint)
        }
    }
    return bmp
}
