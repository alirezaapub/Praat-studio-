package com.example.praat.viewmodel

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.praat.audio.AndroidAudioEngine
import com.example.praat.engine.NativePraatBridge
import com.example.praat.io.PraatFileCodec
import com.example.praat.model.*
import com.example.praat.script.PraatScriptEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val Context.studioDataStore by preferencesDataStore(name = "praat_studio_prefs")

enum class StudioTab(val label: String) {
    OBJECTS("Objects"),
    EDITOR("Editor"),
    LIVE_MIC("Live Mic"),
    PICTURE("Picture"),
    SCRIPT("Script")
}

enum class PraatDialogType {
    NONE,
    RECORD_NEW,
    CREATE_FORMULA,
    CREATE_VOWEL,
    CREATE_TEXTGRID,
    TO_PITCH,
    TO_FORMANT,
    TO_SPECTROGRAM,
    TO_INTENSITY,
    TO_HARMONICITY,
    TO_MFCC,
    FILTER_HANN,
    PSOLA_SHIFT,
    RESAMPLE,
    SPECTROGRAM_SETTINGS,
    INFO_POPUP
}

data class EditorState(
    val soundId: Int? = null,
    val textGridId: Int? = null,
    val viewStart: Double = 0.0,
    val viewEnd: Double = 1.0,
    val selStart: Double = 0.0,
    val selEnd: Double = 0.0,
    val maxFreqHz: Double = 5000.0,
    val windowLengthSec: Double = 0.005,
    val dynamicRangeDb: Double = 55.0,
    val showSpectrogram: Boolean = true,
    val showPitch: Boolean = true,
    val showFormants: Boolean = true,
    val showIntensity: Boolean = false,
    val showPulses: Boolean = false,
    val activeTierIndex: Int = 0,
    val spectrogram: SpectrogramObject? = null,
    val pitch: PitchObject? = null,
    val formant: FormantObject? = null,
    val intensity: IntensityObject? = null,
    val pulses: PointProcessObject? = null,
    val isComputingOverlays: Boolean = false
)

data class StudioUiState(
    val activeTab: StudioTab = StudioTab.OBJECTS,
    val isDarkTheme: Boolean = true,
    val objects: List<PraatObject> = emptyList(),
    val selectedIds: Set<Int> = emptySet(),
    val editor: EditorState = EditorState(),
    val activeDialog: PraatDialogType = PraatDialogType.NONE,
    val infoLog: String = "Praat Studio ready.\nNative C++17 NDK DSP Engine: " +
        if (NativePraatBridge.isNativeAvailable) "Active\n" else "Unavailable\n",
    val popupTitle: String = "Praat Info",
    val popupText: String = "",
    val scriptText: String = DEFAULT_PRAAT_SCRIPT,
    val pictureObjectIds: Set<Int> = emptySet(),
    val inspectedTableId: Int? = null,
    val statusBanner: String? = null,
    val isBusy: Boolean = false
)

const val DEFAULT_PRAAT_SCRIPT = """# Praat Studio Script — Vowel Formant & F0 Extraction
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
Voice report
"""

class StudioViewModel(application: Application) : AndroidViewModel(application) {

    private val darkThemeKey = booleanPreferencesKey("dark_theme")
    private val nextIdGen = AtomicInteger(1)

    val audioEngine = AndroidAudioEngine()

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    val isMonitoring = audioEngine.isMonitoring
    val isRecording = audioEngine.isRecording
    val recordedDurationSec = audioEngine.recordedDurationSec
    val liveTelemetry = audioEngine.liveTelemetry
    val liveSpectrogramHistory = audioEngine.liveSpectrogramHistory
    val isPlaying = audioEngine.isPlaying
    val playbackCursorSec = audioEngine.playbackCursorSec
    val micError = audioEngine.micError

    private val scriptEngine = PraatScriptEngine(
        getObjects = { _uiState.value.objects },
        addObject = { obj -> addObjectInternal(obj) },
        removeObjectById = { id -> removeObjectInternal(id) },
        nextId = { nextIdGen.getAndIncrement() },
        appendInfo = { msg -> appendInfoLine(msg) },
        clearInfo = { clearInfoLog() }
    )

    init {
        viewModelScope.launch {
            getApplication<Application>().studioDataStore.data.collect { prefs ->
                val dark = prefs[darkThemeKey] ?: true
                _uiState.update { it.copy(isDarkTheme = dark) }
            }
        }
    }

    fun toggleTheme() {
        val next = !_uiState.value.isDarkTheme
        _uiState.update { it.copy(isDarkTheme = next) }
        viewModelScope.launch {
            getApplication<Application>().studioDataStore.edit { prefs ->
                prefs[darkThemeKey] = next
            }
        }
    }

