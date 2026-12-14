#include "praat_dsp.h"

#include <algorithm>
#include <cctype>
#include <cmath>
#include <complex>
#include <iomanip>
#include <numeric>
#include <random>
#include <sstream>

namespace praat_dsp {

constexpr double kPi = 3.14159265358979323846;

static int nextPowerOfTwo(int n) {
    int p = 1;
    while (p < n) p <<= 1;
    return p;
}

void computeFft(std::vector<double>& real, std::vector<double>& imag, bool inverse) {
    const int n = static_cast<int>(real.size());
    if (n <= 1) return;

    int j = 0;
    for (int i = 1; i < n; ++i) {
        int bit = n >> 1;
        for (; j & bit; bit >>= 1) {
            j ^= bit;
        }
        j ^= bit;
        if (i < j) {
            std::swap(real[i], real[j]);
            std::swap(imag[i], imag[j]);
        }
    }

    const double sign = inverse ? 1.0 : -1.0;
    for (int len = 2; len <= n; len <<= 1) {
        double angle = sign * 2.0 * kPi / static_cast<double>(len);
        double wlenRe = std::cos(angle);
        double wlenIm = std::sin(angle);
        for (int i = 0; i < n; i += len) {
            double wRe = 1.0;
            double wIm = 0.0;
            for (int k = 0; k < len / 2; ++k) {
                double uRe = real[i + k];
                double uIm = imag[i + k];
                double vRe = real[i + k + len / 2] * wRe - imag[i + k + len / 2] * wIm;
                double vIm = real[i + k + len / 2] * wIm + imag[i + k + len / 2] * wRe;
                real[i + k] = uRe + vRe;
                imag[i + k] = uIm + vIm;
                real[i + k + len / 2] = uRe - vRe;
                imag[i + k + len / 2] = uIm - vIm;
                double nextWRe = wRe * wlenRe - wIm * wlenIm;
                wIm = wRe * wlenIm + wIm * wlenRe;
                wRe = nextWRe;
            }
        }
    }

    if (inverse) {
        for (int i = 0; i < n; ++i) {
            real[i] /= static_cast<double>(n);
            imag[i] /= static_cast<double>(n);
        }
    }
}

static double praatGaussianWindow(int i, int n) {
    // Praat Gaussian window: (exp(-12 * t^2) - exp(-12)) / (1 - exp(-12)) for t in [-0.5, 0.5]
    double t = (static_cast<double>(i) + 0.5) / static_cast<double>(n) - 0.5;
    static const double edge = std::exp(-12.0);
    return (std::exp(-48.0 * t * t) - edge) / (1.0 - edge);
}

static double hannWindow(int i, int n) {
    if (n <= 1) return 1.0;
    return 0.5 * (1.0 - std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(n - 1)));
}

static double hammingWindow(int i, int n) {
    if (n <= 1) return 1.0;
    return 0.54 - 0.46 * std::cos(2.0 * kPi * static_cast<double>(i) / static_cast<double>(n - 1));
}

