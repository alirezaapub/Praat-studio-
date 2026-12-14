package com.example.praat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.praat.model.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAcousticSignals
import com.example.praat.viewmodel.PraatDialogType
import com.example.praat.viewmodel.StudioTab
import com.example.praat.viewmodel.StudioUiState
import com.example.praat.viewmodel.StudioViewModel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val IPA_QUICK_SYMBOLS = listOf(
    "ɑ", "æ", "ɛ", "ɪ", "i", "ɔ", "o", "ʊ", "u", "ə", "ʌ",
    "ʃ", "ʒ", "θ", "ð", "ŋ", "ɾ", "ʔ", "ː", "ˈ", "ˌ"
)

@Composable
fun SoundEditorScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    isPlaying: Boolean,
    playbackCursorSec: Double?,
    modifier: Modifier = Modifier
) {
    val ed = state.editor
    val sound = state.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == ed.soundId }
    val textGrid = state.objects.filterIsInstance<TextGridObject>().firstOrNull { it.id == ed.textGridId }

    if (sound == null) {
        Box(modifier = modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text("No Sound in Editor", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Select a Sound in Objects and tap View & Edit, or load the synthesized demo utterance.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = viewModel::loadDemoSpeechSession) { Text("Load Demo Sound") }
                    OutlinedButton(onClick = { viewModel.selectTab(StudioTab.OBJECTS) }) { Text("Go to Objects") }
                }
            }
        }
        return
    }

    val sig = LocalAcousticSignals.current
    val cursorT = if (ed.selEnd > ed.selStart) 0.5 * (ed.selStart + ed.selEnd) else ed.selStart
    val instF0 = remember(ed.pitch, cursorT) {
        ed.pitch?.let { p ->
            val idx = ((cursorT - p.t1) / max(1e-5, p.dt)).toInt().coerceIn(0, max(0, p.f0.size - 1))
            p.f0.getOrNull(idx)?.takeIf { it > 0f }
        }
    }
    val instFormants = remember(ed.formant, cursorT) {
        ed.formant?.let { fm ->
            val idx = ((cursorT - fm.t1) / max(1e-5, fm.dt)).toInt().coerceIn(0, max(0, fm.frames.size - 1))
            fm.frames.getOrNull(idx)
        }
    }
    val instDb = remember(ed.intensity, cursorT) {
        ed.intensity?.let { itObj ->
            val idx = ((cursorT - itObj.t1) / max(1e-5, itObj.dt)).toInt().coerceIn(0, max(0, itObj.db.size - 1))
            itObj.db.getOrNull(idx)?.takeIf { it > -120f }
        }
    }

    var labelEditText by remember(textGrid, ed.activeTierIndex, cursorT) {
        val activeTier = textGrid?.tiers?.getOrNull(ed.activeTierIndex)
        val initial = when (activeTier) {
            is IntervalTier -> activeTier.intervals.firstOrNull { cursorT >= it.xmin && cursorT <= it.xmax }?.text ?: ""
            is PointTier -> activeTier.points.minByOrNull { abs(it.time - cursorT) }?.mark ?: ""
            null -> ""
        }
        mutableStateOf(initial)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Overlay Toggles & Spectrogram Settings Header
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = ed.showSpectrogram,
                onClick = { viewModel.toggleEditorOverlay(spectrogram = !ed.showSpectrogram) },
                label = { Text("Spec") }
            )
            FilterChip(
                selected = ed.showPitch,
                onClick = { viewModel.toggleEditorOverlay(pitch = !ed.showPitch) },
                label = { Text("Pitch", color = if (ed.showPitch) sig.pitch else Color.Unspecified) }
            )
            FilterChip(
                selected = ed.showFormants,
                onClick = { viewModel.toggleEditorOverlay(formants = !ed.showFormants) },
                label = { Text("Formants", color = if (ed.showFormants) sig.formant else Color.Unspecified) }
            )
            FilterChip(
                selected = ed.showIntensity,
                onClick = { viewModel.toggleEditorOverlay(intensity = !ed.showIntensity) },
                label = { Text("Intensity", color = if (ed.showIntensity) sig.intensity else Color.Unspecified) }
            )
            FilterChip(
                selected = ed.showPulses,
                onClick = { viewModel.toggleEditorOverlay(pulses = !ed.showPulses) },
                label = { Text("Pulses", color = if (ed.showPulses) sig.pulse else Color.Unspecified) }
            )
            AssistChip(
                onClick = { viewModel.openDialog(PraatDialogType.SPECTROGRAM_SETTINGS) },
                label = { Text("${ed.maxFreqHz.toInt()} Hz") },
                leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            if (textGrid == null) {
                AssistChip(
                    onClick = viewModel::attachOrCreateEditorTextGrid,
                    label = { Text("+ TextGrid") }
                )
            }
        }

        // Instantaneous Telemetry Bar (t, dt, F0, F1/F2, dB)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                TelemetryPill("t", String.format("%.4f s", cursorT), MaterialTheme.colorScheme.onSurface)
                if (ed.selEnd > ed.selStart) {
                    TelemetryPill("Δt", String.format("%.4f s", ed.selEnd - ed.selStart), MaterialTheme.colorScheme.primary)
                }
                TelemetryPill("F0", instF0?.let { String.format("%.1f Hz", it) } ?: "—", sig.pitch)
                TelemetryPill("F1", instFormants?.frequencies?.getOrNull(0)?.takeIf { it > 0 }?.let { "${it.toInt()} Hz" } ?: "—", sig.formant)
                TelemetryPill("F2", instFormants?.frequencies?.getOrNull(1)?.takeIf { it > 0 }?.let { "${it.toInt()} Hz" } ?: "—", sig.formant)
                TelemetryPill("Int", instDb?.let { String.format("%.1f dB", it) } ?: "—", sig.intensity)
            }
        }

        // Synchronized Multi-Track Acoustic Canvas (Waveform + Spectrogram/Overlays + TextGrid)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = sig.canvasBg,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().weight(1f)
        ) {
            var canvasWidthPx by remember { mutableFloatStateOf(1f) }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(sound.id, ed.viewStart, ed.viewEnd) {
                        detectTapGestures { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val t = ed.viewStart + (offset.x / w) * (ed.viewEnd - ed.viewStart)
                            viewModel.setEditorSelection(t, t)
                        }
                    }
                    .pointerInput(sound.id, ed.viewStart, ed.viewEnd) {
                        var dragStartT = 0.0
                        detectDragGestures(
                            onDragStart = { offset ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                canvasWidthPx = w
                                dragStartT = ed.viewStart + (offset.x / w) * (ed.viewEnd - ed.viewStart)
                                viewModel.setEditorSelection(dragStartT, dragStartT)
                            },
                            onDrag = { change, _ ->
                                val w = canvasWidthPx.coerceAtLeast(1f)
                                val curT = ed.viewStart + (change.position.x / w) * (ed.viewEnd - ed.viewStart)
                                viewModel.setEditorSelection(dragStartT, curT)
                            }
                        )
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val vStart = ed.viewStart
                    val vEnd = ed.viewEnd
                    val vSpan = max(1e-5, vEnd - vStart)

                    val hasTg = textGrid != null && textGrid.tiers.isNotEmpty()
                    val waveH = h * (if (hasTg) 0.24f else 0.30f)
                    val specTop = waveH + 4f
                    val specH = h * (if (hasTg) 0.46f else 0.68f)
                    val tgTop = specTop + specH + 4f
                    val tgH = max(0f, h - tgTop)

                    fun timeToX(t: Double): Float = (((t - vStart) / vSpan) * w).toFloat()

                    // Selection highlight
                    val sx1 = timeToX(ed.selStart).coerceIn(0f, w)
                    val sx2 = timeToX(ed.selEnd).coerceIn(0f, w)
                    if (abs(sx2 - sx1) > 1.5f) {
                        drawRect(sig.selectionFill, Offset(min(sx1, sx2), 0f), Size(abs(sx2 - sx1), h))
                    }

                    // 1. Waveform Track
                    val midY = waveH * 0.5f
                    drawLine(sig.gridLine, Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)
                    val cols = w.toInt().coerceIn(64, 900)
                    val sr = sound.sampleRate
                    for (px in 0 until cols) {
                        val t0 = vStart + (px.toDouble() / cols) * vSpan
                        val t1 = vStart + ((px + 1).toDouble() / cols) * vSpan
                        val i0 = (t0 * sr).toInt().coerceIn(0, max(0, sound.samples.size - 1))
                        val i1 = (t1 * sr).toInt().coerceIn(i0 + 1, sound.samples.size)
                        var mn = 0f
                        var mx = 0f
                        val step = max(1, (i1 - i0) / 16)
                        var idx = i0
                        while (idx < i1) {
                            val v = sound.samples[idx]
                            if (v < mn) mn = v
                            if (v > mx) mx = v
                            idx += step
                        }
                        val x = (px.toFloat() / cols) * w
                        val yTop = midY - mx * (waveH * 0.44f)
                        val yBot = midY - mn * (waveH * 0.44f)
                        drawLine(sig.waveform, Offset(x, yTop), Offset(x, max(yTop + 1f, yBot)), strokeWidth = max(1.2f, w / cols))
                    }

                    // Pulses Overlay on Waveform
                    if (ed.showPulses && ed.pulses != null) {
                        for (pt in ed.pulses.pulses) {
                            if (pt >= vStart && pt <= vEnd) {
                                val px = timeToX(pt.toDouble())
                                drawLine(sig.pulse.copy(alpha = 0.7f), Offset(px, 0f), Offset(px, waveH), strokeWidth = 1.5f)
                            }
                        }
                    }

                    // Divider
                    drawLine(sig.gridLine, Offset(0f, waveH), Offset(w, waveH), strokeWidth = 2f)

                    // 2. Spectrogram Track
                    if (ed.showSpectrogram && ed.spectrogram != null && ed.spectrogram.numFrames > 0) {
                        val sp = ed.spectrogram
                        var peakDb = -100f
                        for (v in sp.dbValues) if (v > peakDb) peakDb = v
                        val dyn = ed.dynamicRangeDb.toFloat().coerceAtLeast(15f)
                        val minDb = peakDb - dyn

                        val colStep = max(1, sp.numFrames / 220)
                        val binStep = max(1, sp.numBins / 90)
                        val cellH = (specH / (sp.numBins.toFloat() / binStep)) + 1f

                        var f = 0
                        while (f < sp.numFrames) {
                            val t = sp.t1 + f * sp.dt
                            if (t + sp.dt * colStep >= vStart && t <= vEnd) {
                                val x0 = timeToX(t).coerceIn(0f, w)
                                val x1 = timeToX(t + sp.dt * colStep).coerceIn(0f, w)
                                val cellW = max(1.5f, x1 - x0)
                                var b = 0
                                while (b < sp.numBins) {
                                    val db = sp.dbValues[f * sp.numBins + b]
                                    val norm = ((db - minDb) / dyn).coerceIn(0f, 1f)
                                    if (norm > 0.04f) {
                                        val y = specTop + specH - ((b.toFloat() / sp.numBins) * specH) - cellH
                                        val col = Color(
                                            red = (0.08f + norm * 0.92f).coerceIn(0f, 1f),
                                            green = (norm * norm * 0.78f).coerceIn(0f, 1f),
                                            blue = (norm * 0.35f + (1f - norm) * 0.14f).coerceIn(0f, 1f),
                                            alpha = (0.18f + 0.82f * norm).coerceIn(0f, 1f)
                                        )
                                        drawRect(col, Offset(x0, y), Size(cellW, cellH))
                                    }
                                    b += binStep
                                }
                            }
                            f += colStep
                        }
                    }

                    // Formant Overlay (Amber dots)
                    if (ed.showFormants && ed.formant != null) {
                        for (fr in ed.formant.frames) {
                            if (fr.time >= vStart && fr.time <= vEnd) {
                                val x = timeToX(fr.time.toDouble())
                                for (k in 0 until min(4, fr.nFormants)) {
                                    val freq = fr.frequencies[k]
                                    if (freq in 50f..ed.maxFreqHz.toFloat()) {
                                        val y = specTop + specH * (1f - freq / ed.maxFreqHz.toFloat())
                                        drawCircle(sig.formant, radius = 3.2f, center = Offset(x, y))
                                    }
                                }
                            }
                        }
                    }

                    // Pitch Overlay (Blue/Cyan contour)
                    if (ed.showPitch && ed.pitch != null && ed.pitch.f0.isNotEmpty()) {
                        val p = ed.pitch
                        val path = Path()
                        var active = false
                        for (i in p.f0.indices) {
                            val t = p.t1 + i * p.dt
                            val f0 = p.f0[i]
                            if (t >= vStart && t <= vEnd && f0 > 0f) {
                                val x = timeToX(t)
                                val y = specTop + specH * (1f - ((f0 - 50f) / 550f).coerceIn(0f, 1f))
                                if (!active) {
                                    path.moveTo(x, y)
                                    active = true
                                } else {
                                    path.lineTo(x, y)
                                }
                            } else {
                                active = false
                            }
                        }
                        drawPath(path, sig.pitch, style = Stroke(width = 4f))
                    }

                    // Intensity Overlay (Emerald contour)
                    if (ed.showIntensity && ed.intensity != null && ed.intensity.db.isNotEmpty()) {
                        val itObj = ed.intensity
                        val path = Path()
                        var active = false
                        for (i in itObj.db.indices) {
                            val t = itObj.t1 + i * itObj.dt
                            val db = itObj.db[i]
                            if (t >= vStart && t <= vEnd && db > -100f) {
                                val x = timeToX(t)
                                val y = specTop + specH * (1f - ((db - 20f) / 70f).coerceIn(0f, 1f))
                                if (!active) {
                                    path.moveTo(x, y)
                                    active = true
                                } else {
                                    path.lineTo(x, y)
                                }
                            } else active = false
                        }
                        drawPath(path, sig.intensity, style = Stroke(width = 3.5f))
                    }

                    // 3. TextGrid Tiers Track
                    if (hasTg) {
                        val tiers = textGrid!!.tiers
                        val tierH = tgH / tiers.size
                        drawLine(sig.gridLine, Offset(0f, tgTop), Offset(w, tgTop), strokeWidth = 2f)
                        tiers.forEachIndexed { tIdx, tier ->
                            val y0 = tgTop + tIdx * tierH
                            if (tIdx == ed.activeTierIndex) {
                                drawRect(sig.tierAccent.copy(alpha = 0.10f), Offset(0f, y0), Size(w, tierH))
                            }
                            drawLine(sig.gridLine, Offset(0f, y0 + tierH), Offset(w, y0 + tierH), strokeWidth = 1f)
                            when (tier) {
                                is IntervalTier -> tier.intervals.forEach { iv ->
                                    if (iv.xmax >= vStart && iv.xmax <= vEnd) {
                                        val bx = timeToX(iv.xmax)
                                        drawLine(sig.tierAccent, Offset(bx, y0), Offset(bx, y0 + tierH), strokeWidth = 2.5f)
                                    }
                                }
                                is PointTier -> tier.points.forEach { pt ->
                                    if (pt.time >= vStart && pt.time <= vEnd) {
                                        val px = timeToX(pt.time)
                                        drawLine(sig.formant, Offset(px, y0), Offset(px, y0 + tierH), strokeWidth = 2f)
                                        drawCircle(sig.formant, radius = 5f, center = Offset(px, y0 + tierH * 0.5f))
                                    }
                                }
                            }
                        }
                    }

                    // Cursor / Playback Line
                    val cx = timeToX(ed.selStart)
                    if (cx in 0f..w) {
                        drawLine(Color.Red, Offset(cx, 0f), Offset(cx, h), strokeWidth = 2.5f)
                    }
                    playbackCursorSec?.let { pSec ->
                        val px = timeToX(pSec)
                        if (px in 0f..w) {
                            drawLine(Color.White, Offset(px, 0f), Offset(px, h), strokeWidth = 3f)
                        }
                    }
                }

                // Overlay TextGrid Labels cleanly using Compose Text over the tier rows
                if (textGrid != null && textGrid.tiers.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(0.28f)
                            .align(Alignment.BottomStart)
                    ) {
                        val vSpan = max(1e-5, ed.viewEnd - ed.viewStart)
                        textGrid.tiers.forEachIndexed { tIdx, tier ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f)
                            ) {
                                Text(
                                    text = "${tIdx + 1}:${tier.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (tIdx == ed.activeTierIndex) sig.tierAccent else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 2.dp)
                                )
                                if (tier is IntervalTier) {
                                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                                        val maxW = maxWidth
                                        tier.intervals.forEach { iv ->
                                            if (iv.text.isNotEmpty() && iv.xmax > ed.viewStart && iv.xmin < ed.viewEnd) {
                                                val midT = 0.5 * (max(iv.xmin, ed.viewStart) + min(iv.xmax, ed.viewEnd))
                                                val frac = ((midT - ed.viewStart) / vSpan).toFloat().coerceIn(0.03f, 0.94f)
                                                Text(
                                                    text = iv.text,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    modifier = Modifier
                                                        .offset(x = maxW * frac - 14.dp)
                                                        .align(Alignment.CenterStart)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // TextGrid Annotation Strip + IPA Keyboard (when TextGrid attached)
        if (textGrid != null && textGrid.tiers.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        textGrid.tiers.forEachIndexed { idx, tier ->
                            FilterChip(
                                selected = idx == ed.activeTierIndex,
                                onClick = { viewModel.selectEditorTier(idx) },
                                label = { Text(tier.name) }
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = viewModel::addTextGridBoundaryAtCursor, modifier = Modifier.testTag("btn_tg_add_boundary")) {
                            Icon(Icons.Default.AddCircleOutline, contentDescription = "Add boundary at cursor")
                        }
                        IconButton(onClick = viewModel::removeNearestTextGridBoundary, modifier = Modifier.testTag("btn_tg_remove_boundary")) {
                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "Remove nearest boundary")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = labelEditText,
                            onValueChange = {
                                labelEditText = it
                                viewModel.updateActiveIntervalOrPointLabel(it)
                            },
                            label = { Text("Active Interval / Point Label") },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("input_tg_label")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IPA_QUICK_SYMBOLS.forEach { sym ->
                            FilledTonalButton(
                                onClick = {
                                    val next = labelEditText + sym
                                    labelEditText = next
                                    viewModel.updateActiveIntervalOrPointLabel(next)
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier.height(34.dp).defaultMinSize(minWidth = 36.dp)
                            ) {
                                Text(sym)
                            }
                        }
                    }
                }
            }
        }

        // Praat Transport & Zoom & Quick Query Bar
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (isPlaying) viewModel.audioEngine.stopPlayback()
                    else viewModel.playEditorSelectionOrVisible(visibleOnly = false)
                },
                modifier = Modifier.testTag("btn_editor_play").minimumInteractiveComponentSize()
            ) {
                Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (isPlaying) "Stop" else if (ed.selEnd > ed.selStart) "Play Sel" else "Play Vis")
            }

            OutlinedButton(onClick = { viewModel.zoomEditor("in") }, modifier = Modifier.testTag("btn_zoom_in")) { Text("in") }
            OutlinedButton(onClick = { viewModel.zoomEditor("out") }, modifier = Modifier.testTag("btn_zoom_out")) { Text("out") }
            OutlinedButton(onClick = { viewModel.zoomEditor("sel") }, modifier = Modifier.testTag("btn_zoom_sel")) { Text("sel") }
            OutlinedButton(onClick = { viewModel.zoomEditor("all") }, modifier = Modifier.testTag("btn_zoom_all")) { Text("all") }

            FilledTonalButton(onClick = viewModel::viewSpectralSliceAtCursor, modifier = Modifier.testTag("btn_spectral_slice")) {
                Text("Spectrum slice")
            }
            FilledTonalButton(
                onClick = { viewModel.runVoiceReport(sound, ed.selStart, ed.selEnd) },
                modifier = Modifier.testTag("btn_editor_voice_report")
            ) {
                Text("Voice report")
            }
            if (ed.selEnd - ed.selStart > 0.01) {
                FilledTonalButton(onClick = viewModel::extractEditorSelectionToSound) {
                    Text("Extract sel")
                }
            }
        }
    }
}

@Composable
private fun TelemetryPill(label: String, value: String, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "$label:",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = color,
            fontWeight = FontWeight.Bold
        )
    }
}
