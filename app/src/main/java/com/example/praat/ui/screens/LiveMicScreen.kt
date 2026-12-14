package com.example.praat.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.praat.model.LiveTelemetryFrame
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAcousticSignals
import com.example.praat.viewmodel.StudioViewModel

@Composable
fun LiveMicScreen(
    viewModel: StudioViewModel,
    isMonitoring: Boolean,
    isRecording: Boolean,
    recordedDurationSec: Double,
    telemetry: LiveTelemetryFrame,
    specHistory: List<FloatArray>,
    micError: String? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permissionDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasPermission = granted
            permissionDenied = !granted
            if (granted) {
                viewModel.startLiveMic(recordImmediately = false)
            }
        }
    )

    LaunchedEffect(hasPermission) {
        if (hasPermission && !isMonitoring) {
            viewModel.startLiveMic(recordImmediately = false)
        }
    }

    val sig = LocalAcousticSignals.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasPermission) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text("Microphone Permission Required", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        text = stringResource(R.string.mic_permission_rationale),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (permissionDenied) {
                        Text(
                            "Permission was denied. Tap below to grant microphone access in Android.",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Button(
                        onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                        modifier = Modifier.testTag("btn_grant_mic_permission").minimumInteractiveComponentSize()
                    ) {
                        Text("Enable Microphone")
                    }
                }
            }
            return@Column
        }

        if (!micError.isNullOrBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = micError,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
        }

        // Top Telemetry Readouts (F0, F1, F2, dBFS, Duration)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            LiveStatCard(
                label = "Pitch (F0)",
                value = if (telemetry.f0Hz > 0f) String.format("%.1f Hz", telemetry.f0Hz) else "—",
                accent = sig.pitch,
                modifier = Modifier.weight(1f)
            )
            LiveStatCard(
                label = "F1 / F2",
                value = if (telemetry.f1Hz > 0f) "${telemetry.f1Hz.toInt()} / ${telemetry.f2Hz.toInt()}" else "—",
                accent = sig.formant,
                modifier = Modifier.weight(1f)
            )
            LiveStatCard(
                label = "Level",
                value = String.format("%.1f dB", telemetry.rmsDb),
                accent = if (telemetry.peakAbs > 0.96f) MaterialTheme.colorScheme.error else sig.intensity,
                modifier = Modifier.weight(1f)
            )
        }

        // Praat SoundRecorder VU Peak Meter Bar
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        text = when {
                            isRecording -> "RECORDING • ${String.format("%.2f", recordedDurationSec)} s"
                            isMonitoring -> "LIVE MONITOR ACTIVE (44.1 kHz)"
                            else -> "MONITOR STANDBY"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    if (telemetry.peakAbs > 0.96f) {
                        Text("CLIP!", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                    }
                }
                LinearProgressIndicator(
                    progress = { telemetry.peakAbs.coerceIn(0f, 1f) },
                    color = when {
                        telemetry.peakAbs > 0.95f -> MaterialTheme.colorScheme.error
                        telemetry.peakAbs > 0.72f -> sig.formant
                        else -> sig.intensity
                    },
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth().height(8.dp)
                )
            }
        }

        // Live Oscilloscope + Scrolling Spectrogram + F1/F2 Vowel Tracker
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = sig.canvasBg,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.weight(1.7f).fillMaxHeight()
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val waveH = h * 0.30f
                    val specTop = waveH + 6f
                    val specH = h - specTop

                    // Oscilloscope Waveform
                    val midY = waveH * 0.5f
                    drawLine(sig.gridLine, Offset(0f, midY), Offset(w, midY), strokeWidth = 1f)
                    val wf = telemetry.waveformPreview
                    if (wf.size > 2) {
                        val path = Path()
                        val step = (wf.size / 180).coerceAtLeast(1)
                        var started = false
                        var idx = 0
                        while (idx < wf.size) {
                            val x = (idx.toFloat() / wf.size) * w
                            val y = midY - wf[idx] * (waveH * 0.45f)
                            if (!started) {
                                path.moveTo(x, y)
                                started = true
                            } else path.lineTo(x, y)
                            idx += step
                        }
                        drawPath(path, sig.waveform, style = Stroke(width = 2.5f))
                    }

                    drawLine(sig.gridLine, Offset(0f, waveH), Offset(w, waveH), strokeWidth = 2f)

                    // Scrolling Live Spectrogram (0-5000 Hz)
                    if (specHistory.isNotEmpty()) {
                        val cols = 140
                        val colW = w / cols
                        val startCol = (cols - specHistory.size).coerceAtLeast(0)
                        specHistory.forEachIndexed { cIdx, bins ->
                            val x = (startCol + cIdx) * colW
                            val binH = specH / bins.size.coerceAtLeast(1)
                            bins.forEachIndexed { bIdx, db ->
                                val norm = ((db + 75f) / 60f).coerceIn(0f, 1f)
                                if (norm > 0.06f) {
                                    val y = specTop + specH - (bIdx + 1) * binH
                                    val col = Color(
                                        red = (0.05f + norm * 0.95f).coerceIn(0f, 1f),
                                        green = (norm * norm * 0.8f).coerceIn(0f, 1f),
                                        blue = (0.35f * (1f - norm) + norm * 0.25f).coerceIn(0f, 1f),
                                        alpha = 0.2f + 0.8f * norm
                                    )
                                    drawRect(col, Offset(x, y), Size(colW + 1f, binH + 1f))
                                }
                            }
                        }
                    }

                    // Overlay instantaneous F0 marker line
                    if (telemetry.f0Hz > 50f) {
                        val fy = specTop + specH * (1f - (telemetry.f0Hz / 5000f).coerceIn(0f, 1f))
                        drawLine(sig.pitch, Offset(0f, fy), Offset(w, fy), strokeWidth = 2f)
                    }
                }
            }

            // Live F1 x F2 Vowel Quadrilateral Radar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = sig.canvasBg,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.weight(1f).fillMaxHeight()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                        val w = size.width
                        val h = size.height
                        // Inverted F2 (2600..600 Hz left->right), F1 (200..950 Hz top->bottom)
                        fun mapF2(f2: Float) = ((2600f - f2) / 2000f).coerceIn(0f, 1f) * w
                        fun mapF1(f1: Float) = ((f1 - 200f) / 750f).coerceIn(0f, 1f) * h

                        // Reference Vowel Quadrilateral (/i/ - /æ/ - /ɑ/ - /u/)
                        val quad = Path().apply {
                            moveTo(mapF2(2290f), mapF1(270f))
                            lineTo(mapF2(1720f), mapF1(660f))
                            lineTo(mapF2(1090f), mapF1(730f))
                            lineTo(mapF2(870f), mapF1(300f))
                            close()
                        }
                        drawPath(quad, sig.gridLine, style = Stroke(width = 2f))

                        listOf(
                            2290f to 270f,
                            870f to 300f,
                            1090f to 730f,
                            1720f to 660f
                        ).forEach { (vf2, vf1) ->
                            drawCircle(sig.tierAccent.copy(alpha = 0.55f), radius = 5f, center = Offset(mapF2(vf2), mapF1(vf1)))
                        }

                        if (telemetry.f1Hz in 180f..1100f && telemetry.f2Hz in 500f..2800f) {
                            val cx = mapF2(telemetry.f2Hz)
                            val cy = mapF1(telemetry.f1Hz)
                            drawCircle(sig.formant.copy(alpha = 0.25f), radius = 20f, center = Offset(cx, cy))
                            drawCircle(sig.formant, radius = 9f, center = Offset(cx, cy))
                        }
                    }
                    Text(
                        "F1×F2 Vowel Space",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                    )
                }
            }
        }

        // Mic Transport & Save-to-Sound Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilledTonalButton(
                onClick = {
                    if (isMonitoring) viewModel.stopLiveMic()
                    else viewModel.startLiveMic(recordImmediately = false)
                },
                modifier = Modifier.weight(1f).testTag("btn_mic_monitor").minimumInteractiveComponentSize()
            ) {
                Icon(if (isMonitoring) Icons.Default.SensorsOff else Icons.Default.Sensors, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isMonitoring) "Stop Monitor" else "Start Monitor")
            }

            Button(
                onClick = viewModel::toggleMicRecording,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.weight(1f).testTag("btn_mic_record").minimumInteractiveComponentSize()
            ) {
                Icon(if (isRecording) Icons.Default.Pause else Icons.Default.FiberManualRecord, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isRecording) "Pause Rec" else "Record")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { viewModel.commitMicRecordingToObjects(openInEditorAfter = false) },
                enabled = recordedDurationSec > 0.05,
                modifier = Modifier.weight(1f).testTag("btn_save_sound_to_list").minimumInteractiveComponentSize()
            ) {
                Text("Save to List")
            }
            Button(
                onClick = { viewModel.commitMicRecordingToObjects(openInEditorAfter = true) },
                enabled = recordedDurationSec > 0.05,
                modifier = Modifier.weight(1f).testTag("btn_save_and_edit").minimumInteractiveComponentSize()
            ) {
                Text("Save & Edit")
            }
        }
    }
}

@Composable
private fun LiveStatCard(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                color = accent,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