    fun selectTab(tab: StudioTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun openDialog(dialog: PraatDialogType) {
        _uiState.update { it.copy(activeDialog = dialog) }
    }

    fun closeDialog() {
        _uiState.update { it.copy(activeDialog = PraatDialogType.NONE) }
    }

    fun toggleObjectSelection(id: Int, multiSelect: Boolean = false) {
        _uiState.update { state ->
            val next = if (multiSelect) {
                if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id
            } else {
                setOf(id)
            }
            state.copy(selectedIds = next)
        }
    }

    fun selectAllObjects() {
        _uiState.update { state ->
            state.copy(selectedIds = state.objects.map { it.id }.toSet())
        }
    }

    private fun addObjectInternal(obj: PraatObject, select: Boolean = true) {
        _uiState.update { state ->
            val updated = state.objects + obj
            state.copy(
                objects = updated,
                selectedIds = if (select) setOf(obj.id) else state.selectedIds
            )
        }
    }

    private fun removeObjectInternal(id: Int) {
        _uiState.update { state ->
            val updated = state.objects.filterNot { it.id == id }
            val nextEditor = if (state.editor.soundId == id) {
                EditorState()
            } else if (state.editor.textGridId == id) {
                state.editor.copy(textGridId = null)
            } else state.editor
            state.copy(
                objects = updated,
                selectedIds = state.selectedIds - id,
                pictureObjectIds = state.pictureObjectIds - id,
                editor = nextEditor
            )
        }
    }

    fun removeSelectedObjects() {
        val ids = _uiState.value.selectedIds
        ids.forEach { removeObjectInternal(it) }
    }

    fun renameSelectedObject(newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val id = _uiState.value.selectedIds.firstOrNull() ?: return
        _uiState.update { state ->
            val updated = state.objects.map { obj ->
                if (obj.id != id) obj else when (obj) {
                    is SoundObject -> obj.copy(name = clean)
                    is PitchObject -> obj.copy(name = clean)
                    is FormantObject -> obj.copy(name = clean)
                    is IntensityObject -> obj.copy(name = clean)
                    is SpectrogramObject -> obj.copy(name = clean)
                    is SpectrumObject -> obj.copy(name = clean)
                    is HarmonicityObject -> obj.copy(name = clean)
                    is PointProcessObject -> obj.copy(name = clean)
                    is MfccObject -> obj.copy(name = clean)
                    is TextGridObject -> obj.copy(name = clean)
                    is TableObject -> obj.copy(name = clean)
                    is MatrixObject -> obj.copy(name = clean)
                }
            }
            state.copy(objects = updated)
        }
    }

    fun appendInfoLine(line: String) {
        _uiState.update { it.copy(infoLog = it.infoLog + line + "\n") }
    }

    fun clearInfoLog() {
        _uiState.update { it.copy(infoLog = "") }
    }

    fun showInfoPopup(title: String, body: String) {
        appendInfoLine(body)
        _uiState.update {
            it.copy(
                popupTitle = title,
                popupText = body,
                activeDialog = PraatDialogType.INFO_POPUP
            )
        }
    }

    // ========================================================================
    // Demo & Synthesis Creation Commands
    // ========================================================================
    fun loadDemoSpeechSession() {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val (sound, tg) = withContext(Dispatchers.Default) {
                val sr = 44100
                val segA = NativePraatBridge.synthesizeVowel(135.0, 730.0, 1090.0, 2440.0, 3400.0, 0.38, sr)
                val segI = NativePraatBridge.synthesizeVowel(152.0, 270.0, 2290.0, 3010.0, 3600.0, 0.36, sr)
                val segU = NativePraatBridge.synthesizeVowel(124.0, 300.0, 870.0, 2240.0, 3300.0, 0.42, sr)
                val gap = FloatArray((0.06 * sr).toInt())
                val combined = segA + gap + segI + gap + segU
                val sId = nextIdGen.getAndIncrement()
                val sObj = SoundObject(sId, "vowels_aiu", sr, combined)
                val dur = sObj.durationSec
                val t1 = 0.38
                val t2 = 0.44
                val t3 = 0.80
                val t4 = 0.86
                val tgObj = TextGridObject(
                    id = nextIdGen.getAndIncrement(),
                    name = "vowels_aiu",
                    xmin = 0.0,
                    xmax = dur,
                    tiers = listOf(
                        IntervalTier(
                            "phonemes",
                            listOf(
                                TextInterval(0.0, t1, "ɑ"),
                                TextInterval(t1, t2, ""),
                                TextInterval(t2, t3, "i"),
                                TextInterval(t3, t4, ""),
                                TextInterval(t4, dur, "u")
                            )
                        ),
                        IntervalTier(
                            "words",
                            listOf(
                                TextInterval(0.0, dur, "a-i-u")
                            )
                        ),
                        PointTier(
                            "landmarks",
                            listOf(
                                TextPoint(0.19, "V1"),
                                TextPoint(0.62, "V2"),
                                TextPoint(1.07, "V3")
                            )
                        )
                    )
                )
                sObj to tgObj
            }
            addObjectInternal(sound, select = true)
            addObjectInternal(tg, select = false)
            _uiState.update {
                it.copy(
                    selectedIds = setOf(sound.id, tg.id),
                    pictureObjectIds = setOf(sound.id, tg.id),
                    isBusy = false,
                    statusBanner = "Loaded synthesized /ɑ i u/ Sound + TextGrid"
                )
            }
            openInEditor(sound, tg)
        }
    }

