package com.example.praat.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.praat.model.SoundObject
import com.example.praat.model.TableObject
import com.example.praat.model.TextGridObject
import com.example.praat.ui.components.PraatDialogsHost
import com.example.praat.ui.screens.*
import com.example.praat.viewmodel.StudioTab
import com.example.praat.viewmodel.StudioViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PraatStudioApp(viewModel: StudioViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isMonitoring by viewModel.isMonitoring.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()
    val recordedDuration by viewModel.recordedDurationSec.collectAsStateWithLifecycle()
    val telemetry by viewModel.liveTelemetry.collectAsStateWithLifecycle()
    val specHistory by viewModel.liveSpectrogramHistory.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playbackCursor by viewModel.playbackCursorSec.collectAsStateWithLifecycle()
    val micError by viewModel.micError.collectAsStateWithLifecycle()

    var pendingExportBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var pendingExportTable by remember { mutableStateOf<TableObject?>(null) }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> uri?.let { viewModel.importFileUri(it) } }
    )

    val saveObjectLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
        onResult = { uri -> uri?.let { viewModel.exportSelectedObjectToUri(it) } }
    )

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
        onResult = { uri ->
            val bmp = pendingExportBitmap
            if (uri != null && bmp != null) {
                viewModel.exportBitmapToUri(uri, bmp)
            }
            pendingExportBitmap = null
        }
    )

    val saveCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            val tbl = pendingExportTable
            if (uri != null && tbl != null) {
                viewModel.toggleObjectSelection(tbl.id, false)
                viewModel.exportSelectedObjectToUri(uri)
            }
            pendingExportTable = null
        }
    )

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(state.statusBanner) {
        val msg = state.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.dismissBanner()
        }
    }

    if (state.activeTab != StudioTab.OBJECTS) {
        BackHandler { viewModel.selectTab(StudioTab.OBJECTS) }
    }

    val openFileAction = {
        openDocLauncher.launch(arrayOf("audio/*", "text/*", "application/octet-stream"))
    }

    val saveSelectedAction = {
        val sel = state.objects.firstOrNull { it.id in state.selectedIds }
        val suggested = when (sel) {
            is SoundObject -> "${sel.name}.wav"
            is TextGridObject -> "${sel.name}.TextGrid"
            is TableObject -> "${sel.name}.csv"
            else -> "${sel?.name ?: "export"}.txt"
        }
        saveObjectLauncher.launch(suggested)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 720.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Praat Studio", fontWeight = FontWeight.Bold)
                            if (state.isBusy || state.editor.isComputingOverlays) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = openFileAction,
                            modifier = Modifier.testTag("top_open_file")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = "Open audio or TextGrid file")
                        }
                        IconButton(
                            onClick = viewModel::toggleTheme,
                            modifier = Modifier.testTag("top_toggle_theme")
                        ) {
                            Icon(
                                if (state.isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = "Toggle dark or light laboratory theme"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!isWideScreen) {
                    NavigationBar(windowInsets = WindowInsets.navigationBars) {
                        StudioTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isWideScreen) {
                    NavigationRail {
                        StudioTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = state.activeTab == tab,
                                onClick = { viewModel.selectTab(tab) },
                                icon = { TabIcon(tab) },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_tab_${tab.name.lowercase()}")
                            )
                        }
                    }

                    // Persistent Left Objects Drawer on wide tablets/foldables when viewing Editor/Picture
                    if (state.activeTab == StudioTab.EDITOR || state.activeTab == StudioTab.PICTURE) {
                        ObjectsScreen(
                            state = state,
                            viewModel = viewModel,
                            isPlaying = isPlaying,
                            onOpenDocument = openFileAction,
                            onSaveSelected = saveSelectedAction,
                            modifier = Modifier.width(340.dp)
                        )
                        VerticalDivider()
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (state.activeTab) {
                        StudioTab.OBJECTS -> ObjectsScreen(
                            state = state,
                            viewModel = viewModel,
                            isPlaying = isPlaying,
                            onOpenDocument = openFileAction,
                            onSaveSelected = saveSelectedAction
                        )
                        StudioTab.EDITOR -> SoundEditorScreen(
                            state = state,
                            viewModel = viewModel,
                            isPlaying = isPlaying,
                            playbackCursorSec = playbackCursor
                        )
                        StudioTab.LIVE_MIC -> LiveMicScreen(
                            viewModel = viewModel,
                            isMonitoring = isMonitoring,
                            isRecording = isRecording,
                            recordedDurationSec = recordedDuration,
                            telemetry = telemetry,
                            specHistory = specHistory,
                            micError = micError
                        )
                        StudioTab.PICTURE -> PictureAndTableScreen(
                            state = state,
                            viewModel = viewModel,
                            onExportPicturePng = { bmp ->
                                pendingExportBitmap = bmp
                                savePngLauncher.launch("praat_picture.png")
                            },
                            onExportTableCsv = { tbl ->
                                pendingExportTable = tbl
                                saveCsvLauncher.launch("${tbl.name}.csv")
                            }
                        )
                        StudioTab.SCRIPT -> ScriptAndInfoScreen(
                            state = state,
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
    }

    PraatDialogsHost(state = state, viewModel = viewModel)
}

@Composable
private fun TabIcon(tab: StudioTab) {
    val icon = when (tab) {
        StudioTab.OBJECTS -> Icons.Default.List
        StudioTab.EDITOR -> Icons.Default.Tune
        StudioTab.LIVE_MIC -> Icons.Default.Mic
        StudioTab.PICTURE -> Icons.Default.Draw
        StudioTab.SCRIPT -> Icons.Default.Code
    }
    Icon(icon, contentDescription = tab.label)
}
