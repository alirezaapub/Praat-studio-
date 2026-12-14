package com.example.praat.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.example.praat.viewmodel.PraatDialogType
import com.example.praat.viewmodel.StudioUiState
import com.example.praat.viewmodel.StudioViewModel

@Composable
fun PraatDialogsHost(
    state: StudioUiState,
    viewModel: StudioViewModel
) {
    when (state.activeDialog) {
        PraatDialogType.NONE -> Unit

        PraatDialogType.CREATE_FORMULA -> {
            var name by remember { mutableStateOf("formula") }
            var duration by remember { mutableStateOf("1.0") }
            var sampleRate by remember { mutableStateOf("44100") }
            var formula by remember { mutableStateOf("0.5 * sin(2 * pi * 377 * x) + 0.2 * sin(2 * pi * 754 * x)") }
            PraatParamDialog(
                title = "Create Sound from formula...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.createSoundFromFormula(
                        name = name,
                        durationSec = duration.toDoubleOrNull()?.coerceIn(0.05, 30.0) ?: 1.0,
                        sampleRate = sampleRate.toIntOrNull()?.coerceIn(8000, 96000) ?: 44100,
                        formula = formula
                    )
                },
                onStandards = {
                    name = "formula"
                    duration = "1.0"
                    sampleRate = "44100"
                    formula = "0.5 * sin(2 * pi * 377 * x)"
                }
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = duration, onValueChange = { duration = it }, label = { Text("End time (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sampleRate, onValueChange = { sampleRate = it }, label = { Text("Sampling freq (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(
                    value = formula,
                    onValueChange = { formula = it },
                    label = { Text("Formula (variables: x, pi, sin, cos, exp, randomGauss)") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        PraatDialogType.CREATE_VOWEL -> {
            var name by remember { mutableStateOf("vowel_a") }
            var dur by remember { mutableStateOf("0.6") }
            var f0 by remember { mutableStateOf("130") }
            var f1 by remember { mutableStateOf("730") }
            var f2 by remember { mutableStateOf("1090") }
            var f3 by remember { mutableStateOf("2440") }
            PraatParamDialog(
                title = "Create Sound as vowel...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.createVowelSound(
                        name = name,
                        durationSec = dur.toDoubleOrNull()?.coerceIn(0.05, 10.0) ?: 0.6,
                        f0 = f0.toDoubleOrNull() ?: 130.0,
                        f1 = f1.toDoubleOrNull() ?: 730.0,
                        f2 = f2.toDoubleOrNull() ?: 1090.0,
                        f3 = f3.toDoubleOrNull() ?: 2440.0,
                        f4 = 3400.0
                    )
                }
            ) {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple("/ɑ/", "730", "1090"),
                        Triple("/i/", "270", "2290"),
                        Triple("/u/", "300", "870"),
                        Triple("/ɛ/", "530", "1840"),
                        Triple("/ɔ/", "570", "840")
                    ).forEach { (label, v1, v2) ->
                        FilterChip(
                            selected = f1 == v1 && f2 == v2,
                            onClick = {
                                name = "vowel_${label.trim('/')}"
                                f1 = v1; f2 = v2
                            },
                            label = { Text(label) }
                        )
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = dur, onValueChange = { dur = it }, label = { Text("Duration (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = f0, onValueChange = { f0 = it }, label = { Text("F0 (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = f1, onValueChange = { f1 = it }, label = { Text("F1 (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = f2, onValueChange = { f2 = it }, label = { Text("F2 (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = f3, onValueChange = { f3 = it }, label = { Text("F3 (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }

        PraatDialogType.CREATE_TEXTGRID -> {
            var allTiers by remember { mutableStateOf("words phonemes bell") }
            var pointTiers by remember { mutableStateOf("bell") }
            PraatParamDialog(
                title = "To TextGrid...",
                onDismiss = viewModel::closeDialog,
                onConfirm = { viewModel.createTextGrid(allTiers, pointTiers) },
                onStandards = { allTiers = "Mary John bell"; pointTiers = "bell" }
            ) {
                OutlinedTextField(value = allTiers, onValueChange = { allTiers = it }, label = { Text("All tier names (space-separated)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = pointTiers, onValueChange = { pointTiers = it }, label = { Text("Which of these are point tiers?") }, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.TO_PITCH -> {
            var timeStep by remember { mutableStateOf("0.0") }
            var floor by remember { mutableStateOf("75.0") }
            var ceiling by remember { mutableStateOf("600.0") }
            var silence by remember { mutableStateOf("0.03") }
            var voicing by remember { mutableStateOf("0.45") }
            var crossCorr by remember { mutableStateOf(false) }
            PraatParamDialog(
                title = "Sound: To Pitch...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToPitch(
                        timeStep.toDoubleOrNull() ?: 0.0,
                        floor.toDoubleOrNull() ?: 75.0,
                        ceiling.toDoubleOrNull() ?: 600.0,
                        silence.toDoubleOrNull() ?: 0.03,
                        voicing.toDoubleOrNull() ?: 0.45,
                        crossCorr
                    )
                },
                onStandards = {
                    timeStep = "0.0"; floor = "75.0"; ceiling = "600.0"; silence = "0.03"; voicing = "0.45"; crossCorr = false
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s, 0=auto)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = floor, onValueChange = { floor = it }, label = { Text("Pitch floor (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = ceiling, onValueChange = { ceiling = it }, label = { Text("Pitch ceiling (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = voicing, onValueChange = { voicing = it }, label = { Text("Voicing threshold") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = silence, onValueChange = { silence = it }, label = { Text("Silence threshold") }, singleLine = true, modifier = Modifier.weight(1f))
                    Row(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Checkbox(checked = crossCorr, onCheckedChange = { crossCorr = it })
                        Text("Cross-corr (cc)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                    }
                }
            }
        }

        PraatDialogType.TO_FORMANT -> {
            var timeStep by remember { mutableStateOf("0.0") }
            var maxNum by remember { mutableStateOf("5") }
            var maxHz by remember { mutableStateOf("5500.0") }
            var winLen by remember { mutableStateOf("0.025") }
            var preEmph by remember { mutableStateOf("50.0") }
            PraatParamDialog(
                title = "Sound: To Formant (burg)...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToFormantBurg(
                        timeStep.toDoubleOrNull() ?: 0.0,
                        maxNum.toIntOrNull()?.coerceIn(1, 5) ?: 5,
                        maxHz.toDoubleOrNull() ?: 5500.0,
                        winLen.toDoubleOrNull() ?: 0.025,
                        preEmph.toDoubleOrNull() ?: 50.0
                    )
                },
                onStandards = {
                    timeStep = "0.0"; maxNum = "5"; maxHz = "5500.0"; winLen = "0.025"; preEmph = "50.0"
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxNum, onValueChange = { maxNum = it }, label = { Text("Max formants") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = maxHz, onValueChange = { maxHz = it }, label = { Text("Formant ceiling (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = winLen, onValueChange = { winLen = it }, label = { Text("Window length (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = preEmph, onValueChange = { preEmph = it }, label = { Text("Pre-emphasis from (Hz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.TO_SPECTROGRAM -> {
            var winLen by remember { mutableStateOf("0.005") }
            var maxHz by remember { mutableStateOf("5000.0") }
            var timeStep by remember { mutableStateOf("0.002") }
            var freqStep by remember { mutableStateOf("20.0") }
            PraatParamDialog(
                title = "Sound: To Spectrogram...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToSpectrogram(
                        winLen.toDoubleOrNull() ?: 0.005,
                        maxHz.toDoubleOrNull() ?: 5000.0,
                        timeStep.toDoubleOrNull() ?: 0.002,
                        freqStep.toDoubleOrNull() ?: 20.0,
                        0
                    )
                },
                onStandards = { winLen = "0.005"; maxHz = "5000.0"; timeStep = "0.002"; freqStep = "20.0" }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = winLen, onValueChange = { winLen = it }, label = { Text("Window length (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = maxHz, onValueChange = { maxHz = it }, label = { Text("Max frequency (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = freqStep, onValueChange = { freqStep = it }, label = { Text("Freq step (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }

        PraatDialogType.TO_INTENSITY -> {
            var minPitch by remember { mutableStateOf("100.0") }
            var timeStep by remember { mutableStateOf("0.0") }
            var subtractMean by remember { mutableStateOf(true) }
            PraatParamDialog(
                title = "Sound: To Intensity...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToIntensity(minPitch.toDoubleOrNull() ?: 100.0, timeStep.toDoubleOrNull() ?: 0.0, subtractMean)
                },
                onStandards = { minPitch = "100.0"; timeStep = "0.0"; subtractMean = true }
            ) {
                OutlinedTextField(value = minPitch, onValueChange = { minPitch = it }, label = { Text("Minimum pitch (Hz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s, 0=auto)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Checkbox(checked = subtractMean, onCheckedChange = { subtractMean = it })
                    Text("Subtract mean pressure", modifier = Modifier.padding(top = 12.dp))
                }
            }
        }

        PraatDialogType.TO_HARMONICITY -> {
            var timeStep by remember { mutableStateOf("0.01") }
            var minPitch by remember { mutableStateOf("75.0") }
            var silence by remember { mutableStateOf("0.1") }
            var periods by remember { mutableStateOf("4.5") }
            PraatParamDialog(
                title = "Sound: To Harmonicity (ac)...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToHarmonicity(
                        timeStep.toDoubleOrNull() ?: 0.01,
                        minPitch.toDoubleOrNull() ?: 75.0,
                        silence.toDoubleOrNull() ?: 0.1,
                        periods.toDoubleOrNull() ?: 4.5
                    )
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minPitch, onValueChange = { minPitch = it }, label = { Text("Min pitch (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = silence, onValueChange = { silence = it }, label = { Text("Silence threshold") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = periods, onValueChange = { periods = it }, label = { Text("Periods/window") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }

        PraatDialogType.TO_MFCC -> {
            var coeffs by remember { mutableStateOf("12") }
            var winLen by remember { mutableStateOf("0.015") }
            var timeStep by remember { mutableStateOf("0.005") }
            PraatParamDialog(
                title = "Sound: To MFCC...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runToMfcc(
                        coeffs.toIntOrNull()?.coerceIn(4, 24) ?: 12,
                        winLen.toDoubleOrNull() ?: 0.015,
                        timeStep.toDoubleOrNull() ?: 0.005
                    )
                }
            ) {
                OutlinedTextField(value = coeffs, onValueChange = { coeffs = it }, label = { Text("Number of coefficients") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = winLen, onValueChange = { winLen = it }, label = { Text("Window length (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = timeStep, onValueChange = { timeStep = it }, label = { Text("Time step (s)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        }

        PraatDialogType.FILTER_HANN -> {
            var fromHz by remember { mutableStateOf("200.0") }
            var toHz by remember { mutableStateOf("3500.0") }
            var smoothHz by remember { mutableStateOf("50.0") }
            PraatParamDialog(
                title = "Sound: Filter (pass Hann band)...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runFilterHannBand(
                        fromHz.toDoubleOrNull() ?: 200.0,
                        toHz.toDoubleOrNull() ?: 3500.0,
                        smoothHz.toDoubleOrNull() ?: 50.0
                    )
                }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fromHz, onValueChange = { fromHz = it }, label = { Text("From freq (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = toHz, onValueChange = { toHz = it }, label = { Text("To freq (Hz)") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(value = smoothHz, onValueChange = { smoothHz = it }, label = { Text("Smoothing (Hz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.PSOLA_SHIFT -> {
            var pitchFactor by remember { mutableStateOf("1.25") }
            var durFactor by remember { mutableStateOf("1.0") }
            PraatParamDialog(
                title = "PSOLA: Shift pitch / Lengthen...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.runPsolaShift(
                        pitchFactor.toDoubleOrNull() ?: 1.0,
                        durFactor.toDoubleOrNull() ?: 1.0
                    )
                }
            ) {
                OutlinedTextField(value = pitchFactor, onValueChange = { pitchFactor = it }, label = { Text("Pitch shift ratio (e.g. 1.25 = +4 st)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = durFactor, onValueChange = { durFactor = it }, label = { Text("Duration factor (e.g. 1.5 = 50% slower)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.RESAMPLE -> {
            var rate by remember { mutableStateOf("16000") }
            PraatParamDialog(
                title = "Sound: Resample...",
                onDismiss = viewModel::closeDialog,
                onConfirm = { viewModel.runResample(rate.toIntOrNull()?.coerceIn(4000, 96000) ?: 16000) }
            ) {
                OutlinedTextField(value = rate, onValueChange = { rate = it }, label = { Text("New sampling frequency (Hz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.SPECTROGRAM_SETTINGS -> {
            var maxF by remember { mutableStateOf(state.editor.maxFreqHz.toInt().toString()) }
            var winL by remember { mutableStateOf(state.editor.windowLengthSec.toString()) }
            var dynR by remember { mutableStateOf(state.editor.dynamicRangeDb.toInt().toString()) }
            PraatParamDialog(
                title = "Spectrogram settings...",
                onDismiss = viewModel::closeDialog,
                onConfirm = {
                    viewModel.updateEditorSettings(
                        maxFreqHz = maxF.toDoubleOrNull()?.coerceIn(500.0, 22050.0) ?: 5000.0,
                        windowLenSec = winL.toDoubleOrNull()?.coerceIn(0.001, 0.08) ?: 0.005,
                        dynamicRangeDb = dynR.toDoubleOrNull()?.coerceIn(15.0, 90.0) ?: 55.0
                    )
                },
                onStandards = { maxF = "5000"; winL = "0.005"; dynR = "55" }
            ) {
                OutlinedTextField(value = maxF, onValueChange = { maxF = it }, label = { Text("View range max (Hz)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = winL, onValueChange = { winL = it }, label = { Text("Window length (0.005=broad, 0.03=narrow)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = dynR, onValueChange = { dynR = it }, label = { Text("Dynamic range (dB)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
        }

        PraatDialogType.INFO_POPUP -> {
            AlertDialog(
                onDismissRequest = viewModel::closeDialog,
                title = { Text(state.popupTitle, style = MaterialTheme.typography.titleMedium) },
                text = {
                    Column(modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            text = state.popupText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = viewModel::closeDialog, modifier = Modifier.testTag("dialog_info_ok")) {
                        Text("Close")
                    }
                }
            )
        }

        PraatDialogType.RECORD_NEW -> Unit
    }
}

@Composable
private fun PraatParamDialog(
    title: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onStandards: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content
            )
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (onStandards != null) {
                    TextButton(onClick = onStandards) { Text("Standards") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
        confirmButton = {
            Button(onClick = onConfirm, modifier = Modifier.testTag("dialog_confirm_button")) {
                Text("OK")
            }
        }
    )
}