// ============================================================================
// Boersma (1993) Autocorrelation & Cross-Correlation Pitch Analysis
// ============================================================================
PitchResult toPitch(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, double pitchFloor, double pitchCeiling,
    double silenceThreshold, double voicingThreshold,
    double octaveCost, double octaveJumpCost, double voicedUnvoicedCost,
    bool crossCorrelation
) {
    PitchResult result;
    if (numSamples < 32 || sampleRate <= 0.0) {
        result.dt = 0.01;
        result.t1 = 0.0;
        result.ceilingHz = pitchCeiling;
        return result;
    }

    if (pitchFloor < 20.0) pitchFloor = 20.0;
    if (pitchCeiling > sampleRate * 0.49) pitchCeiling = sampleRate * 0.49;
    if (pitchCeiling <= pitchFloor) pitchCeiling = pitchFloor + 50.0;

    double dt = timeStep > 0.0 ? timeStep : (0.75 / pitchFloor);
    double periodsPerWindow = crossCorrelation ? 1.0 : 3.0;
    double windowDuration = periodsPerWindow / pitchFloor;
    int halfWindowSamples = std::max(8, static_cast<int>(std::round(0.5 * windowDuration * sampleRate)));
    int windowSamples = 2 * halfWindowSamples;

    double duration = static_cast<double>(numSamples) / sampleRate;
    int numFrames = static_cast<int>(std::floor((duration - windowDuration) / dt)) + 1;
    if (numFrames < 1) {
        numFrames = 1;
        windowSamples = std::min(numSamples, windowSamples);
    }

    double t1 = 0.5 * (duration - (numFrames - 1) * dt);
    result.dt = dt;
    result.t1 = t1;
    result.ceilingHz = pitchCeiling;
    result.f0.assign(numFrames, 0.0);
    result.strength.assign(numFrames, 0.0);

    // Global peak amplitude for silence threshold
    double globalPeak = 1e-12;
    double globalMean = 0.0;
    for (int i = 0; i < numSamples; ++i) {
        globalMean += samples[i];
    }
    globalMean /= static_cast<double>(numSamples);
    for (int i = 0; i < numSamples; ++i) {
        double v = std::abs(static_cast<double>(samples[i]) - globalMean);
        if (v > globalPeak) globalPeak = v;
    }

    int minLag = std::max(2, static_cast<int>(std::floor(sampleRate / pitchCeiling)));
    int maxLag = std::min(windowSamples - 2, static_cast<int>(std::ceil(sampleRate / pitchFloor)));
    if (maxLag <= minLag) return result;

    // Precompute Gaussian window and its normalized autocorrelation rw(tau)
    std::vector<double> win(windowSamples);
    for (int i = 0; i < windowSamples; ++i) {
        win[i] = crossCorrelation ? 1.0 : praatGaussianWindow(i, windowSamples);
    }

    int fftSize = nextPowerOfTwo(windowSamples * 2);
    std::vector<double> rw(maxLag + 2, 1.0);
    if (!crossCorrelation) {
        std::vector<double> wRe(fftSize, 0.0), wIm(fftSize, 0.0);
        for (int i = 0; i < windowSamples; ++i) wRe[i] = win[i];
        computeFft(wRe, wIm, false);
        for (int i = 0; i < fftSize; ++i) {
            wRe[i] = wRe[i] * wRe[i] + wIm[i] * wIm[i];
            wIm[i] = 0.0;
        }
        computeFft(wRe, wIm, true);
        double rw0 = std::max(1e-12, wRe[0]);
        for (int lag = 1; lag <= maxLag + 1; ++lag) {
            rw[lag] = std::max(1e-6, wRe[lag] / rw0);
        }
    }

    struct Candidate {
        double freq;
        double strength;
    };
    const int maxCands = 15;
    std::vector<std::vector<Candidate>> frameCandidates(numFrames);

    std::vector<double> sRe(fftSize, 0.0), sIm(fftSize, 0.0);
    std::vector<double> ac(maxLag + 2, 0.0);

    for (int frame = 0; frame < numFrames; ++frame) {
        double tCenter = t1 + frame * dt;
        int centerIdx = static_cast<int>(std::round(tCenter * sampleRate));
        int startIdx = centerIdx - windowSamples / 2;

        // Compute local mean and peak
        double localMean = 0.0;
        int validCount = 0;
        for (int i = 0; i < windowSamples; ++i) {
            int idx = startIdx + i;
            if (idx >= 0 && idx < numSamples) {
                localMean += samples[idx];
                ++validCount;
            }
        }
        if (validCount > 0) localMean /= static_cast<double>(validCount);

        double localPeak = 0.0;
        for (int i = 0; i < windowSamples; ++i) {
            int idx = startIdx + i;
            double v = (idx >= 0 && idx < numSamples) ? (samples[idx] - localMean) : 0.0;
            if (std::abs(v) > localPeak) localPeak = std::abs(v);
        }

        // Unvoiced candidate always at index 0
        double unvoicedStrength = voicingThreshold + std::max(0.0, 2.0 - (localPeak / globalPeak) / (silenceThreshold / (1.0 + voicingThreshold)));
        std::vector<Candidate> cands;
        cands.push_back({0.0, unvoicedStrength});

        if (localPeak > silenceThreshold * globalPeak * 0.5) {
            if (!crossCorrelation) {
                std::fill(sRe.begin(), sRe.end(), 0.0);
                std::fill(sIm.begin(), sIm.end(), 0.0);
                for (int i = 0; i < windowSamples; ++i) {
                    int idx = startIdx + i;
                    double v = (idx >= 0 && idx < numSamples) ? (samples[idx] - localMean) : 0.0;
                    sRe[i] = v * win[i];
                }
                computeFft(sRe, sIm, false);
                for (int i = 0; i < fftSize; ++i) {
                    sRe[i] = sRe[i] * sRe[i] + sIm[i] * sIm[i];
                    sIm[i] = 0.0;
                }
                computeFft(sRe, sIm, true);
                double r0 = sRe[0];
                if (r0 > 1e-18) {
                    for (int lag = std::max(1, minLag - 1); lag <= maxLag + 1; ++lag) {
                        ac[lag] = (sRe[lag] / r0) / rw[lag];
                    }
                } else {
                    std::fill(ac.begin(), ac.end(), 0.0);
                }
            } else {
                // Direct normalized cross-correlation
                int corrLen = std::max(16, static_cast<int>(std::round(sampleRate / pitchFloor)));
                for (int lag = std::max(1, minLag - 1); lag <= maxLag + 1; ++lag) {
                    double num = 0.0, e1 = 0.0, e2 = 0.0;
                    for (int i = 0; i < corrLen; ++i) {
                        int i1 = startIdx + i;
                        int i2 = i1 + lag;
                        double x1 = (i1 >= 0 && i1 < numSamples) ? (samples[i1] - localMean) : 0.0;
                        double x2 = (i2 >= 0 && i2 < numSamples) ? (samples[i2] - localMean) : 0.0;
                        num += x1 * x2;
                        e1 += x1 * x1;
                        e2 += x2 * x2;
                    }
                    double denom = std::sqrt(e1 * e2);
                    ac[lag] = denom > 1e-18 ? (num / denom) : 0.0;
                }
            }

            // Pick local maxima
            std::vector<Candidate> voicedCands;
            for (int lag = minLag; lag <= maxLag; ++lag) {
                if (ac[lag] > ac[lag - 1] && ac[lag] >= ac[lag + 1] && ac[lag] > 0.3 * voicingThreshold) {
                    double denom = 2.0 * (ac[lag - 1] - 2.0 * ac[lag] + ac[lag + 1]);
                    double delta = std::abs(denom) > 1e-12 ? (ac[lag - 1] - ac[lag + 1]) / denom : 0.0;
                    delta = std::max(-0.5, std::min(0.5, delta));
                    double refinedLag = static_cast<double>(lag) + delta;
                    double freq = sampleRate / refinedLag;
                    double strength = std::min(1.0, std::max(0.0, ac[lag] + 0.25 * (ac[lag + 1] - ac[lag - 1]) * delta));
                    if (freq >= pitchFloor && freq <= pitchCeiling) {
                        double costAdjusted = strength - octaveCost * std::log2(pitchCeiling / freq);
                        voicedCands.push_back({freq, costAdjusted});
                    }
                }
            }
            std::sort(voicedCands.begin(), voicedCands.end(), [](const Candidate& a, const Candidate& b) {
                return a.strength > b.strength;
            });
            for (int k = 0; k < std::min(maxCands - 1, static_cast<int>(voicedCands.size())); ++k) {
                cands.push_back(voicedCands[k]);
            }
        }
        frameCandidates[frame] = std::move(cands);
    }

    // Viterbi path optimization
    std::vector<std::vector<double>> dpCost(numFrames);
    std::vector<std::vector<int>> dpPrev(numFrames);

    for (int f = 0; f < numFrames; ++f) {
        int nc = static_cast<int>(frameCandidates[f].size());
        dpCost[f].assign(nc, -1e18);
        dpPrev[f].assign(nc, 0);
        if (f == 0) {
            for (int c = 0; c < nc; ++c) {
                dpCost[0][c] = frameCandidates[0][c].strength;
            }
        } else {
            int prevNc = static_cast<int>(frameCandidates[f - 1].size());
            double dtScale = 0.01 / std::max(1e-4, dt);
            for (int c = 0; c < nc; ++c) {
                double fCurr = frameCandidates[f][c].freq;
                double sCurr = frameCandidates[f][c].strength;
                for (int p = 0; p < prevNc; ++p) {
                    double fPrev = frameCandidates[f - 1][p].freq;
                    double transCost = 0.0;
                    if (fCurr == 0.0 && fPrev == 0.0) {
                        transCost = 0.0;
                    } else if (fCurr == 0.0 || fPrev == 0.0) {
                        transCost = voicedUnvoicedCost * dtScale;
                    } else {
                        transCost = octaveJumpCost * std::abs(std::log2(fCurr / fPrev)) * dtScale;
                    }
                    double score = dpCost[f - 1][p] - transCost + sCurr;
                    if (score > dpCost[f][c]) {
                        dpCost[f][c] = score;
                        dpPrev[f][c] = p;
                    }
                }
            }
        }
    }

    // Backtrack
    int bestCand = 0;
    double bestScore = -1e18;
    for (int c = 0; c < static_cast<int>(frameCandidates[numFrames - 1].size()); ++c) {
        if (dpCost[numFrames - 1][c] > bestScore) {
            bestScore = dpCost[numFrames - 1][c];
            bestCand = c;
        }
    }
    for (int f = numFrames - 1; f >= 0; --f) {
        result.f0[f] = frameCandidates[f][bestCand].freq;
        result.strength[f] = std::max(0.0, std::min(1.0, frameCandidates[f][bestCand].strength));
        bestCand = dpPrev[f][bestCand];
    }

    return result;
}

// ============================================================================
// Burg LPC + Aberth-Ehrlich Polynomial Root Solver for Formants
// ============================================================================
static std::vector<double> computeBurgLpc(const std::vector<double>& x, int order) {
    int n = static_cast<int>(x.size());
    std::vector<double> a(order + 1, 0.0);
    a[0] = 1.0;
    if (n <= order + 1) return a;

    std::vector<double> b1(n, 0.0), b2(n, 0.0), aa(order + 1, 0.0);
    for (int j = 0; j < n; ++j) {
        b1[j] = x[j];
        b2[j] = x[j];
    }

    for (int m = 1; m <= order; ++m) {
        double num = 0.0, den = 0.0;
        for (int j = 0; j < n - m; ++j) {
            num += b1[j + m] * b2[j];
            den += b1[j + m] * b1[j + m] + b2[j] * b2[j];
        }
        double k = (den > 1e-24) ? (-2.0 * num / den) : 0.0;
        // Clamp reflection coefficient strictly inside unit circle for stability
        k = std::max(-0.9995, std::min(0.9995, k));
        a[m] = k;
        for (int j = 1; j < m; ++j) {
            a[j] = aa[j] + k * aa[m - j];
        }
        if (m < order) {
            for (int j = 1; j <= m; ++j) aa[j] = a[j];
            for (int j = 0; j < n - m - 1; ++j) {
                double fOld = b1[j + m];
                double bOld = b2[j];
                b1[j + m] = fOld + k * bOld;
                b2[j] = bOld + k * fOld;
            }
        }
    }
    return a;
}

