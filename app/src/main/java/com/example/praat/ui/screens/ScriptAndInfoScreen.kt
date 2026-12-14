package com.example.praat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.praat.viewmodel.StudioUiState
import com.example.praat.viewmodel.StudioViewModel

private val SCRIPT_RECIPES = listOf(
    "Vowel Formant & F0" to """# Praat Studio Script — Vowel Formant & F0 Extraction
clearinfo
Create Sound as vowel: "demo_a", 0.6, 132, 730, 1090, 2440
To Pitch: 0.01, 75, 600
meanF0 = Get mean: 0, 0
selectObject: "Sound demo_a"
To Formant (burg): 0.0, 5, 5500, 0.025, 50
f1 = Get mean: 1, 0, 0
f2 = Get mean: 2, 0, 0
writeInfoLine: "Mean F0 = ", fixed$(meanF0, 2), " Hz"
appendInfoLine: "Mean F1 = ", fixed$(f1, 1), " Hz"
appendInfoLine: "Mean F2 = ", fixed$(f2, 1), " Hz"
selectObject: "Sound demo_a"
Voice report""",
    "Harmonic Sweep Loop" to """# Generate 3 harmonic test tones in a loop
clearinfo
for i from 1 to 3
  freq = 220 * i
  Create Sound from formula: "tone_'i'", 1, 0, 0.4, 44100, "0.4 * sin(2 * pi * 'freq' * x)"
  appendInfoLine: "Synthesized tone_'i' at ", freq, " Hz"
endfor""",
    "Build TextGrid & Inspect" to """# Create Sound + multi-tier TextGrid
clearinfo
Create Sound as vowel: "vowel_i", 0.5, 148, 270, 2290, 3010
To TextGrid: "words phonemes landmarks", "landmarks"
n = Get number of intervals: 1
writeInfoLine: "Created TextGrid with ", n, " interval(s) on tier 1"
"""
)

@Composable
fun ScriptAndInfoScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    modifier: Modifier = Modifier
) {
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
            Text("Praat Script & Info Window", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = viewModel::clearInfoLog,
                    modifier = Modifier.testTag("btn_clear_info")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear Info")
                }
                Button(
                    onClick = viewModel::runPraatScript,
                    enabled = !state.isBusy,
                    modifier = Modifier.testTag("btn_run_script").minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Run")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SCRIPT_RECIPES.forEach { (title, code) ->
                AssistChip(
                    onClick = { viewModel.updateScriptText(code) },
                    label = { Text(title) }
                )
            }
        }

        OutlinedTextField(
            value = state.scriptText,
            onValueChange = viewModel::updateScriptText,
            label = { Text("Praat Script Editor") },
            textStyle = TextStyle(fontFamily = JetBrainsMonoFamily, fontSize = 12.5.sp, lineHeight = 18.sp),
            modifier = Modifier.fillMaxWidth().weight(1.1f).testTag("input_praat_script")
        )

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier.fillMaxWidth().weight(0.9f)
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Text(
                    "Praat Info",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Text(
                        text = state.infoLog.ifBlank { "(Praat Info window is empty)" },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        ),
                        modifier = Modifier.testTag("text_praat_info")
                    )
                }
            }
        }
    }
}
