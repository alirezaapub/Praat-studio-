#include <jni.h>
#include <string>
#include <vector>
#include "praat_dsp.h"

static std::string jstringToStd(JNIEnv* env, jstring jstr) {
    if (!jstr) return "";
    const char* utf = env->GetStringUTFChars(jstr, nullptr);
    std::string out(utf ? utf : "");
    if (utf) env->ReleaseStringUTFChars(jstr, utf);
    return out;
}

extern "C" {

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToPitch(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble timeStep, jdouble pitchFloor, jdouble pitchCeiling,
    jdouble silenceThreshold, jdouble voicingThreshold,
    jdouble octaveCost, jdouble octaveJumpCost, jdouble voicedUnvoicedCost,
    jboolean crossCorrelation
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toPitch(
        samples, n, sampleRate, timeStep, pitchFloor, pitchCeiling,
        silenceThreshold, voicingThreshold, octaveCost, octaveJumpCost, voicedUnvoicedCost,
        crossCorrelation == JNI_TRUE
    );
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    // Pack: [dt, t1, count, f0_0..f0_{count-1}, str_0..str_{count-1}]
    int count = static_cast<int>(res.f0.size());
    std::vector<float> packed(3 + count * 2);
    packed[0] = static_cast<float>(res.dt);
    packed[1] = static_cast<float>(res.t1);
    packed[2] = static_cast<float>(count);
    for (int i = 0; i < count; ++i) {
        packed[3 + i] = static_cast<float>(res.f0[i]);
        packed[3 + count + i] = static_cast<float>(res.strength[i]);
    }
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToFormantBurg(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble timeStep, jint maxFormants, jdouble maxFormantHz,
    jdouble windowLengthSec, jdouble preEmphasisHz
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toFormantBurg(
        samples, n, sampleRate, timeStep, maxFormants, maxFormantHz, windowLengthSec, preEmphasisHz
    );
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    // Pack: [dt, t1, numFrames, (time, nFormants, f1..f5, b1..b5)*numFrames] -> stride 12 per frame
    int numFrames = static_cast<int>(res.frames.size());
    std::vector<float> packed(3 + numFrames * 12, 0.0f);
    packed[0] = static_cast<float>(res.dt);
    packed[1] = static_cast<float>(res.t1);
    packed[2] = static_cast<float>(numFrames);
    for (int i = 0; i < numFrames; ++i) {
        int base = 3 + i * 12;
        const auto& fr = res.frames[i];
        packed[base] = static_cast<float>(fr.time);
        packed[base + 1] = static_cast<float>(fr.nFormants);
        for (int k = 0; k < 5; ++k) {
            packed[base + 2 + k] = static_cast<float>(fr.frequency[k]);
            packed[base + 7 + k] = static_cast<float>(fr.bandwidth[k]);
        }
    }
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToIntensity(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble minPitchHz, jdouble timeStep, jboolean subtractMean
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toIntensity(samples, n, sampleRate, minPitchHz, timeStep, subtractMean == JNI_TRUE);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    int count = static_cast<int>(res.db.size());
    std::vector<float> packed(3 + count);
    packed[0] = static_cast<float>(res.dt);
    packed[1] = static_cast<float>(res.t1);
    packed[2] = static_cast<float>(count);
    for (int i = 0; i < count; ++i) packed[3 + i] = static_cast<float>(res.db[i]);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToHarmonicity(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble timeStep, jdouble minPitchHz, jdouble silenceThreshold, jdouble periodsPerWindow
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toHarmonicityAc(samples, n, sampleRate, timeStep, minPitchHz, silenceThreshold, periodsPerWindow);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    int count = static_cast<int>(res.hnrDb.size());
    std::vector<float> packed(3 + count);
    packed[0] = static_cast<float>(res.dt);
    packed[1] = static_cast<float>(res.t1);
    packed[2] = static_cast<float>(count);
    for (int i = 0; i < count; ++i) packed[3 + i] = static_cast<float>(res.hnrDb[i]);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToSpectrogram(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble windowLengthSec, jdouble maxFreqHz, jdouble timeStep,
    jdouble freqStepHz, jint windowType, jboolean preEmphasis
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toSpectrogram(
        samples, n, sampleRate, windowLengthSec, maxFreqHz, timeStep, freqStepHz, windowType, preEmphasis == JNI_TRUE
    );
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    // Pack: [numFrames, numBins, dt, t1, df, maxFreqHz, data...]
    std::vector<float> packed(6 + res.dbValues.size());
    packed[0] = static_cast<float>(res.numFrames);
    packed[1] = static_cast<float>(res.numBins);
    packed[2] = static_cast<float>(res.dt);
    packed[3] = static_cast<float>(res.t1);
    packed[4] = static_cast<float>(res.df);
    packed[5] = static_cast<float>(res.maxFreqHz);
    std::copy(res.dbValues.begin(), res.dbValues.end(), packed.begin() + 6);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToSpectrum(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble maxFreqHz, jint maxBins
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toSpectrum(samples, n, sampleRate, maxFreqHz, maxBins);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    std::vector<float> packed(2 + res.dbValues.size());
    packed[0] = static_cast<float>(res.df);
    packed[1] = static_cast<float>(res.maxFreqHz);
    std::copy(res.dbValues.begin(), res.dbValues.end(), packed.begin() + 2);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToMfcc(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jint numCoeffs, jdouble windowLengthSec, jdouble timeStep
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto res = praat_dsp::toMfcc(samples, n, sampleRate, numCoeffs, windowLengthSec, timeStep);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    std::vector<float> packed(4 + res.coeffs.size());
    packed[0] = static_cast<float>(res.numFrames);
    packed[1] = static_cast<float>(res.numCoeffs);
    packed[2] = static_cast<float>(res.dt);
    packed[3] = static_cast<float>(res.t1);
    std::copy(res.coeffs.begin(), res.coeffs.end(), packed.begin() + 4);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeToPointProcess(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble pitchFloor, jdouble pitchCeiling
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto pitch = praat_dsp::toPitch(samples, n, sampleRate, 0.01, pitchFloor, pitchCeiling, 0.03, 0.45, 0.01, 0.35, 0.14, false);
    auto pulses = praat_dsp::toPointProcess(samples, n, sampleRate, pitch);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    std::vector<float> outVec(pulses.size());
    for (size_t i = 0; i < pulses.size(); ++i) outVec[i] = static_cast<float>(pulses[i]);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outVec.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outVec.size()), outVec.data());
    return out;
}

JNIEXPORT jstring JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeVoiceReport(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble pitchFloor, jdouble pitchCeiling
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto rep = praat_dsp::computeVoiceReport(samples, n, sampleRate, pitchFloor, pitchCeiling);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);
    return env->NewStringUTF(rep.formattedReport.c_str());
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeSynthesizeFormula(
    JNIEnv* env, jobject /*thiz*/,
    jstring formulaStr, jdouble durationSec, jdouble sampleRate
) {
    std::string formula = jstringToStd(env, formulaStr);
    std::string err;
    auto samples = praat_dsp::synthesizeFormula(formula, durationSec, sampleRate, err);
    if (!err.empty() || samples.empty()) {
        return env->NewFloatArray(0);
    }
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(samples.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(samples.size()), samples.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeSynthesizeVowel(
    JNIEnv* env, jobject /*thiz*/,
    jdouble f0Hz, jdouble f1Hz, jdouble f2Hz, jdouble f3Hz, jdouble f4Hz,
    jdouble durationSec, jdouble sampleRate
) {
    auto samples = praat_dsp::synthesizeVowel(f0Hz, f1Hz, f2Hz, f3Hz, f4Hz, durationSec, sampleRate);
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(samples.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(samples.size()), samples.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeFilterPassHannBand(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble fromFreqHz, jdouble toFreqHz, jdouble smoothingHz
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto outVec = praat_dsp::filterPassHannBand(samples, n, sampleRate, fromFreqHz, toFreqHz, smoothingHz);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outVec.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outVec.size()), outVec.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativePsolaShift(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble pitchFactor, jdouble durationFactor,
    jdouble pitchFloor, jdouble pitchCeiling
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto outVec = praat_dsp::psolaShift(samples, n, sampleRate, pitchFactor, durationFactor, pitchFloor, pitchCeiling);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outVec.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outVec.size()), outVec.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeResample(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble srcRate, jdouble dstRate
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto outVec = praat_dsp::resampleAudio(samples, n, srcRate, dstRate);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(outVec.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(outVec.size()), outVec.data());
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_example_praat_engine_NativePraatBridge_nativeAnalyzeLiveFrame(
    JNIEnv* env, jobject /*thiz*/,
    jfloatArray samplesArr, jdouble sampleRate,
    jdouble maxFreqHz, jint spectrumBins
) {
    jsize n = env->GetArrayLength(samplesArr);
    jfloat* samples = env->GetFloatArrayElements(samplesArr, nullptr);
    auto tel = praat_dsp::analyzeLiveFrame(samples, n, sampleRate, maxFreqHz, spectrumBins);
    env->ReleaseFloatArrayElements(samplesArr, samples, JNI_ABORT);

    // Pack: [f0Hz, rmsDb, f1Hz, f2Hz, f3Hz, peakAbs, spectrumBins...]
    std::vector<float> packed(6 + tel.spectrumDb.size());
    packed[0] = tel.f0Hz;
    packed[1] = tel.rmsDb;
    packed[2] = tel.f1Hz;
    packed[3] = tel.f2Hz;
    packed[4] = tel.f3Hz;
    packed[5] = tel.peakAbs;
    std::copy(tel.spectrumDb.begin(), tel.spectrumDb.end(), packed.begin() + 6);

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(packed.size()));
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(packed.size()), packed.data());
    return out;
}

} // extern "C"