static std::vector<std::complex<double>> findPolynomialRoots(const std::vector<double>& a) {
    // Polynomial P(z) = z^p + a[1]*z^(p-1) + ... + a[p]
    int p = static_cast<int>(a.size()) - 1;
    std::vector<std::complex<double>> roots(p);
    if (p <= 0) return roots;

    // Initial guesses on a slightly asymmetric circle inside/near unit disk
    for (int k = 0; k < p; ++k) {
        double angle = 2.0 * kPi * (static_cast<double>(k) + 0.37) / static_cast<double>(p);
        double radius = 0.92 + 0.03 * std::cos(angle);
        roots[k] = std::polar(radius, angle);
    }

    // Aberth-Ehrlich iteration (fast cubic convergence)
    for (int iter = 0; iter < 40; ++iter) {
        double maxStep = 0.0;
        for (int i = 0; i < p; ++i) {
            std::complex<double> z = roots[i];
            std::complex<double> val(1.0, 0.0);
            std::complex<double> dval(0.0, 0.0);
            for (int k = 1; k <= p; ++k) {
                dval = dval * z + val;
                val = val * z + a[k];
            }
            if (std::abs(val) < 1e-13) continue;
            std::complex<double> sumInv(0.0, 0.0);
            for (int j = 0; j < p; ++j) {
                if (i != j) {
                    std::complex<double> diff = z - roots[j];
                    if (std::abs(diff) > 1e-14) {
                        sumInv += 1.0 / diff;
                    }
                }
            }
            std::complex<double> w = val / dval;
            std::complex<double> denom = 1.0 - w * sumInv;
            if (std::abs(denom) > 1e-14) {
                std::complex<double> delta = w / denom;
                roots[i] -= delta;
                maxStep = std::max(maxStep, std::abs(delta));
            }
        }
        if (maxStep < 1e-9) break;
    }
    return roots;
}

FormantResult toFormantBurg(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, int maxNumFormants, double maxFormantHz,
    double windowLengthSec, double preEmphasisFromHz
) {
    FormantResult res;
    if (numSamples < 32 || sampleRate <= 0.0) {
        res.dt = 0.00625;
        res.t1 = 0.0;
        return res;
    }

    maxNumFormants = std::max(1, std::min(5, maxNumFormants));
    double nyquistTarget = std::min(maxFormantHz, sampleRate * 0.48);
    double targetRate = nyquistTarget * 2.0;

    // Resample to 2 * maxFormantHz using sinc/linear-anti-aliased resampling
    std::vector<float> downsampled = resampleAudio(samples, numSamples, sampleRate, targetRate);
    int dsCount = static_cast<int>(downsampled.size());
    if (dsCount < 32) return res;

    // Pre-emphasis
    double alpha = (preEmphasisFromHz > 0.0) ? std::exp(-2.0 * kPi * preEmphasisFromHz / targetRate) : 0.0;
    std::vector<double> pre(dsCount);
    pre[0] = downsampled[0];
    for (int i = 1; i < dsCount; ++i) {
        pre[i] = static_cast<double>(downsampled[i]) - alpha * static_cast<double>(downsampled[i - 1]);
    }

    double dt = timeStep > 0.0 ? timeStep : (0.25 * windowLengthSec);
    double halfWinSec = windowLengthSec; // Praat Gaussian effective window is 2 * windowLengthSec
    int winSamples = std::max(16, static_cast<int>(std::round(2.0 * halfWinSec * targetRate)));
    if (winSamples > dsCount) winSamples = dsCount;

    double duration = static_cast<double>(numSamples) / sampleRate;
    int numFrames = std::max(1, static_cast<int>(std::floor((duration - 2.0 * halfWinSec) / dt)) + 1);
    double t1 = 0.5 * (duration - (numFrames - 1) * dt);

    res.dt = dt;
    res.t1 = t1;
    res.frames.resize(numFrames);

    std::vector<double> win(winSamples);
    for (int i = 0; i < winSamples; ++i) {
        win[i] = praatGaussianWindow(i, winSamples);
    }

    int order = maxNumFormants * 2;
    std::vector<double> frameBuf(winSamples);

    for (int f = 0; f < numFrames; ++f) {
        double t = t1 + f * dt;
        int center = static_cast<int>(std::round(t * targetRate));
        int start = center - winSamples / 2;

        double energy = 0.0;
        for (int i = 0; i < winSamples; ++i) {
            int idx = start + i;
            double v = (idx >= 0 && idx < dsCount) ? pre[idx] : 0.0;
            frameBuf[i] = v * win[i];
            energy += frameBuf[i] * frameBuf[i];
        }

        FormantFrame ff;
        ff.time = t;
        ff.nFormants = 0;
        for (int k = 0; k < 6; ++k) {
            ff.frequency[k] = 0.0;
            ff.bandwidth[k] = 0.0;
        }

        if (energy > 1e-12) {
            std::vector<double> a = computeBurgLpc(frameBuf, order);
            auto roots = findPolynomialRoots(a);

            struct FPair {
                double freq;
                double bw;
            };
            std::vector<FPair> found;
            for (const auto& r : roots) {
                if (r.imag() > 1e-6) {
                    double mag = std::abs(r);
                    if (mag > 0.05 && mag < 1.05) {
                        double freq = std::atan2(r.imag(), r.real()) * targetRate / (2.0 * kPi);
                        double bw = -std::log(std::min(0.9999, mag)) * targetRate / kPi;
                        if (freq > 50.0 && freq < nyquistTarget - 50.0 && bw > 1.0 && bw < 1500.0) {
                            found.push_back({freq, bw});
                        }
                    }
                }
            }
            std::sort(found.begin(), found.end(), [](const FPair& x, const FPair& y) {
                return x.freq < y.freq;
            });
            ff.nFormants = std::min(maxNumFormants, static_cast<int>(found.size()));
            for (int k = 0; k < ff.nFormants; ++k) {
                ff.frequency[k] = found[k].freq;
                ff.bandwidth[k] = found[k].bw;
            }
        }
        res.frames[f] = ff;
    }

    return res;
}

// ============================================================================
// Intensity Contour
// ============================================================================
IntensityResult toIntensity(
    const float* samples, int numSamples, double sampleRate,
    double minPitchHz, double timeStep, bool subtractMean
) {
    IntensityResult res;
    if (numSamples < 16 || sampleRate <= 0.0) return res;

    if (minPitchHz < 20.0) minPitchHz = 100.0;
    double windowDuration = 6.4 / minPitchHz;
    double dt = timeStep > 0.0 ? timeStep : (0.8 / minPitchHz);
    int winSamples = std::max(8, static_cast<int>(std::round(windowDuration * sampleRate)));
    double duration = static_cast<double>(numSamples) / sampleRate;
    int numFrames = std::max(1, static_cast<int>(std::floor((duration - windowDuration) / dt)) + 1);
    double t1 = 0.5 * (duration - (numFrames - 1) * dt);

    res.dt = dt;
    res.t1 = t1;
    res.db.resize(numFrames);

    std::vector<double> win(winSamples);
    double winSum = 0.0;
    for (int i = 0; i < winSamples; ++i) {
        win[i] = praatGaussianWindow(i, winSamples);
        winSum += win[i];
    }

    double globalMean = 0.0;
    if (subtractMean) {
        for (int i = 0; i < numSamples; ++i) globalMean += samples[i];
        globalMean /= static_cast<double>(numSamples);
    }

    constexpr double p0Sq = 4e-10; // (2e-5)^2 Pa^2
    for (int f = 0; f < numFrames; ++f) {
        double t = t1 + f * dt;
        int center = static_cast<int>(std::round(t * sampleRate));
        int start = center - winSamples / 2;
        double meanSq = 0.0;
        for (int i = 0; i < winSamples; ++i) {
            int idx = start + i;
            double v = (idx >= 0 && idx < numSamples) ? (samples[idx] - globalMean) : 0.0;
            meanSq += v * v * win[i];
        }
        meanSq /= std::max(1e-12, winSum);
        res.db[f] = meanSq > 1e-20 ? (10.0 * std::log10(meanSq / p0Sq)) : -200.0;
    }
    return res;
}