    fun createSoundFromFormula(name: String, durationSec: Double, sampleRate: Int, formula: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val samples = withContext(Dispatchers.Default) {
                NativePraatBridge.synthesizeFromFormula(formula, durationSec, sampleRate)
            }
            if (samples.isEmpty()) {
                _uiState.update { it.copy(isBusy = false, statusBanner = "Formula error: check syntax (e.g. 0.5*sin(2*pi*440*x))") }
                return@launch
            }
            val obj = SoundObject(nextIdGen.getAndIncrement(), name.ifBlank { "formula" }, sampleRate, samples)
            addObjectInternal(obj)
            _uiState.update { it.copy(isBusy = false, activeDialog = PraatDialogType.NONE, statusBanner = "Created Sound ${obj.name}") }
        }
    }

    fun createVowelSound(name: String, durationSec: Double, f0: Double, f1: Double, f2: Double, f3: Double, f4: Double) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val samples = withContext(Dispatchers.Default) {
                NativePraatBridge.synthesizeVowel(f0, f1, f2, f3, f4, durationSec, 44100)
            }
            val obj = SoundObject(nextIdGen.getAndIncrement(), name.ifBlank { "vowel" }, 44100, samples)
            addObjectInternal(obj)
            _uiState.update { it.copy(isBusy = false, activeDialog = PraatDialogType.NONE, statusBanner = "Synthesized Sound ${obj.name}") }
        }
    }

    fun createTextGrid(tierNamesStr: String, pointTierNamesStr: String) {
        val selectedSound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id in _uiState.value.selectedIds }
        val duration = selectedSound?.durationSec ?: 1.0
        val name = selectedSound?.name ?: "untitled"
        val pointSet = pointTierNamesStr.split(" ").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        val tierNames = tierNamesStr.split(" ").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { listOf("words", "phonemes") }
        val tiers = tierNames.map { tName ->
            if (tName in pointSet) PointTier(tName, emptyList())
            else IntervalTier(tName, listOf(TextInterval(0.0, duration, "")))
        }
        val tg = TextGridObject(nextIdGen.getAndIncrement(), name, 0.0, duration, tiers)
        addObjectInternal(tg)
        _uiState.update {
            val nextSel = if (selectedSound != null) setOf(selectedSound.id, tg.id) else setOf(tg.id)
            it.copy(selectedIds = nextSel, activeDialog = PraatDialogType.NONE, statusBanner = "Created TextGrid ${tg.name}")
        }
    }

    // ========================================================================
    // Acoustic Analysis Commands (To Pitch / Formant / Spectrogram / etc.)
    // ========================================================================
    private fun primarySelectedSound(): SoundObject? {
        val objs = _uiState.value.objects
        return objs.filterIsInstance<SoundObject>().firstOrNull { it.id in _uiState.value.selectedIds }
    }

    fun runToPitch(
        timeStep: Double, pitchFloor: Double, pitchCeiling: Double,
        silenceThresh: Double, voicingThresh: Double, crossCorr: Boolean
    ) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val pitch = withContext(Dispatchers.Default) {
                NativePraatBridge.computePitch(
                    nextIdGen.getAndIncrement(), sound, timeStep, pitchFloor, pitchCeiling,
                    silenceThresh, voicingThresh, 0.01, 0.35, 0.14, crossCorr
                )
            }
            addObjectInternal(pitch)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Pitch ${pitch.name}") }
        }
    }

    fun runToFormantBurg(
        timeStep: Double, maxFormants: Int, maxFormantHz: Double,
        windowLengthSec: Double, preEmphasisHz: Double
    ) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val formant = withContext(Dispatchers.Default) {
                NativePraatBridge.computeFormantBurg(
                    nextIdGen.getAndIncrement(), sound, timeStep, maxFormants, maxFormantHz, windowLengthSec, preEmphasisHz
                )
            }
            addObjectInternal(formant)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Formant ${formant.name}") }
        }
    }

    fun runToSpectrogram(
        windowLengthSec: Double, maxFreqHz: Double, timeStep: Double, freqStepHz: Double, windowType: Int
    ) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val spec = withContext(Dispatchers.Default) {
                NativePraatBridge.computeSpectrogram(
                    nextIdGen.getAndIncrement(), sound, windowLengthSec, maxFreqHz, timeStep, freqStepHz, windowType, true
                )
            }
            addObjectInternal(spec)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Spectrogram ${spec.name}") }
        }
    }

    fun runToSpectrum() {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val spec = withContext(Dispatchers.Default) {
                NativePraatBridge.computeSpectrum(nextIdGen.getAndIncrement(), sound.name, sound.samples, sound.sampleRate, 5000.0, 512)
            }
            addObjectInternal(spec)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Spectrum ${spec.name}") }
        }
    }

    fun runToIntensity(minPitchHz: Double, timeStep: Double, subtractMean: Boolean) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val inten = withContext(Dispatchers.Default) {
                NativePraatBridge.computeIntensity(nextIdGen.getAndIncrement(), sound, minPitchHz, timeStep, subtractMean)
            }
            addObjectInternal(inten)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Intensity ${inten.name}") }
        }
    }

    fun runToHarmonicity(timeStep: Double, minPitchHz: Double, silenceThresh: Double, periodsPerWindow: Double) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val hnr = withContext(Dispatchers.Default) {
                NativePraatBridge.computeHarmonicity(nextIdGen.getAndIncrement(), sound, timeStep, minPitchHz, silenceThresh, periodsPerWindow)
            }
            addObjectInternal(hnr)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created Harmonicity ${hnr.name}") }
        }
    }

    fun runToPointProcess() {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val pp = withContext(Dispatchers.Default) {
                NativePraatBridge.computePointProcess(nextIdGen.getAndIncrement(), sound)
            }
            addObjectInternal(pp)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created PointProcess ${pp.name}") }
        }
    }

    fun runToMfcc(numCoeffs: Int, windowLengthSec: Double, timeStep: Double) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val mfcc = withContext(Dispatchers.Default) {
                NativePraatBridge.computeMfcc(nextIdGen.getAndIncrement(), sound, numCoeffs, windowLengthSec, timeStep)
            }
            addObjectInternal(mfcc)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created MFCC ${mfcc.name}") }
        }
    }

    fun runVoiceReport(soundOverride: SoundObject? = null, startSec: Double = 0.0, endSec: Double = 0.0) {
        val sound = soundOverride ?: primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val targetSound = if (endSec > startSec) {
                val i0 = (startSec * sound.sampleRate).toInt().coerceIn(0, sound.samples.size)
                val i1 = (endSec * sound.sampleRate).toInt().coerceIn(i0, sound.samples.size)
                sound.copy(samples = sound.samples.copyOfRange(i0, i1))
            } else sound
            val report = withContext(Dispatchers.Default) {
                NativePraatBridge.computeVoiceReport(targetSound)
            }
            _uiState.update { it.copy(isBusy = false) }
            showInfoPopup("Voice Report — ${sound.name}", report)
        }
    }

    // ========================================================================
    // Modify & Convert Commands
    // ========================================================================
    fun runFilterHannBand(fromHz: Double, toHz: Double, smoothingHz: Double) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val filtered = withContext(Dispatchers.Default) {
                NativePraatBridge.filterPassHannBand(sound.samples, sound.sampleRate, fromHz, toHz, smoothingHz)
            }
            val obj = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_band", sound.sampleRate, filtered)
            addObjectInternal(obj)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Filtered Sound ${obj.name}") }
        }
    }

    fun runPsolaShift(pitchFactor: Double, durationFactor: Double) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val shifted = withContext(Dispatchers.Default) {
                NativePraatBridge.psolaShift(sound.samples, sound.sampleRate, pitchFactor, durationFactor)
            }
            val obj = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_psola", sound.sampleRate, shifted)
            addObjectInternal(obj)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Created PSOLA Sound ${obj.name}") }
        }
    }

    fun runResample(newRate: Int) {
        val sound = primarySelectedSound() ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true, activeDialog = PraatDialogType.NONE) }
            val resampled = withContext(Dispatchers.Default) {
                NativePraatBridge.resample(sound.samples, sound.sampleRate, newRate)
            }
            val obj = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_${newRate}", newRate, resampled)
            addObjectInternal(obj)
            _uiState.update { it.copy(isBusy = false, statusBanner = "Resampled to $newRate Hz") }
        }
    }

    fun runScalePeak(newPeak: Float = 0.99f) {
        val sound = primarySelectedSound() ?: return
        var maxA = 0f
        for (s in sound.samples) maxA = max(maxA, abs(s))
        if (maxA < 1e-6f) return
        val factor = newPeak / maxA
        val scaled = FloatArray(sound.samples.size) { i -> sound.samples[i] * factor }
        val obj = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_scaled", sound.sampleRate, scaled)
        addObjectInternal(obj)
        _uiState.update { it.copy(statusBanner = "Scaled peak to $newPeak") }
    }

    fun runReverseSound() {
        val sound = primarySelectedSound() ?: return
        val rev = sound.samples.reversedArray()
        val obj = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_rev", sound.sampleRate, rev)
        addObjectInternal(obj)
        _uiState.update { it.copy(statusBanner = "Reversed ${sound.name}") }
    }

    fun runConcatenateSelectedSounds() {
        val sounds = _uiState.value.objects.filterIsInstance<SoundObject>().filter { it.id in _uiState.value.selectedIds }
        if (sounds.size < 2) return
        val sr = sounds.first().sampleRate
        val total = sounds.sumOf { it.samples.size }
        val merged = FloatArray(total)
        var off = 0
        for (s in sounds) {
            val res = if (s.sampleRate == sr) s.samples else NativePraatBridge.resample(s.samples, s.sampleRate, sr)
            if (off + res.size <= merged.size) {
                System.arraycopy(res, 0, merged, off, res.size)
                off += res.size
            }
        }
        val obj = SoundObject(nextIdGen.getAndIncrement(), "chain", sr, merged.copyOf(off))
        addObjectInternal(obj)
        _uiState.update { it.copy(statusBanner = "Concatenated ${sounds.size} Sounds") }
    }

    fun convertSelectedToTable() {
        val sel = _uiState.value.objects.firstOrNull { it.id in _uiState.value.selectedIds } ?: return
        val table = when (sel) {
            is PitchObject -> TableObject(
                nextIdGen.getAndIncrement(),
                "${sel.name}_pitch",
                listOf("time_s", "F0_Hz", "strength"),
                sel.f0.indices.map { i ->
                    listOf(
                        String.format("%.4f", sel.t1 + i * sel.dt),
                        String.format("%.2f", sel.f0[i]),
                        String.format("%.3f", sel.strength[i])
                    )
                }
            )
            is FormantObject -> TableObject(
                nextIdGen.getAndIncrement(),
                "${sel.name}_formants",
                listOf("time_s", "F1_Hz", "F2_Hz", "F3_Hz", "F4_Hz"),
                sel.frames.map { fr ->
                    listOf(
                        String.format("%.4f", fr.time),
                        String.format("%.1f", fr.frequencies.getOrElse(0) { 0f }),
                        String.format("%.1f", fr.frequencies.getOrElse(1) { 0f }),
                        String.format("%.1f", fr.frequencies.getOrElse(2) { 0f }),
                        String.format("%.1f", fr.frequencies.getOrElse(3) { 0f })
                    )
                }
            )
            is IntensityObject -> TableObject(
                nextIdGen.getAndIncrement(),
                "${sel.name}_intensity",
                listOf("time_s", "intensity_dB"),
                sel.db.indices.map { i ->
                    listOf(
                        String.format("%.4f", sel.t1 + i * sel.dt),
                        String.format("%.2f", sel.db[i])
                    )
                }
            )
            is TextGridObject -> {
                val rows = ArrayList<List<String>>()
                sel.tiers.forEach { tier ->
                    when (tier) {
                        is IntervalTier -> tier.intervals.forEach { iv ->
                            rows.add(listOf(tier.name, "interval", String.format("%.4f", iv.xmin), String.format("%.4f", iv.xmax), iv.text))
                        }
                        is PointTier -> tier.points.forEach { pt ->
                            rows.add(listOf(tier.name, "point", String.format("%.4f", pt.time), String.format("%.4f", pt.time), pt.mark))
                        }
                    }
                }
                TableObject(nextIdGen.getAndIncrement(), "${sel.name}_tg", listOf("tier", "type", "tmin", "tmax", "text"), rows)
            }
            else -> return
        }
        addObjectInternal(table)
        _uiState.update { it.copy(inspectedTableId = table.id, activeTab = StudioTab.PICTURE, statusBanner = "Converted to Table ${table.name}") }
    }

    fun sendSelectedToPicture() {
        val ids = _uiState.value.selectedIds
        if (ids.isEmpty()) return
        _uiState.update { it.copy(pictureObjectIds = ids, activeTab = StudioTab.PICTURE) }
    }

    // ========================================================================
    // Sound & TextGrid Editor Control
    // ========================================================================
    fun viewAndEditSelected() {
        val selected = _uiState.value.objects.filter { it.id in _uiState.value.selectedIds }
        val sound = selected.filterIsInstance<SoundObject>().firstOrNull()
        val tg = selected.filterIsInstance<TextGridObject>().firstOrNull()
            ?: if (sound != null) _uiState.value.objects.filterIsInstance<TextGridObject>().firstOrNull { it.name == sound.name } else null
        if (sound != null) {
            openInEditor(sound, tg)
        } else if (tg != null) {
            val matchingSound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.name == tg.name }
                ?: _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull()
            if (matchingSound != null) openInEditor(matchingSound, tg)
        }
    }

    fun openInEditor(sound: SoundObject, textGrid: TextGridObject? = null) {
        val dur = max(0.01, sound.durationSec)
        _uiState.update {
            it.copy(
                activeTab = StudioTab.EDITOR,
                editor = it.editor.copy(
                    soundId = sound.id,
                    textGridId = textGrid?.id,
                    viewStart = 0.0,
                    viewEnd = dur,
                    selStart = 0.0,
                    selEnd = 0.0,
                    isComputingOverlays = true
                )
            )
        }
        recomputeEditorOverlays(sound)
    }

    fun attachOrCreateEditorTextGrid() {
        val soundId = _uiState.value.editor.soundId ?: return
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == soundId } ?: return
        val existing = _uiState.value.objects.filterIsInstance<TextGridObject>().firstOrNull { it.name == sound.name }
        if (existing != null) {
            _uiState.update { it.copy(editor = it.editor.copy(textGridId = existing.id)) }
        } else {
            val tg = TextGridObject(
                nextIdGen.getAndIncrement(),
                sound.name,
                0.0,
                sound.durationSec,
                listOf(IntervalTier("phonemes", listOf(TextInterval(0.0, sound.durationSec, ""))))
            )
            addObjectInternal(tg, select = false)
            _uiState.update { it.copy(editor = it.editor.copy(textGridId = tg.id)) }
        }
    }

    private fun recomputeEditorOverlays(sound: SoundObject) {
        val ed = _uiState.value.editor
        viewModelScope.launch {
            val (spec, pitch, formant, intensity, pulses) = withContext(Dispatchers.Default) {
                val sp = NativePraatBridge.computeSpectrogram(
                    -1, sound, ed.windowLengthSec, ed.maxFreqHz, max(0.002, sound.durationSec / 800.0), 20.0, 0, true
                )
                val pi = NativePraatBridge.computePitch(-1, sound, 0.01, 75.0, 600.0)
                val fm = NativePraatBridge.computeFormantBurg(-1, sound, 0.01, 5, ed.maxFreqHz, 0.025, 50.0)
                val inten = NativePraatBridge.computeIntensity(-1, sound, 100.0, 0.01, true)
                val pp = NativePraatBridge.computePointProcess(-1, sound)
                Quintuple(sp, pi, fm, inten, pp)
            }
            _uiState.update { state ->
                if (state.editor.soundId != sound.id) state
                else state.copy(
                    editor = state.editor.copy(
                        spectrogram = spec,
                        pitch = pitch,
                        formant = formant,
                        intensity = intensity,
                        pulses = pulses,
                        isComputingOverlays = false
                    )
                )
            }
        }
    }

    private data class Quintuple<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    fun updateEditorSettings(maxFreqHz: Double, windowLenSec: Double, dynamicRangeDb: Double) {
        _uiState.update {
            it.copy(
                activeDialog = PraatDialogType.NONE,
                editor = it.editor.copy(
                    maxFreqHz = maxFreqHz,
                    windowLengthSec = windowLenSec,
                    dynamicRangeDb = dynamicRangeDb,
                    isComputingOverlays = true
                )
            )
        }
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == _uiState.value.editor.soundId }
        if (sound != null) recomputeEditorOverlays(sound)
    }

    fun toggleEditorOverlay(
        spectrogram: Boolean? = null,
        pitch: Boolean? = null,
        formants: Boolean? = null,
        intensity: Boolean? = null,
        pulses: Boolean? = null
    ) {
        _uiState.update { state ->
            val ed = state.editor
            state.copy(
                editor = ed.copy(
                    showSpectrogram = spectrogram ?: ed.showSpectrogram,
                    showPitch = pitch ?: ed.showPitch,
                    showFormants = formants ?: ed.showFormants,
                    showIntensity = intensity ?: ed.showIntensity,
                    showPulses = pulses ?: ed.showPulses
                )
            )
        }
    }

    fun setEditorSelection(t1: Double, t2: Double) {
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == _uiState.value.editor.soundId } ?: return
        val dur = sound.durationSec
        val a = min(t1, t2).coerceIn(0.0, dur)
        val b = max(t1, t2).coerceIn(0.0, dur)
        _uiState.update { it.copy(editor = it.editor.copy(selStart = a, selEnd = b)) }
    }

    fun setEditorViewport(start: Double, end: Double) {
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == _uiState.value.editor.soundId } ?: return
        val dur = max(0.01, sound.durationSec)
        val span = (end - start).coerceIn(0.005, dur)
        val s = start.coerceIn(0.0, dur - span)
        _uiState.update { it.copy(editor = it.editor.copy(viewStart = s, viewEnd = s + span)) }
    }

    fun zoomEditor(mode: String) {
        val ed = _uiState.value.editor
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == ed.soundId } ?: return
        val dur = max(0.01, sound.durationSec)
        val span = ed.viewEnd - ed.viewStart
        val center = if (ed.selEnd > ed.selStart) 0.5 * (ed.selStart + ed.selEnd) else 0.5 * (ed.viewStart + ed.viewEnd)
        when (mode) {
            "in" -> {
                val nextSpan = max(0.01, span * 0.5)
                setEditorViewport(center - nextSpan * 0.5, center + nextSpan * 0.5)
            }
            "out" -> {
                val nextSpan = min(dur, span * 2.0)
                setEditorViewport(center - nextSpan * 0.5, center + nextSpan * 0.5)
            }
            "sel" -> {
                if (ed.selEnd - ed.selStart > 0.002) {
                    setEditorViewport(ed.selStart, ed.selEnd)
                }
            }
            "all" -> setEditorViewport(0.0, dur)
        }
    }

    fun playEditorSelectionOrVisible(visibleOnly: Boolean = false) {
        val ed = _uiState.value.editor
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == ed.soundId } ?: return
        val (s, e) = if (!visibleOnly && ed.selEnd - ed.selStart > 0.01) {
            ed.selStart to ed.selEnd
        } else {
            ed.viewStart to ed.viewEnd
        }
        audioEngine.playSoundRange(sound, s, e)
    }

    fun playSelectedSound() {
        val sound = primarySelectedSound() ?: return
        audioEngine.playSoundRange(sound, 0.0, sound.durationSec)
    }

    fun extractEditorSelectionToSound() {
        val ed = _uiState.value.editor
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == ed.soundId } ?: return
        if (ed.selEnd - ed.selStart < 0.005) return
        val i0 = (ed.selStart * sound.sampleRate).toInt().coerceIn(0, sound.samples.size)
        val i1 = (ed.selEnd * sound.sampleRate).toInt().coerceIn(i0, sound.samples.size)
        val extracted = SoundObject(nextIdGen.getAndIncrement(), "${sound.name}_part", sound.sampleRate, sound.samples.copyOfRange(i0, i1))
        addObjectInternal(extracted, select = false)
        _uiState.update { it.copy(statusBanner = "Extracted Sound ${extracted.name}") }
    }

    fun viewSpectralSliceAtCursor() {
        val ed = _uiState.value.editor
        val sound = _uiState.value.objects.filterIsInstance<SoundObject>().firstOrNull { it.id == ed.soundId } ?: return
        val centerT = if (ed.selEnd > ed.selStart) 0.5 * (ed.selStart + ed.selEnd) else ed.selStart
        val halfWin = (0.015 * sound.sampleRate).toInt()
        val cIdx = (centerT * sound.sampleRate).toInt().coerceIn(0, sound.samples.size - 1)
        val s0 = max(0, cIdx - halfWin)
        val s1 = min(sound.samples.size, cIdx + halfWin)
        if (s1 - s0 < 16) return
        val slice = sound.samples.copyOfRange(s0, s1)
        val spec = NativePraatBridge.computeSpectrum(nextIdGen.getAndIncrement(), "${sound.name}_slice", slice, sound.sampleRate, ed.maxFreqHz, 256)
        addObjectInternal(spec, select = false)
        _uiState.update { it.copy(pictureObjectIds = setOf(spec.id), activeTab = StudioTab.PICTURE, statusBanner = "Created Spectral Slice at ${String.format("%.3f", centerT)} s") }
    }

    // ========================================================================
    // TextGrid Editing in Editor
    // ========================================================================
    fun selectEditorTier(index: Int) {
        _uiState.update { it.copy(editor = it.editor.copy(activeTierIndex = index)) }
    }

    fun addTextGridBoundaryAtCursor() {
        val ed = _uiState.value.editor
        val tgId = ed.textGridId ?: return
        val t = ed.selStart
        _uiState.update { state ->
            val updatedObjs = state.objects.map { obj ->
                if (obj !is TextGridObject || obj.id != tgId) obj
                else {
                    val newTiers = obj.tiers.mapIndexed { idx, tier ->
                        if (idx != ed.activeTierIndex) tier
                        else when (tier) {
                            is IntervalTier -> {
                                val nextIvs = ArrayList<TextInterval>()
                                for (iv in tier.intervals) {
                                    if (t > iv.xmin + 0.005 && t < iv.xmax - 0.005) {
                                        nextIvs.add(TextInterval(iv.xmin, t, iv.text))
                                        nextIvs.add(TextInterval(t, iv.xmax, ""))
                                    } else {
                                        nextIvs.add(iv)
                                    }
                                }
                                tier.copy(intervals = nextIvs)
                            }
                            is PointTier -> {
                                val nextPts = (tier.points + TextPoint(t, "")).sortedBy { it.time }
                                tier.copy(points = nextPts)
                            }
                        }
                    }
                    obj.copy(tiers = newTiers)
                }
            }
            state.copy(objects = updatedObjs)
        }
    }

    fun removeNearestTextGridBoundary() {
        val ed = _uiState.value.editor
        val tgId = ed.textGridId ?: return
        val t = ed.selStart
        _uiState.update { state ->
            val updatedObjs = state.objects.map { obj ->
                if (obj !is TextGridObject || obj.id != tgId) obj
                else {
                    val newTiers = obj.tiers.mapIndexed { idx, tier ->
                        if (idx != ed.activeTierIndex) tier
                        else when (tier) {
                            is IntervalTier -> {
                                if (tier.intervals.size <= 1) tier
                                else {
                                    var bestIdx = -1
                                    var bestDist = Double.MAX_VALUE
                                    for (i in 0 until tier.intervals.size - 1) {
                                        val d = abs(tier.intervals[i].xmax - t)
                                        if (d < bestDist) {
                                            bestDist = d
                                            bestIdx = i
                                        }
                                    }
                                    if (bestIdx >= 0) {
                                        val merged = ArrayList<TextInterval>()
                                        var i = 0
                                        while (i < tier.intervals.size) {
                                            if (i == bestIdx) {
                                                val a = tier.intervals[i]
                                                val b = tier.intervals[i + 1]
                                                val combinedText = listOf(a.text, b.text).filter { it.isNotEmpty() }.joinToString(" ")
                                                merged.add(TextInterval(a.xmin, b.xmax, combinedText))
                                                i += 2
                                            } else {
                                                merged.add(tier.intervals[i])
                                                i++
                                            }
                                        }
                                        tier.copy(intervals = merged)
                                    } else tier
                                }
                            }
                            is PointTier -> {
                                val nearest = tier.points.minByOrNull { abs(it.time - t) }
                                if (nearest != null) tier.copy(points = tier.points - nearest) else tier
                            }
                        }
                    }
                    obj.copy(tiers = newTiers)
                }
            }
            state.copy(objects = updatedObjs)
        }
    }

    fun updateActiveIntervalOrPointLabel(newText: String) {
        val ed = _uiState.value.editor
        val tgId = ed.textGridId ?: return
        val t = if (ed.selEnd > ed.selStart) 0.5 * (ed.selStart + ed.selEnd) else ed.selStart
        _uiState.update { state ->
            val updatedObjs = state.objects.map { obj ->
                if (obj !is TextGridObject || obj.id != tgId) obj
                else {
                    val newTiers = obj.tiers.mapIndexed { idx, tier ->
                        if (idx != ed.activeTierIndex) tier
                        else when (tier) {
                            is IntervalTier -> {
                                val nextIvs = tier.intervals.map { iv ->
                                    if (t >= iv.xmin && t <= iv.xmax) iv.copy(text = newText) else iv
                                }
                                tier.copy(intervals = nextIvs)
                            }
                            is PointTier -> {
                                val nearest = tier.points.minByOrNull { abs(it.time - t) }
                                if (nearest != null) {
                                    tier.copy(points = tier.points.map { if (it == nearest) it.copy(mark = newText) else it })
                                } else tier
                            }
                        }
                    }
                    obj.copy(tiers = newTiers)
                }
            }
            state.copy(objects = updatedObjs)
        }
    }

    fun addTierToEditorTextGrid(name: String, isPointTier: Boolean) {
        val ed = _uiState.value.editor
        val tgId = ed.textGridId ?: return
        val clean = name.trim().ifEmpty { "tier" }
        _uiState.update { state ->
            val updatedObjs = state.objects.map { obj ->
                if (obj !is TextGridObject || obj.id != tgId) obj
                else {
                    val newTier = if (isPointTier) PointTier(clean, emptyList())
                    else IntervalTier(clean, listOf(TextInterval(obj.xmin, obj.xmax, "")))
                    obj.copy(tiers = obj.tiers + newTier)
                }
            }
            state.copy(objects = updatedObjs)
        }
    }

    // ========================================================================
    // Live Microphone & File I/O & Scripting
    // ========================================================================
    private fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            getApplication(),
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startLiveMic(recordImmediately: Boolean = false) {
        if (!hasRecordPermission()) {
            _uiState.update { it.copy(statusBanner = "Grant Microphone permission to start Live Mic") }
            return
        }
        audioEngine.startLiveMonitor(44100, recordImmediately)
    }

    fun toggleMicRecording() {
        if (!hasRecordPermission()) {
            _uiState.update { it.copy(statusBanner = "Grant Microphone permission to record") }
            return
        }
        if (!audioEngine.isMonitoring.value) {
            audioEngine.startLiveMonitor(44100, startRecordingImmediately = true)
        } else {
            audioEngine.toggleRecording(!audioEngine.isRecording.value)
        }
    }

    fun commitMicRecordingToObjects(openInEditorAfter: Boolean = false) {
        val count = _uiState.value.objects.count { it is SoundObject } + 1
        val sound = audioEngine.commitRecordingKeepMonitoring(nextIdGen.getAndIncrement(), "mic_$count")
        if (sound == null) {
            _uiState.update { it.copy(statusBanner = "No audio recorded yet — tap Record first") }
            return
        }
        addObjectInternal(sound, select = true)
        _uiState.update { it.copy(statusBanner = "Saved Sound ${sound.name} (${String.format("%.2f", sound.durationSec)} s)") }
        if (openInEditorAfter) {
            audioEngine.stopLiveMonitor()
            openInEditor(sound, null)
        }
    }

    fun stopLiveMic() {
        audioEngine.stopLiveMonitor()
    }

    fun importFileUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            val ctx = getApplication<Application>()
            val name = PraatFileCodec.queryDisplayName(ctx, uri)
            val ext = name.substringAfterLast('.', "").lowercase()
            withContext(Dispatchers.IO) {
                when (ext) {
                    "textgrid" -> {
                        val txt = PraatFileCodec.readTextUri(ctx, uri)
                        val tg = txt?.let { PraatFileCodec.parseTextGrid(it, nextIdGen.getAndIncrement(), name.substringBeforeLast('.')) }
                        if (tg != null) {
                            addObjectInternal(tg)
                            _uiState.update { it.copy(statusBanner = "Opened TextGrid ${tg.name}") }
                        } else {
                            _uiState.update { it.copy(statusBanner = "Could not parse TextGrid file") }
                        }
                    }
                    "praat", "psc", "txt" -> {
                        val txt = PraatFileCodec.readTextUri(ctx, uri)
                        if (txt != null) {
                            _uiState.update { it.copy(scriptText = txt, activeTab = StudioTab.SCRIPT, statusBanner = "Loaded script $name") }
                        }
                    }
                    else -> {
                        val sound = PraatFileCodec.readAudioUri(ctx, uri, nextIdGen.getAndIncrement())
                        if (sound != null) {
                            addObjectInternal(sound)
                            _uiState.update { it.copy(statusBanner = "Opened Sound ${sound.name}") }
                        } else {
                            _uiState.update { it.copy(statusBanner = "Unsupported or unreadable audio file") }
                        }
                    }
                }
            }
            _uiState.update { it.copy(isBusy = false) }
        }
    }

    fun exportSelectedObjectToUri(uri: Uri) {
        val sel = _uiState.value.objects.firstOrNull { it.id in _uiState.value.selectedIds } ?: return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    when (sel) {
                        is SoundObject -> PraatFileCodec.writeWav(sel, out)
                        is TextGridObject -> out.write(PraatFileCodec.serializeTextGrid(sel).toByteArray())
                        is TableObject -> out.write(PraatFileCodec.serializeTableCsv(sel).toByteArray())
                        else -> out.write(sel.summary.toByteArray())
                    }
                }
            }
            _uiState.update { it.copy(statusBanner = "Exported ${sel.name}") }
        }
    }

    fun exportBitmapToUri(uri: Uri, bitmap: Bitmap) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { out ->
                    PraatFileCodec.writeBitmapPng(bitmap, out)
                }
            }
            _uiState.update { it.copy(statusBanner = "Saved Praat Picture PNG") }
        }
    }

    fun updateScriptText(text: String) {
        _uiState.update { it.copy(scriptText = text) }
    }

    fun runPraatScript() {
        val script = _uiState.value.scriptText
        val selIds = _uiState.value.selectedIds.toList()
        viewModelScope.launch {
            _uiState.update { it.copy(isBusy = true) }
            withContext(Dispatchers.Default) {
                scriptEngine.execute(script, selIds)
            }
            _uiState.update { it.copy(isBusy = false, statusBanner = "Script execution finished") }
        }
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
