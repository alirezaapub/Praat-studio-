package com.example.praat.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.praat.model.*
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAcousticSignals
import com.example.praat.viewmodel.PraatDialogType
import com.example.praat.viewmodel.StudioTab
import com.example.praat.viewmodel.StudioUiState
import com.example.praat.viewmodel.StudioViewModel

@Composable
fun ObjectsScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    isPlaying: Boolean,
    onOpenDocument: () -> Unit,
    onSaveSelected: () -> Unit,
    modifier: Modifier = Modifier
) {
    var multiSelectMode by remember { mutableStateOf(false) }
    var renameDialogOpen by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }

    val selectedObjs = state.objects.filter { it.id in state.selectedIds }
    val selectedSounds = selectedObjs.filterIsInstance<SoundObject>()
    val hasSingleSound = selectedSounds.size == 1

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Praat Top Menu Bar: New / Open / Save / Demo
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = { viewModel.selectTab(StudioTab.LIVE_MIC) },
                modifier = Modifier.testTag("btn_new_record").minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Record")
            }

            OutlinedButton(
                onClick = { viewModel.openDialog(PraatDialogType.CREATE_VOWEL) },
                modifier = Modifier.testTag("btn_new_vowel").minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Vowel")
            }

            OutlinedButton(
                onClick = { viewModel.openDialog(PraatDialogType.CREATE_FORMULA) },
                modifier = Modifier.testTag("btn_new_formula").minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.Functions, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Formula")
            }

            OutlinedButton(
                onClick = onOpenDocument,
                modifier = Modifier.testTag("btn_open_file").minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open")
            }

            OutlinedButton(
                onClick = onSaveSelected,
                enabled = selectedObjs.size == 1,
                modifier = Modifier.testTag("btn_save_file").minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save")
            }
        }

        // Objects List Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Praat Objects (${state.objects.size})",
                style = MaterialTheme.typography.titleMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(
                    selected = multiSelectMode,
                    onClick = { multiSelectMode = !multiSelectMode },
                    label = { Text("Multi") },
                    leadingIcon = { Icon(Icons.Default.Checklist, contentDescription = null, modifier = Modifier.size(16.dp)) }
                )
                if (state.objects.isNotEmpty()) {
                    TextButton(
                        onClick = viewModel::removeSelectedObjects,
                        enabled = state.selectedIds.isNotEmpty(),
                        modifier = Modifier.testTag("btn_remove_object")
                    ) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        if (state.objects.isEmpty()) {
            EmptyStudioHeroCard(
                onLoadDemo = viewModel::loadDemoSpeechSession,
                onOpenMic = { viewModel.selectTab(StudioTab.LIVE_MIC) },
                onOpenFile = onOpenDocument,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                items(state.objects, key = { it.id }) { obj ->
                    val isSelected = obj.id in state.selectedIds
                    PraatObjectRow(
                        obj = obj,
                        isSelected = isSelected,
                        onClick = { viewModel.toggleObjectSelection(obj.id, multiSelect = multiSelectMode) },
                        onDoubleAction = {
                            when (obj) {
                                is SoundObject -> viewModel.openInEditor(obj)
                                is TextGridObject -> {
                                    viewModel.toggleObjectSelection(obj.id, false)
                                    viewModel.viewAndEditSelected()
                                }
                                is TableObject -> viewModel.selectTab(StudioTab.PICTURE)
                                else -> viewModel.sendSelectedToPicture()
                            }
                        }
                    )
                }
            }
        }

        // Dynamic Praat Command Panel (mirrors official right-side action buttons)
        if (selectedObjs.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                tonalElevation = 2.dp
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (selectedObjs.size == 1) "${selectedObjs.first().type.badge}: ${selectedObjs.first().name}"
                        else "${selectedObjs.size} objects selected",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    // Primary Actions Row
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (selectedObjs.any { it is SoundObject || it is TextGridObject }) {
                            Button(
                                onClick = viewModel::viewAndEditSelected,
                                modifier = Modifier.testTag("btn_view_and_edit").minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("View & Edit")
                            }
                        }

                        if (hasSingleSound) {
                            FilledTonalButton(
                                onClick = {
                                    if (isPlaying) viewModel.audioEngine.stopPlayback()
                                    else viewModel.playSelectedSound()
                                },
                                modifier = Modifier.testTag("btn_play_object").minimumInteractiveComponentSize()
                            ) {
                                Icon(if (isPlaying) Icons.Default.Stop else Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (isPlaying) "Stop" else "Play")
                            }
                        }

                        FilledTonalButton(
                            onClick = viewModel::sendSelectedToPicture,
                            modifier = Modifier.testTag("btn_draw_picture").minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Draw, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Draw")
                        }

                        if (selectedObjs.size == 1) {
                            OutlinedButton(
                                onClick = {
                                    renameText = selectedObjs.first().name
                                    renameDialogOpen = true
                                }
                            ) {
                                Text("Rename")
                            }
                        }
                    }

                    // Contextual Praat Analyse / Modify / Convert Menus
                    if (hasSingleSound) {
                        Text("Analyse & Annotate", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ActionChip("To Pitch...", "cmd_to_pitch") { viewModel.openDialog(PraatDialogType.TO_PITCH) }
                            ActionChip("To Formant (burg)...", "cmd_to_formant") { viewModel.openDialog(PraatDialogType.TO_FORMANT) }
                            ActionChip("To Spectrogram...", "cmd_to_spectrogram") { viewModel.openDialog(PraatDialogType.TO_SPECTROGRAM) }
                            ActionChip("To Spectrum", "cmd_to_spectrum") { viewModel.runToSpectrum() }
                            ActionChip("To Intensity...", "cmd_to_intensity") { viewModel.openDialog(PraatDialogType.TO_INTENSITY) }
                            ActionChip("To Harmonicity...", "cmd_to_hnr") { viewModel.openDialog(PraatDialogType.TO_HARMONICITY) }
                            ActionChip("To PointProcess", "cmd_to_pp") { viewModel.runToPointProcess() }
                            ActionChip("To MFCC...", "cmd_to_mfcc") { viewModel.openDialog(PraatDialogType.TO_MFCC) }
                            ActionChip("To TextGrid...", "cmd_to_tg") { viewModel.openDialog(PraatDialogType.CREATE_TEXTGRID) }
                            ActionChip("Voice report", "cmd_voice_report") { viewModel.runVoiceReport() }
                        }

                        Text("Modify & Filter", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ActionChip("Filter (Hann band)...", "cmd_filter") { viewModel.openDialog(PraatDialogType.FILTER_HANN) }
                            ActionChip("PSOLA Shift...", "cmd_psola") { viewModel.openDialog(PraatDialogType.PSOLA_SHIFT) }
                            ActionChip("Resample...", "cmd_resample") { viewModel.openDialog(PraatDialogType.RESAMPLE) }
                            ActionChip("Scale peak (0.99)", "cmd_scale") { viewModel.runScalePeak() }
                            ActionChip("Reverse", "cmd_reverse") { viewModel.runReverseSound() }
                        }
                    }

                    if (selectedSounds.size >= 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = viewModel::runConcatenateSelectedSounds) {
                                Text("Concatenate (${selectedSounds.size} Sounds)")
                            }
                        }
                    }

                    if (selectedObjs.size == 1 && selectedObjs.first().let { it is PitchObject || it is FormantObject || it is IntensityObject || it is TextGridObject }) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionChip("Down to Table (CSV)", "cmd_to_table") { viewModel.convertSelectedToTable() }
                        }
                    }
                }
            }
        }
    }

    if (renameDialogOpen) {
        AlertDialog(
            onDismissRequest = { renameDialogOpen = false },
            title = { Text("Rename object") },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            dismissButton = { TextButton(onClick = { renameDialogOpen = false }) { Text("Cancel") } },
            confirmButton = {
                Button(onClick = {
                    viewModel.renameSelectedObject(renameText)
                    renameDialogOpen = false
                }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun ActionChip(label: String, tag: String, onClick: () -> Unit) {
    AssistChip(
        onClick = onClick,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        modifier = Modifier.testTag(tag)
    )
}

@Composable
private fun PraatObjectRow(
    obj: PraatObject,
    isSelected: Boolean,
    onClick: () -> Unit,
    onDoubleAction: () -> Unit
) {
    val sig = LocalAcousticSignals.current
    val badgeColor = when (obj.type) {
        PraatObjectType.SOUND -> sig.waveform
        PraatObjectType.PITCH -> sig.pitch
        PraatObjectType.FORMANT -> sig.formant
        PraatObjectType.INTENSITY, PraatObjectType.HARMONICITY -> sig.intensity
        PraatObjectType.TEXT_GRID -> sig.tierAccent
        PraatObjectType.POINT_PROCESS -> sig.pulse
        else -> MaterialTheme.colorScheme.secondary
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("object_row_${obj.id}")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "${obj.id}. ${obj.type.badge}",
                    style = MaterialTheme.typography.labelSmall,
                    color = badgeColor,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = obj.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = obj.summary,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(onClick = onDoubleAction) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Inspect ${obj.name}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun EmptyStudioHeroCard(
    onLoadDemo: () -> Unit,
    onOpenMic: () -> Unit,
    onOpenFile: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxWidth().height(165.dp)) {
                Image(
                    painter = painterResource(id = R.drawable.img_acoustic_hero_1797270785671),
                    contentDescription = "Acoustic studio waveform and spectrogram artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                            )
                        )
                )
                Column(
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp)
                ) {
                    Text("Precision Acoustic Workstation", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Native C++17 NDK Speech Analysis, TextGrid & Praat Scripting",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenMic,
                    modifier = Modifier.fillMaxWidth().testTag("empty_record_mic").minimumInteractiveComponentSize()
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Record & Monitor Live Microphone")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    FilledTonalButton(
                        onClick = onLoadDemo,
                        modifier = Modifier.weight(1f).testTag("empty_load_demo").minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Load /ɑ i u/ Demo")
                    }
                    OutlinedButton(
                        onClick = onOpenFile,
                        modifier = Modifier.weight(1f).testTag("empty_open_file").minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Open WAV / TextGrid")
                    }
                }
            }
        }
    }
}