// ============================================================================
// Harmonicity (HNR)
// ============================================================================
HarmonicityResult toHarmonicityAc(
    const float* samples, int numSamples, double sampleRate,
    double timeStep, double minPitchHz, double silenceThreshold,
    double periodsPerWindow
) {
    HarmonicityResult res;
    PitchResult pitch = toPitch(
        samples, numSamples, sampleRate,
        timeStep, minPitchHz, 600.0,
        silenceThreshold, 0.1,
        0.01, 0.35, 0.14, false
    );
    res.dt = pitch.dt;
    res.t1 = pitch.t1;
    res.hnrDb.resize(pitch.f0.size());
    for (size_t i = 0; i < pitch.f0.size(); ++i) {
        if (pitch.f0[i] <= 0.0) {
            res.hnrDb[i] = -200.0;
        } else {
            double r = std::max(1e-4, std::min(0.9999, pitch.strength[i]));
            res.hnrDb[i] = 10.0 * std::log10(r / (1.0 - r));
        }
    }
    return res;
}

// ============================================================================
// Spectrogram & Spectrum & MFCC
// ============================================================================
SpectrogramResult toSpectrogram(
    const float* samples, int numSamples, double sampleRate,
    double windowLengthSec, double maxFreqHz, double timeStep,
    double freqStepHz, int windowType, bool preEmphasis
) {
    SpectrogramResult res;
    if (numSamples < 16 || sampleRate <= 0.0) return res;

    double nyquist = sampleRate * 0.5;
    if (maxFreqHz <= 0.0 || maxFreqHz > nyquist) maxFreqHz = nyquist;
    double duration = static_cast<double>(numSamples) / sampleRate;
    if (windowLengthSec <= 0.0) windowLengthSec = 0.005;
    if (timeStep <= 0.0) timeStep = 0.002;
    if (freqStepHz <= 0.0) freqStepHz = 20.0;

    int winSamples = std::max(16, static_cast<int>(std::round(windowLengthSec * sampleRate)));
    int minFftForFreq = static_cast<int>(std::ceil(sampleRate / freqStepHz));
    int fftSize = nextPowerOfTwo(std::max(winSamples, minFftForFreq));
    int numBins = std::min(fftSize / 2, static_cast<int>(std::floor(maxFreqHz * fftSize / sampleRate)) + 1);

    int numFrames = std::max(1, static_cast<int>(std::floor(duration / timeStep)));
    if (numFrames > 2048) {
        timeStep = duration / 2048.0;
        numFrames = 2048;
    }

    res.numFrames = numFrames;
    res.numBins = numBins;
    res.dt = timeStep;
    res.t1 = 0.5 * timeStep;
    res.df = sampleRate / static_cast<double>(fftSize);
    res.maxFreqHz = maxFreqHz;
    res.dbValues.resize(numFrames * numBins);

    std::vector<double> win(winSamples);
    double winNorm = 0.0;
    for (int i = 0; i < winSamples; ++i) {
        if (windowType == 1) win[i] = hannWindow(i, winSamples);
        else if (windowType == 2) win[i] = hammingWindow(i, winSamples);
        else win[i] = praatGaussianWindow(i, winSamples);
        winNorm += win[i] * win[i];
    }
    winNorm = std::max(1e-12, winNorm);

    double preAlpha = preEmphasis ? std::exp(-2.0 * kPi * 50.0 / sampleRate) : 0.0;
    std::vector<double> re(fftSize), im(fftSize);

    for (int f = 0; f < numFrames; ++f) {
        double t = res.t1 + f * timeStep;
        int center = static_cast<int>(std::round(t * sampleRate));
        int start = center - winSamples / 2;

        std::fill(re.begin(), re.end(), 0.0);
        std::fill(im.begin(), im.end(), 0.0);

        for (int i = 0; i < winSamples; ++i) {
            int idx = start + i;
            double v = 0.0;
            if (idx >= 0 && idx < numSamples) {
                v = samples[idx];
                if (preEmphasis && idx > 0) {
                    v -= preAlpha * samples[idx - 1];
                }
            }
            re[i] = v * win[i];
        }

        computeFft(re, im, false);
        for (int b = 0; b < numBins; ++b) {
            double power = (re[b] * re[b] + im[b] * im[b]) / winNorm;
            double db = 10.0 * std::log10(std::max(1e-16, power));
            res.dbValues[f * numBins + b] = static_cast<float>(db);
        }
    }

    return res;
}

SpectrumResult toSpectrum(
    const float* samples, int numSamples, double sampleRate,
    double maxFreqHz, int maxBins
) {
    SpectrumResult res;
    if (numSamples < 8 || sampleRate <= 0.0) return res;
    int targetN = std::min(numSamples, 32768);
    int fftSize = nextPowerOfTwo(targetN);
    std::vector<double> re(fftSize, 0.0), im(fftSize, 0.0);
    for (int i = 0; i < targetN; ++i) {
        re[i] = static_cast<double>(samples[i]) * hannWindow(i, targetN);
    }
    computeFft(re, im, false);

    double nyquist = sampleRate * 0.5;
    if (maxFreqHz <= 0.0 || maxFreqHz > nyquist) maxFreqHz = nyquist;
    int maxFftBin = std::min(fftSize / 2, static_cast<int>(std::floor(maxFreqHz * fftSize / sampleRate)));
    int outBins = std::min(maxBins, std::max(16, maxFftBin));

    res.maxFreqHz = maxFreqHz;
    res.df = maxFreqHz / static_cast<double>(outBins);
    res.dbValues.resize(outBins);

    for (int i = 0; i < outBins; ++i) {
        int bStart = (i * maxFftBin) / outBins;
        int bEnd = std::max(bStart + 1, ((i + 1) * maxFftBin) / outBins);
        double peakPower = 1e-16;
        for (int b = bStart; b < bEnd && b <= maxFftBin; ++b) {
            double p = (re[b] * re[b] + im[b] * im[b]) / static_cast<double>(targetN);
            if (p > peakPower) peakPower = p;
        }
        res.dbValues[i] = static_cast<float>(10.0 * std::log10(peakPower));
    }
    return res;
}

static double hzToMel(double hz) {
    return 2595.0 * std::log10(1.0 + hz / 700.0);
}

static double melToHz(double mel) {
    return 700.0 * (std::pow(10.0, mel / 2595.0) - 1.0);
}

