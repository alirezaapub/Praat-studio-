#pragma once

#include <string>
#include <vector>

namespace praat_dsp {

struct PitchResult {
    double dt;
    double t1;
    double ceilingHz;
    std::vector<double> f0;        // 0.0 = unvoiced
    std::vector<double> strength;  // [0..1]
};

struct FormantFrame {
    double time;
    int nFormants;
    double frequency[6];
    double bandwidth[6];
};

struct FormantResult {
    double dt;
    double t1;
    std::vector<FormantFrame> frames;
};

struct IntensityResult {
    double dt;
    double t1;
    std::vector<double> db;
};

struct HarmonicityResult {
    double dt;
    double t1;
    std::vector<double> hnrDb; // -200.0 for unvoiced/silent
};

struct SpectrogramResult {
    int numFrames;
    int numBins;
    double dt;
    double t1;
    double df;
    double maxFreqHz;
    std::vector<float> dbValues; // row-major [frame * numBins + bin], normalized or raw dB
};

struct SpectrumResult {
    double df;
    double maxFreqHz;
    std::vector<float> dbValues;
};

struct MfccResult {
    int numFrames;
    int numCoeffs;
    double dt;
    double t1;
    std::vector<float> coeffs; // [frame * numCoeffs + c]
};

struct VoiceReportData {
    double medianPitchHz = 0.0;
    double meanPitchHz = 0.0;
    double sdPitchHz = 0.0;
    double minPitchHz = 0.0;
    double maxPitchHz = 0.0;
    int numPulses = 0;
    int numPeriods = 0;
    double meanPeriodSec = 0.0;
    double sdPeriodSec = 0.0;
    double unvoicedFraction = 0.0;
    int numVoiceBreaks = 0;
    double degreeVoiceBreaks = 0.0;
    double jitterLocal = 0.0;
    double jitterLocalAbs = 0.0;
    double jitterRap = 0.0;
    double jitterPpq5 = 0.0;
    double jitterDdp = 0.0;
    double shimmerLocal = 0.0;
    double shimmerLocalDb = 0.0;
    double shimmerApq3 = 0.0;
    double shimmerApq5 = 0.0;
    double shimmerApq11 = 0.0;
    double shimmerDda = 0.0;
    double meanAutocorrelation = 0.0;
    double meanNhr = 0.0;
    double meanHnrDb = 0.0;
    std::string formattedReport;
};

struct LiveTelemetry {
    float f0Hz = 0.0f;
    float rmsDb = -100.0f;
    float f1Hz = 0.0f;
    float f2Hz = 0.0f;
    float f3Hz = 0.0f;
    float peakAbs = 0.0f;
    std::vector<float> spectrumDb; // 0..maxFreqHz bins
};

void computeFft(std::vector<double>& real, std::vector<double>& imag, bool inverse);

PitchResult toPitch(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, double pitchFloor, double pitchCeiling,
    double silenceThreshold, double voicingThreshold,
    double octaveCost, double octaveJumpCost, double voicedUnvoicedCost,
    bool crossCorrelation
);

FormantResult toFormantBurg(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, int maxNumFormants, double maxFormantHz,
    double windowLengthSec, double preEmphasisFromHz
);

IntensityResult toIntensity(
    const float* samples, int numSamples, double sampleRate,
    double minPitchHz, double timeStep, bool subtractMean
);

HarmonicityResult toHarmonicityAc(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, double minPitchHz, double silenceThreshold,
    double periodsPerWindow
);

SpectrogramResult toSpectrogram(
    const float* samples, int numSamples, double sampleRate,
    double windowLengthSec, double maxFreqHz, double timeStep,
    double freqStepHz, int windowType, bool preEmphasis
);

SpectrumResult toSpectrum(
    const float* samples, int numSamples, double sampleRate,
    double maxFreqHz, int maxBins
);

MfccResult toMfcc(
    const float* samples, int numSamples, double sampleRate,
    int numCoeffs, double windowLengthSec, double timeStep
);

std::vector<double> toPointProcess(
    const float* samples, int numSamples, double sampleRate,
    const PitchResult& pitch
);

VoiceReportData computeVoiceReport(
    const float* samples, int numSamples, double sampleRate,
    double pitchFloor, double pitchCeiling
);

std::vector<float> synthesizeFormula(
    const std::string& formula, double durationSec, double sampleRate, std::string& errorOut
);

std::vector<float> synthesizeVowel(
    double f0Hz, double f1Hz, double f2Hz, double f3Hz, double f4Hz,
    double durationSec, double sampleRate
);

std::vector<float> filterPassHannBand(
    const float* samples, int numSamples, double sampleRate,
    double fromFreqHz, double toFreqHz, double smoothingHz
);

std::vector<float> psolaShift(
    const float* samples, int numSamples, double sampleRate,
    double pitchFactor, double durationFactor,
    double pitchFloor, double pitchCeiling
);

std::vector<float> resampleAudio(
    const float* samples, int numSamples, double srcRate, double dstRate
);

LiveTelemetry analyzeLiveFrame(
    const float* samples, int numSamples, double sampleRate,
    double maxFreqHz, int spectrumBins
);

} // namespace praat_dsp
