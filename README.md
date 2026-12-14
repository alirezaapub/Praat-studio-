# Praat Studio for Android

**English** | **[فارسی (Persian)](README.fa.md)**

A precision Android acoustic phonetics, speech analysis, synthesis, TextGrid annotation, and scripting studio powered by a native **C++17 NDK** digital signal processing engine (`libpraat_ndk.so`) and a modern **Jetpack Compose Material 3** interface—inspired by [Praat](https://github.com/praat/praat).

---

## Download Universal APK

A pre-built universal APK (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) is included directly in this repository:

- **[Download `PraatStudio-universal.apk`](releases/PraatStudio-universal.apk)**

---

## Key Features

### 1. Native C++17 NDK Acoustic Engine (`libpraat_ndk.so`)
- **Pitch Analysis**: Boersma (1993) Autocorrelation (`To Pitch (ac)...`) and Cross-Correlation (`To Pitch (cc)...`) with Viterbi path optimization.
- **Formant Tracking**: Burg LPC algorithm (`To Formant (burg)...`) with pre-emphasis, Gaussian windowing, and Aberth-Ehrlich complex polynomial root solving for $F_1$–$F_5$ and bandwidths.
- **Spectrogram, Spectrum & MFCC**: Broadband/narrowband STFT Spectrogram (`To Spectrogram...`), FFT Spectral Slice (`To Spectrum`), and Mel-Frequency Cepstral Coefficients (`To MFCC...`).
- **Intensity, Harmonicity & Clinical Voice Report**: Gaussian-windowed Intensity (`To Intensity...`), HNR (`To Harmonicity (ac)...`), glottal pulse detection (`To PointProcess`), and full **Voice Report** (Jitter local/rap/ppq5/ddp, Shimmer local/dB/apq3/apq5/apq11/dda, HNR, NHR, voice breaks).
- **Synthesis, Filtering & PSOLA**: Formula Sound synthesizer (`Create Sound from formula...`), Cascade Vowel Synthesizer (`Create Sound as vowel...`), Hann band-pass filtering, resampling, and PSOLA pitch/duration shifting.

### 2. Unified Multi-Track Sound & TextGrid Editor
- Time-synchronized **Waveform**, **Spectrogram**, and toggleable **Pitch**, **Formant**, **Intensity**, and **Glottal Pulse** overlays.
- Touch selection, cursor telemetry (`t`, `Δt`, `F0`, `F1`, `F2`, `Intensity dB`), zoom controls (`in`, `out`, `sel`, `all`), sub-range playback, and spectral slice extraction.
- Multi-tier **TextGrid** annotation (`IntervalTier` & `PointTier`) with boundary add/remove controls and a quick **IPA symbol bar**.

### 3. Live Microphone Monitor & Recorder
- Real-time `AudioRecord` capture with automatic sample-rate/source negotiation (`44.1 / 16 / 48 / 8 kHz`).
- Live oscilloscope waveform, scrolling spectrogram, peak/clipping VU meter, instantaneous $F_0$ pitch readout, and real-time **$F_1 \times F_2$ Vowel Space** tracker.
- One-tap **Save to List** or **Save & Edit** directly into the Objects workspace.

### 4. Praat Picture, Data Tables & Praat Scripting
- **Praat Picture**: Publication-style vector plotting for Waveform, Spectrogram, Pitch, Spectrum, Intensity, and Vowel Quadrilateral with PNG export.
- **Table Inspector**: Convert Pitch, Formant, Intensity, and TextGrid objects into browsable tables with CSV export.
- **Praat Script & Info Console**: Built-in Praat script interpreter supporting variables, `for`/`endfor` loops, `if`/`else`/`endif`, acoustic commands, and `writeInfoLine`/`appendInfoLine` output.
- **File I/O (SAF)**: Import WAV, MP3, M4A, OGG, FLAC, `.TextGrid`, and `.praat` scripts; export `.wav`, `.TextGrid`, `.csv`, and `.png`.

---

## Build from Source

### Requirements
- Android Studio / JDK 17+
- Android SDK (API 36), NDK (`28.2.13676358`), and CMake (`3.22.1`)

### Build Universal APK
```bash
./gradlew :app:assembleDebug
```
The compiled universal APK is generated at `app/build/outputs/apk/debug/app-debug.apk` (and mirrored to `releases/PraatStudio-universal.apk`).

---

## فارسی (خلاصه)

<div dir="rtl">

**Praat Studio** نسخه مدرن و اندرویدی ابزار تحلیل آواشناسی **Praat** است که هسته محاسباتی آن با **C++17 NDK** و رابط کاربری آن با **Jetpack Compose Material 3** پیاده‌سازی شده است.

- **[دانلود فایل نصبی یونیورسال (`PraatStudio-universal.apk`)](releases/PraatStudio-universal.apk)**
- **[مشاهده مستندات کامل به زبان فارسی (`README.fa.md`)](README.fa.md)**

</div>