MfccResult toMfcc(
    const float* samples, int numSamples, double sampleRate,
    int numCoeffs, double windowLengthSec, double timeStep
) {
    MfccResult res;
    if (numSamples < 32 || sampleRate <= 0.0) return res;
    numCoeffs = std::max(4, std::min(24, numCoeffs));
    const int numFilters = 26;
    auto spec = toSpectrogram(samples, numSamples, sampleRate, windowLengthSec, sampleRate * 0.5, timeStep, 20.0, 2, true);
    if (spec.numFrames <= 0 || spec.numBins <= 2) return res;

    res.numFrames = spec.numFrames;
    res.numCoeffs = numCoeffs;
    res.dt = spec.dt;
    res.t1 = spec.t1;
    res.coeffs.resize(spec.numFrames * numCoeffs);

    double melLow = hzToMel(50.0);
    double melHigh = hzToMel(sampleRate * 0.48);
    std::vector<double> melPts(numFilters + 2);
    for (int i = 0; i < numFilters + 2; ++i) {
        melPts[i] = melToHz(melLow + (melHigh - melLow) * i / (numFilters + 1));
    }

    std::vector<double> filterEnergies(numFilters);
    for (int f = 0; f < spec.numFrames; ++f) {
        for (int m = 0; m < numFilters; ++m) {
            double fLeft = melPts[m];
            double fCenter = melPts[m + 1];
            double fRight = melPts[m + 2];
            double sum = 1e-12;
            for (int b = 0; b < spec.numBins; ++b) {
                double freq = b * spec.df;
                double w = 0.0;
                if (freq >= fLeft && freq <= fCenter) {
                    w = (freq - fLeft) / std::max(1.0, fCenter - fLeft);
                } else if (freq > fCenter && freq <= fRight) {
                    w = (fRight - freq) / std::max(1.0, fRight - fCenter);
                }
                if (w > 0.0) {
                    double linPower = std::pow(10.0, spec.dbValues[f * spec.numBins + b] / 10.0);
                    sum += w * linPower;
                }
            }
            filterEnergies[m] = std::log(sum);
        }
        // DCT-II
        for (int c = 0; c < numCoeffs; ++c) {
            double acc = 0.0;
            for (int m = 0; m < numFilters; ++m) {
                acc += filterEnergies[m] * std::cos(kPi * c * (m + 0.5) / numFilters);
            }
            res.coeffs[f * numCoeffs + c] = static_cast<float>(acc);
        }
    }
    return res;
}

// ============================================================================
// PointProcess & Clinical Voice Report (Jitter / Shimmer / HNR)
// ============================================================================
std::vector<double> toPointProcess(
    const float* samples, int numSamples, double sampleRate,
    const PitchResult& pitch
) {
    std::vector<double> pulses;
    if (numSamples < 32 || pitch.f0.empty()) return pulses;
    double duration = static_cast<double>(numSamples) / sampleRate;

    double t = 0.0;
    while (t < duration) {
        int fIdx = static_cast<int>(std::round((t - pitch.t1) / pitch.dt));
        if (fIdx < 0) fIdx = 0;
        if (fIdx >= static_cast<int>(pitch.f0.size())) fIdx = static_cast<int>(pitch.f0.size()) - 1;
        double f0 = pitch.f0[fIdx];
        if (f0 <= 0.0) {
            t += pitch.dt;
            continue;
        }
        double period = 1.0 / f0;
        int sStart = std::max(0, static_cast<int>(std::floor((t - 0.5 * period) * sampleRate)));
        int sEnd = std::min(numSamples - 1, static_cast<int>(std::ceil((t + 0.5 * period) * sampleRate)));
        int bestIdx = sStart;
        float bestVal = -1e9f;
        for (int s = sStart; s <= sEnd; ++s) {
            if (samples[s] > bestVal) {
                bestVal = samples[s];
                bestIdx = s;
            }
        }
        double pulseT = static_cast<double>(bestIdx) / sampleRate;
        if (pulses.empty() || (pulseT - pulses.back()) > 0.5 * period) {
            pulses.push_back(pulseT);
        }
        t = pulseT + period;
    }
    return pulses;
}

VoiceReportData computeVoiceReport(
    const float* samples, int numSamples, double sampleRate,
    double pitchFloor, double pitchCeiling
) {
    VoiceReportData rep;
    auto pitch = toPitch(samples, numSamples, sampleRate, 0.01, pitchFloor, pitchCeiling, 0.03, 0.45, 0.01, 0.35, 0.14, false);
    auto pulses = toPointProcess(samples, numSamples, sampleRate, pitch);
    auto harm = toHarmonicityAc(samples, numSamples, sampleRate, 0.01, pitchFloor, 0.1, 4.5);

    std::vector<double> voicedF0;
    int totalFrames = static_cast<int>(pitch.f0.size());
    int unvoicedFrames = 0;
    int voiceBreaks = 0;
    bool inVoiced = false;
    for (double f : pitch.f0) {
        if (f > 0.0) {
            voicedF0.push_back(f);
            inVoiced = true;
        } else {
            ++unvoicedFrames;
            if (inVoiced) {
                ++voiceBreaks;
                inVoiced = false;
            }
        }
    }

    if (!voicedF0.empty()) {
        std::vector<double> sortedF0 = voicedF0;
        std::sort(sortedF0.begin(), sortedF0.end());
        rep.medianPitchHz = sortedF0[sortedF0.size() / 2];
        rep.minPitchHz = sortedF0.front();
        rep.maxPitchHz = sortedF0.back();
        double sum = std::accumulate(voicedF0.begin(), voicedF0.end(), 0.0);
        rep.meanPitchHz = sum / static_cast<double>(voicedF0.size());
        double var = 0.0;
        for (double f : voicedF0) var += (f - rep.meanPitchHz) * (f - rep.meanPitchHz);
        rep.sdPitchHz = voicedF0.size() > 1 ? std::sqrt(var / static_cast<double>(voicedF0.size() - 1)) : 0.0;
    }
    rep.unvoicedFraction = totalFrames > 0 ? static_cast<double>(unvoicedFrames) / totalFrames : 1.0;
    rep.numVoiceBreaks = voiceBreaks;
    rep.degreeVoiceBreaks = rep.unvoicedFraction;

    rep.numPulses = static_cast<int>(pulses.size());

    std::vector<double> periods;
    std::vector<double> amps;
    double maxPeriod = 1.25 / pitchFloor;
    double minPeriod = 0.8 / pitchCeiling;

    for (size_t i = 1; i < pulses.size(); ++i) {
        double dt = pulses[i] - pulses[i - 1];
        if (dt >= minPeriod && dt <= maxPeriod) {
            periods.push_back(dt);
            int s0 = std::max(0, static_cast<int>(std::floor(pulses[i - 1] * sampleRate)));
            int s1 = std::min(numSamples - 1, static_cast<int>(std::ceil(pulses[i] * sampleRate)));
            float mn = 1e9f, mx = -1e9f;
            for (int s = s0; s <= s1; ++s) {
                mn = std::min(mn, samples[s]);
                mx = std::max(mx, samples[s]);
            }
            amps.push_back(std::max(1e-6, static_cast<double>(mx - mn)));
        }
    }

    rep.numPeriods = static_cast<int>(periods.size());
    if (periods.size() >= 3) {
        double meanP = std::accumulate(periods.begin(), periods.end(), 0.0) / periods.size();
        rep.meanPeriodSec = meanP;
        double varP = 0.0;
        for (double p : periods) varP += (p - meanP) * (p - meanP);
        rep.sdPeriodSec = std::sqrt(varP / (periods.size() - 1));

        double diffSum = 0.0;
        for (size_t i = 1; i < periods.size(); ++i) diffSum += std::abs(periods[i] - periods[i - 1]);
        rep.jitterLocalAbs = diffSum / (periods.size() - 1);
        rep.jitterLocal = rep.jitterLocalAbs / meanP;

        double rapSum = 0.0;
        for (size_t i = 1; i + 1 < periods.size(); ++i) {
            double avg3 = (periods[i - 1] + periods[i] + periods[i + 1]) / 3.0;
            rapSum += std::abs(periods[i] - avg3);
        }
        rep.jitterRap = (rapSum / (periods.size() - 2)) / meanP;
        rep.jitterDdp = 3.0 * rep.jitterRap;

        if (periods.size() >= 5) {
            double ppq5Sum = 0.0;
            for (size_t i = 2; i + 2 < periods.size(); ++i) {
                double avg5 = (periods[i - 2] + periods[i - 1] + periods[i] + periods[i + 1] + periods[i + 2]) / 5.0;
                ppq5Sum += std::abs(periods[i] - avg5);
            }
            rep.jitterPpq5 = (ppq5Sum / (periods.size() - 4)) / meanP;
        }
    }

    if (amps.size() >= 3) {
        double meanA = std::accumulate(amps.begin(), amps.end(), 0.0) / amps.size();
        double aDiff = 0.0, dbDiff = 0.0;
        for (size_t i = 1; i < amps.size(); ++i) {
            aDiff += std::abs(amps[i] - amps[i - 1]);
            dbDiff += std::abs(20.0 * std::log10(amps[i] / amps[i - 1]));
        }
        rep.shimmerLocal = (aDiff / (amps.size() - 1)) / meanA;
        rep.shimmerLocalDb = dbDiff / (amps.size() - 1);

        double apq3Sum = 0.0;
        for (size_t i = 1; i + 1 < amps.size(); ++i) {
            double avg3 = (amps[i - 1] + amps[i] + amps[i + 1]) / 3.0;
            apq3Sum += std::abs(amps[i] - avg3);
        }
        rep.shimmerApq3 = (apq3Sum / (amps.size() - 2)) / meanA;
        rep.shimmerDda = 3.0 * rep.shimmerApq3;

        if (amps.size() >= 5) {
            double apq5Sum = 0.0;
            for (size_t i = 2; i + 2 < amps.size(); ++i) {
                double avg5 = (amps[i - 2] + amps[i - 1] + amps[i] + amps[i + 1] + amps[i + 2]) / 5.0;
                apq5Sum += std::abs(amps[i] - avg5);
            }
            rep.shimmerApq5 = (apq5Sum / (amps.size() - 4)) / meanA;
        }
        if (amps.size() >= 11) {
            double apq11Sum = 0.0;
            for (size_t i = 5; i + 5 < amps.size(); ++i) {
                double avg11 = 0.0;
                for (int k = -5; k <= 5; ++k) avg11 += amps[i + k];
                avg11 /= 11.0;
                apq11Sum += std::abs(amps[i] - avg11);
            }
            rep.shimmerApq11 = (apq11Sum / (amps.size() - 10)) / meanA;
        }
    }

    double hnrSum = 0.0;
    int hnrCount = 0;
    double acSum = 0.0;
    for (size_t i = 0; i < harm.hnrDb.size(); ++i) {
        if (harm.hnrDb[i] > -100.0) {
            hnrSum += harm.hnrDb[i];
            acSum += pitch.strength[i];
            ++hnrCount;
        }
    }
    if (hnrCount > 0) {
        rep.meanHnrDb = hnrSum / hnrCount;
        rep.meanAutocorrelation = acSum / hnrCount;
        rep.meanNhr = std::pow(10.0, -rep.meanHnrDb / 10.0);
    }

    std::ostringstream oss;
    oss << std::fixed;
    oss << "-- Voice report --\n";
    oss << "Pitch:\n";
    oss << "   Median pitch: " << std::setprecision(3) << rep.medianPitchHz << " Hz\n";
    oss << "   Mean pitch: " << rep.meanPitchHz << " Hz\n";
    oss << "   Standard deviation: " << rep.sdPitchHz << " Hz\n";
    oss << "   Minimum pitch: " << rep.minPitchHz << " Hz\n";
    oss << "   Maximum pitch: " << rep.maxPitchHz << " Hz\n";
    oss << "Pulses:\n";
    oss << "   Number of pulses: " << rep.numPulses << "\n";
    oss << "   Number of periods: " << rep.numPeriods << "\n";
    oss << "   Mean period: " << std::scientific << std::setprecision(6) << rep.meanPeriodSec << " seconds\n";
    oss << "   Standard deviation of period: " << rep.sdPeriodSec << " seconds\n";
    oss << std::fixed;
    oss << "Voicing:\n";
    oss << "   Fraction of locally unvoiced frames: " << std::setprecision(3) << (rep.unvoicedFraction * 100.0) << "%\n";
    oss << "   Number of voice breaks: " << rep.numVoiceBreaks << "\n";
    oss << "Jitter:\n";
    oss << "   Jitter (local): " << std::setprecision(3) << (rep.jitterLocal * 100.0) << "%\n";
    oss << "   Jitter (local, absolute): " << std::scientific << std::setprecision(6) << rep.jitterLocalAbs << " seconds\n";
    oss << "   Jitter (rap): " << std::fixed << std::setprecision(3) << (rep.jitterRap * 100.0) << "%\n";
    oss << "   Jitter (ppq5): " << (rep.jitterPpq5 * 100.0) << "%\n";
    oss << "   Jitter (ddp): " << (rep.jitterDdp * 100.0) << "%\n";
    oss << "Shimmer:\n";
    oss << "   Shimmer (local): " << (rep.shimmerLocal * 100.0) << "%\n";
    oss << "   Shimmer (local, dB): " << rep.shimmerLocalDb << " dB\n";
    oss << "   Shimmer (apq3): " << (rep.shimmerApq3 * 100.0) << "%\n";
    oss << "   Shimmer (apq5): " << (rep.shimmerApq5 * 100.0) << "%\n";
    oss << "   Shimmer (apq11): " << (rep.shimmerApq11 * 100.0) << "%\n";
    oss << "   Shimmer (dda): " << (rep.shimmerDda * 100.0) << "%\n";
    oss << "Harmonicity of the voiced parts only:\n";
    oss << "   Mean autocorrelation: " << std::setprecision(6) << rep.meanAutocorrelation << "\n";
    oss << "   Mean noise-to-harmonics ratio: " << rep.meanNhr << "\n";
    oss << "   Mean harmonics-to-noise ratio: " << std::setprecision(3) << rep.meanHnrDb << " dB\n";
    rep.formattedReport = oss.str();

    return rep;
}

// ============================================================================
// Math Formula Evaluator (`Create Sound from formula...`)
// ============================================================================
namespace {
class FormulaParser {
public:
    FormulaParser(const std::string& expr, std::mt19937& rng) : s_(expr), pos_(0), rng_(rng) {}

    double parse(double xVal, double colVal, std::string& err) {
        x_ = xVal;
        col_ = colVal;
        pos_ = 0;
        err.clear();
        double v = parseExpr(err);
        skipWs();
        if (err.empty() && pos_ < s_.size()) {
            err = std::string("Unexpected token at position ") + std::to_string(pos_);
        }
        return v;
    }

private:
    const std::string& s_;
    size_t pos_;
    double x_ = 0.0;
    double col_ = 1.0;
    std::mt19937& rng_;

    void skipWs() {
        while (pos_ < s_.size() && std::isspace(static_cast<unsigned char>(s_[pos_]))) ++pos_;
    }

    double parseExpr(std::string& err) {
        double lhs = parseTerm(err);
        while (err.empty()) {
            skipWs();
            if (pos_ < s_.size() && s_[pos_] == '+') {
                ++pos_;
                lhs += parseTerm(err);
            } else if (pos_ < s_.size() && s_[pos_] == '-') {
                ++pos_;
                lhs -= parseTerm(err);
            } else {
                break;
            }
        }
        return lhs;
    }

    double parseTerm(std::string& err) {
        double lhs = parsePower(err);
        while (err.empty()) {
            skipWs();
            if (pos_ < s_.size() && s_[pos_] == '*') {
                ++pos_;
                lhs *= parsePower(err);
            } else if (pos_ < s_.size() && s_[pos_] == '/') {
                ++pos_;
                double rhs = parsePower(err);
                lhs = (std::abs(rhs) > 1e-18) ? (lhs / rhs) : 0.0;
            } else {
                break;
            }
        }
        return lhs;
    }

    double parsePower(std::string& err) {
        double base = parseUnary(err);
        skipWs();
        if (err.empty() && pos_ < s_.size() && s_[pos_] == '^') {
            ++pos_;
            double expVal = parsePower(err);
            return std::pow(base, expVal);
        }
        return base;
    }

    double parseUnary(std::string& err) {
        skipWs();
        if (pos_ < s_.size() && s_[pos_] == '+') {
            ++pos_;
            return parseUnary(err);
        }
        if (pos_ < s_.size() && s_[pos_] == '-') {
            ++pos_;
            return -parseUnary(err);
        }
        return parsePrimary(err);
    }

    double parsePrimary(std::string& err) {
        skipWs();
        if (pos_ >= s_.size()) {
            err = "Unexpected end of formula";
            return 0.0;
        }
        if (s_[pos_] == '(') {
            ++pos_;
            double val = parseExpr(err);
            skipWs();
            if (pos_ < s_.size() && s_[pos_] == ')') ++pos_;
            else if (err.empty()) err = "Missing closing parenthesis";
            return val;
        }
        if (std::isdigit(static_cast<unsigned char>(s_[pos_])) || s_[pos_] == '.') {
            size_t start = pos_;
            while (pos_ < s_.size() && (std::isdigit(static_cast<unsigned char>(s_[pos_])) || s_[pos_] == '.')) ++pos_;
            if (pos_ < s_.size() && (s_[pos_] == 'e' || s_[pos_] == 'E')) {
                ++pos_;
                if (pos_ < s_.size() && (s_[pos_] == '+' || s_[pos_] == '-')) ++pos_;
                while (pos_ < s_.size() && std::isdigit(static_cast<unsigned char>(s_[pos_]))) ++pos_;
            }
            return std::stod(s_.substr(start, pos_ - start));
        }
        if (std::isalpha(static_cast<unsigned char>(s_[pos_])) || s_[pos_] == '_') {
            size_t start = pos_;
            while (pos_ < s_.size() && (std::isalnum(static_cast<unsigned char>(s_[pos_])) || s_[pos_] == '_')) ++pos_;
            std::string ident = s_.substr(start, pos_ - start);
            std::string lower = ident;
            for (auto& ch : lower) ch = static_cast<char>(std::tolower(static_cast<unsigned char>(ch)));

            skipWs();
            if (pos_ < s_.size() && s_[pos_] == '(') {
                ++pos_;
                std::vector<double> args;
                skipWs();
                if (pos_ < s_.size() && s_[pos_] != ')') {
                    args.push_back(parseExpr(err));
                    while (err.empty()) {
                        skipWs();
                        if (pos_ < s_.size() && s_[pos_] == ',') {
                            ++pos_;
                            args.push_back(parseExpr(err));
                        } else break;
                    }
                }
                skipWs();
                if (pos_ < s_.size() && s_[pos_] == ')') ++pos_;
                else if (err.empty()) err = "Missing ')' after function call";

                double a0 = args.empty() ? 0.0 : args[0];
                double a1 = args.size() > 1 ? args[1] : 1.0;
                if (lower == "sin") return std::sin(a0);
                if (lower == "cos") return std::cos(a0);
                if (lower == "tan") return std::tan(a0);
                if (lower == "exp") return std::exp(a0);
                if (lower == "ln" || lower == "log") return a0 > 0.0 ? std::log(a0) : 0.0;
                if (lower == "log10") return a0 > 0.0 ? std::log10(a0) : 0.0;
                if (lower == "sqrt") return a0 >= 0.0 ? std::sqrt(a0) : 0.0;
                if (lower == "abs") return std::abs(a0);
                if (lower == "tanh") return std::tanh(a0);
                if (lower == "randomgauss") {
                    std::normal_distribution<double> dist(a0, std::abs(a1));
                    return dist(rng_);
                }
                if (lower == "randomuniform") {
                    std::uniform_real_distribution<double> dist(a0, a1);
                    return dist(rng_);
                }
                err = "Unknown function: " + ident;
                return 0.0;
            }
            if (lower == "x" || lower == "t") return x_;
            if (lower == "col") return col_;
            if (lower == "pi") return kPi;
            if (lower == "e") return std::exp(1.0);
            err = "Unknown symbol: " + ident;
            return 0.0;
        }
        err = std::string("Unexpected character: ") + s_[pos_];
        return 0.0;
    }
};
} // namespace

std::vector<float> synthesizeFormula(
    const std::string& formula, double durationSec, double sampleRate, std::string& errorOut
) {
    int n = std::max(1, static_cast<int>(std::round(durationSec * sampleRate)));
    std::vector<float> out(n, 0.0f);
    std::mt19937 rng(42);
    FormulaParser parser(formula, rng);

    for (int i = 0; i < n; ++i) {
        double x = (static_cast<double>(i) + 0.5) / sampleRate;
        double v = parser.parse(x, static_cast<double>(i + 1), errorOut);
        if (!errorOut.empty()) return {};
        if (!std::isfinite(v)) v = 0.0;
        out[i] = static_cast<float>(std::max(-1.0, std::min(1.0, v)));
    }
    return out;
}

// ============================================================================
// Cascade Formant Vowel Synthesizer (Rosenberg Glottal Source + 4 Resonators)
// ============================================================================
std::vector<float> synthesizeVowel(
    double f0Hz, double f1Hz, double f2Hz, double f3Hz, double f4Hz,
    double durationSec, double sampleRate
) {
    int n = std::max(1, static_cast<int>(std::round(durationSec * sampleRate)));
    std::vector<float> out(n, 0.0f);

    double phase = 0.0;
    double prevGlottal = 0.0;
    struct Resonator {
        double y1 = 0.0, y2 = 0.0;
        double a1 = 0.0, a2 = 0.0, g = 1.0;
        void init(double freq, double bw, double fs) {
            double r = std::exp(-kPi * bw / fs);
            double theta = 2.0 * kPi * freq / fs;
            a1 = -2.0 * r * std::cos(theta);
            a2 = r * r;
            g = 1.0 + a1 + a2;
        }
        double process(double x) {
            double y = g * x - a1 * y1 - a2 * y2;
            y2 = y1;
            y1 = y;
            return y;
        }
    };

    Resonator r1, r2, r3, r4;
    r1.init(f1Hz, 65.0, sampleRate);
    r2.init(f2Hz, 95.0, sampleRate);
    r3.init(f3Hz, 130.0, sampleRate);
    r4.init(f4Hz, 180.0, sampleRate);

    double maxAbs = 1e-6;
    for (int i = 0; i < n; ++i) {
        double t = static_cast<double>(i) / sampleRate;
        double f0 = f0Hz * (1.0 - 0.08 * (t / std::max(0.05, durationSec)));
        phase += f0 / sampleRate;
        if (phase >= 1.0) phase -= 1.0;

        // Rosenberg glottal pulse (open quotient 0.65)
        double glot = 0.0;
        if (phase < 0.45) {
            glot = 0.5 * (1.0 - std::cos(kPi * phase / 0.45));
        } else if (phase < 0.65) {
            glot = std::cos(0.5 * kPi * (phase - 0.45) / 0.20);
        }
        double deriv = glot - prevGlottal;
        prevGlottal = glot;

        double y = r4.process(r3.process(r2.process(r1.process(deriv))));
        // Smooth 20ms fade-in/fade-out
        double env = 1.0;
        double fade = 0.02;
        if (t < fade) env = t / fade;
        else if (durationSec - t < fade) env = (durationSec - t) / fade;
        y *= std::max(0.0, env);
        out[i] = static_cast<float>(y);
        maxAbs = std::max(maxAbs, std::abs(y));
    }

    float scale = 0.75f / static_cast<float>(maxAbs);
    for (int i = 0; i < n; ++i) out[i] *= scale;
    return out;
}

// ============================================================================
// Hann Band-Pass Filter (`Filter (pass Hann band)...`)
// ============================================================================
std::vector<float> filterPassHannBand(
    const float* samples, int numSamples, double sampleRate,
    double fromFreqHz, double toFreqHz, double smoothingHz
) {
    if (numSamples < 8) return {};
    int fftSize = nextPowerOfTwo(numSamples);
    std::vector<double> re(fftSize, 0.0), im(fftSize, 0.0);
    for (int i = 0; i < numSamples; ++i) re[i] = samples[i];
    computeFft(re, im, false);

    double df = sampleRate / static_cast<double>(fftSize);
    for (int k = 0; k <= fftSize / 2; ++k) {
        double f = k * df;
        double g = 1.0;
        if (fromFreqHz > 0.0) {
            if (f <= fromFreqHz - smoothingHz) g *= 0.0;
            else if (f < fromFreqHz + smoothingHz && smoothingHz > 0.0) {
                double u = (f - (fromFreqHz - smoothingHz)) / (2.0 * smoothingHz);
                g *= 0.5 * (1.0 - std::cos(kPi * u));
            }
        }
        if (toFreqHz > 0.0 && toFreqHz < sampleRate * 0.5) {
            if (f >= toFreqHz + smoothingHz) g *= 0.0;
            else if (f > toFreqHz - smoothingHz && smoothingHz > 0.0) {
                double u = ((toFreqHz + smoothingHz) - f) / (2.0 * smoothingHz);
                g *= 0.5 * (1.0 - std::cos(kPi * u));
            }
        }
        re[k] *= g;
        im[k] *= g;
        if (k > 0 && k < fftSize / 2) {
            re[fftSize - k] *= g;
            im[fftSize - k] *= g;
        }
    }
    computeFft(re, im, true);
    std::vector<float> out(numSamples);
    for (int i = 0; i < numSamples; ++i) out[i] = static_cast<float>(re[i]);
    return out;
}

// ============================================================================
// PSOLA Pitch & Duration Manipulation (`Lengthen (overlap-add)` / `Shift pitch`)
// ============================================================================
std::vector<float> psolaShift(
    const float* samples, int numSamples, double sampleRate,
    double pitchFactor, double durationFactor,
    double pitchFloor, double pitchCeiling
) {
    if (numSamples < 64) return {};
    pitchFactor = std::max(0.4, std::min(2.5, pitchFactor));
    durationFactor = std::max(0.3, std::min(3.0, durationFactor));

    auto pitch = toPitch(samples, numSamples, sampleRate, 0.01, pitchFloor, pitchCeiling, 0.03, 0.45, 0.01, 0.35, 0.14, false);
    auto pulses = toPointProcess(samples, numSamples, sampleRate, pitch);
    if (pulses.size() < 4) {
        return resampleAudio(samples, numSamples, sampleRate, sampleRate / durationFactor);
    }

    int outLen = std::max(64, static_cast<int>(std::round(numSamples * durationFactor)));
    std::vector<double> out(outLen, 0.0);
    std::vector<double> norm(outLen, 0.0);

    double tOut = pulses.front() * durationFactor;
    double durationOut = static_cast<double>(outLen) / sampleRate;

    while (tOut < durationOut) {
        double tIn = tOut / durationFactor;
        // Find nearest analysis pulse
        auto it = std::lower_bound(pulses.begin(), pulses.end(), tIn);
        size_t pIdx = (it == pulses.end()) ? (pulses.size() - 1) : static_cast<size_t>(it - pulses.begin());
        if (pIdx > 0 && std::abs(pulses[pIdx - 1] - tIn) < std::abs(pulses[pIdx] - tIn)) --pIdx;

        double localPeriod = 0.008;
        if (pIdx > 0 && pIdx + 1 < pulses.size()) {
            double d = 0.5 * (pulses[pIdx + 1] - pulses[pIdx - 1]);
            if (d >= 1.0 / pitchCeiling && d <= 1.0 / pitchFloor) localPeriod = d;
        }

        int halfWin = std::max(16, static_cast<int>(std::round(localPeriod * sampleRate)));
        int inCenter = static_cast<int>(std::round(pulses[pIdx] * sampleRate));
        int outCenter = static_cast<int>(std::round(tOut * sampleRate));

        for (int k = -halfWin; k <= halfWin; ++k) {
            int iIn = inCenter + k;
            int iOut = outCenter + k;
            if (iIn >= 0 && iIn < numSamples && iOut >= 0 && iOut < outLen) {
                double w = 0.5 * (1.0 + std::cos(kPi * k / static_cast<double>(halfWin)));
                out[iOut] += samples[iIn] * w;
                norm[iOut] += w;
            }
        }
        tOut += localPeriod / pitchFactor;
    }

    std::vector<float> result(outLen);
    for (int i = 0; i < outLen; ++i) {
        result[i] = norm[i] > 1e-6 ? static_cast<float>(out[i] / norm[i]) : 0.0f;
    }
    return result;
}

std::vector<float> resampleAudio(
    const float* samples, int numSamples, double srcRate, double dstRate
) {
    if (numSamples < 2 || srcRate <= 0.0 || dstRate <= 0.0) return {};
    if (std::abs(srcRate - dstRate) < 1.0) {
        return std::vector<float>(samples, samples + numSamples);
    }
    double ratio = srcRate / dstRate;
    int outLen = std::max(2, static_cast<int>(std::round(numSamples / ratio)));
    std::vector<float> out(outLen);
    for (int i = 0; i < outLen; ++i) {
        double srcPos = i * ratio;
        int idx0 = static_cast<int>(std::floor(srcPos));
        double frac = srcPos - idx0;
        int idx1 = std::min(numSamples - 1, idx0 + 1);
        idx0 = std::max(0, std::min(numSamples - 1, idx0));
        out[i] = static_cast<float>((1.0 - frac) * samples[idx0] + frac * samples[idx1]);
    }
    return out;
}

// ============================================================================
// Live Microphone Telemetry Analyzer (~30fps frame extraction)
// ============================================================================
LiveTelemetry analyzeLiveFrame(
    const float* samples, int numSamples, double sampleRate,
    double maxFreqHz, int spectrumBins
) {
    LiveTelemetry tel;
    if (numSamples < 256 || sampleRate <= 0.0) return tel;

    double sumSq = 0.0;
    float peak = 0.0f;
    for (int i = 0; i < numSamples; ++i) {
        float v = samples[i];
        sumSq += v * v;
        peak = std::max(peak, std::abs(v));
    }
    double rms = std::sqrt(sumSq / numSamples);
    tel.rmsDb = static_cast<float>(20.0 * std::log10(std::max(1e-5, rms)));
    tel.peakAbs = peak;

    auto spec = toSpectrum(samples, numSamples, sampleRate, maxFreqHz, spectrumBins);
    tel.spectrumDb = std::move(spec.dbValues);

    if (tel.rmsDb > -52.0f) {
        auto pitch = toPitch(samples, numSamples, sampleRate, 0.02, 75.0, 600.0, 0.03, 0.42, 0.01, 0.35, 0.14, false);
        for (double f : pitch.f0) {
            if (f > 0.0) {
                tel.f0Hz = static_cast<float>(f);
                break;
            }
        }
        auto form = toFormantBurg(samples, numSamples, sampleRate, 0.02, 4, 5500.0, 0.025, 50.0);
        if (!form.frames.empty()) {
            const auto& ff = form.frames[form.frames.size() / 2];
            if (ff.nFormants >= 1) tel.f1Hz = static_cast<float>(ff.frequency[0]);
            if (ff.nFormants >= 2) tel.f2Hz = static_cast<float>(ff.frequency[1]);
            if (ff.nFormants >= 3) tel.f3Hz = static_cast<float>(ff.frequency[2]);
        }
    }
    return tel;
}

} // namespace praat_dsp
