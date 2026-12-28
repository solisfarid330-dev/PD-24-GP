#include <jni.h>
#include <limits>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <vector>

namespace {
constexpr const char* kTag = "PD24Audio";
constexpr int kPadCount = 16;
constexpr int kPatternCount = 16;
constexpr int kStepCount = 16;
constexpr int kPatternChainCapacity = 128;
constexpr int kVoiceCount = 32;
constexpr uint64_t kRecordCapacityFrames = 48000ULL * 30ULL;
std::array<float, kRecordCapacityFrames * 2> gRecordRing{};
std::atomic<uint32_t> gRecordWriteIndex{0};
std::atomic<uint32_t> gRecordReadIndex{0};
static_assert(std::atomic<uint32_t>::is_always_lock_free, "Recording indices must be lock-free on every supported ABI");
std::atomic<bool> gRecordingActive{false};
std::atomic<float> gOutputPeak{0.0f};
std::atomic<bool> gRecordingOverflow{false};
std::atomic<int> gRecordingCallbacksInFlight{0};
constexpr float kLimiterThreshold = 0.90f;
constexpr float kLimiterRelease = 0.0015f;

using StepMatrix = std::array<std::array<std::array<std::atomic<bool>, kStepCount>, kPadCount>, kPatternCount>;
StepMatrix gSteps{};
std::atomic<int> gTempoBpm{120};
std::atomic<int> gActivePattern{0};
std::atomic<int> gCurrentStep{0};
std::atomic<bool> gSequencerPlaying{false};
std::atomic<bool> gRestartSequencer{true};
std::atomic<bool> gRetriggerMode{false};
using EffectMatrix = std::array<std::array<std::atomic<int>, kStepCount>, kPatternCount>;
EffectMatrix gEffectSteps{};
struct StepParameterLock { std::atomic<int> mask{0}; std::atomic<float> pitch{0.0f}; std::atomic<float> volume{1.0f}; std::atomic<float> cutoff{20000.0f}; std::atomic<float> resonance{0.707f}; std::atomic<float> trimStart{0.0f}; std::atomic<float> trimLength{1.0f}; };
using ParameterLockMatrix = std::array<std::array<std::array<StepParameterLock, kStepCount>, kPadCount>, kPatternCount>;
ParameterLockMatrix gParameterLocks{};
std::atomic<int> gActiveEffect{16};
std::atomic<int> gPendingEffect{0};
std::atomic<bool> gLiveRecording{false};
std::atomic<int> gQuantizeSteps{1};
std::atomic<int> gSwingPercent{0};
std::array<std::atomic<int>, kPatternChainCapacity> gPatternChain{};
std::atomic<int> gPatternChainLength{0};
std::atomic<int> gPatternChainIndex{0};

struct Sample {
    std::vector<float> data;
    int32_t sampleRate = 48000;
};

struct PadParameters {
    std::atomic<float> pitchRatio{1.0f};
    std::atomic<float> volume{1.0f};
    std::atomic<float> cutoffHz{20000.0f};
    std::atomic<float> resonanceQ{0.707f};
    std::atomic<float> trimStart{0.0f};
    std::atomic<float> trimLength{1.0f};
};

std::array<PadParameters, kPadCount> gPadParameters{};

struct Voice {
    int pad = -1;
    double position = 0.0;
    double startPosition = 0.0;
    double endPosition = 0.0;
    double initialPosition = 0.0;
    bool reverse = false;
    int effect = 16;
    double loopStart = 0.0, loopEnd = 0.0;
    int loopRepeats = 0;
    double secondaryPosition = 0.0;
    bool unison = false;
    uint64_t age = 0;
    bool active = false;
    float filterIc1 = 0.0f;
    float filterIc2 = 0.0f;
    float filterA1 = 1.0f;
    float filterA2 = 0.0f;
    float filterA3 = 0.0f;
    bool pitchLocked = false;
    bool volumeLocked = false;
    bool filterLocked = false;
    float lockedPitchRatio = 1.0f;
    float lockedVolume = 1.0f;
    float lockedFilterA1 = 1.0f;
    float lockedFilterA2 = 0.0f;
    float lockedFilterA3 = 0.0f;
};

class SamplerCallback final : public oboe::AudioStreamDataCallback {
public:
    void loadSamples(const std::array<Sample, kPadCount>& samples, int32_t outputRate) {
        samples_ = samples;
        outputRate_ = outputRate;
        for (auto& voice : voices_) voice = Voice{};
        for (auto& count : pendingTriggers_) count.store(0);
        for (auto& count : observedTriggers_) count = 0;
        for (auto& count : pendingRecordTriggers_) count.store(0);
        for (auto& count : observedRecordTriggers_) count = 0;
        for (auto& count : pendingPitchTriggers_) count.store(0);
        for (auto& count : observedPitchTriggers_) count = 0;
        for (auto& pitch : pendingRecordPitch_) pitch.store(0.0f);
        for (auto& pitch : pendingTriggerPitch_) pitch.store(0.0f);
        for (auto& padCounts : pendingSliceTriggers_) {
            for (auto& count : padCounts) count.store(0);
        }
        for (auto& padCounts : observedSliceTriggers_) padCounts.fill(0);
        for (auto& coefficients : filterCoefficients_) coefficients = FilterCoefficients{};
        nextVoiceAge_ = 0;
        limiterGain_ = 1.0f;
        delayLine_.fill(0.0f);
        delayWriteIndex_ = 0;
        limiterFrameIndex_ = 0;
        peakDequeHead_ = 0;
        peakDequeCount_ = 0;
    }

    void triggerPad(int pad) {
        if (pad >= 0 && pad < kPadCount) {
            pendingTriggers_[static_cast<size_t>(pad)].fetch_add(1, std::memory_order_release);
        }
    }

    void triggerSlice(int pad, int sliceIndex, int sliceCount) {
        if (pad >= 0 && pad < kPadCount && sliceCount > 0 &&
                sliceIndex >= 0 && sliceIndex < sliceCount && sliceCount <= kStepCount) {
            pendingSliceTriggers_[static_cast<size_t>(pad)][static_cast<size_t>(sliceIndex)]
                    .fetch_add(1, std::memory_order_release);
        }
    }
    void recordLivePad(int pad, float pitchSemitones) {
        if (pad >= 0 && pad < kPadCount) {
            pendingRecordPitch_[static_cast<size_t>(pad)].store(std::clamp(pitchSemitones, -72.0f, 72.0f), std::memory_order_relaxed);
            pendingRecordTriggers_[static_cast<size_t>(pad)].fetch_add(1, std::memory_order_release);
        }
    }
    void triggerPadWithPitch(int pad, float pitchSemitones) {
        if (pad >= 0 && pad < kPadCount) {
            pendingTriggerPitch_[static_cast<size_t>(pad)].store(std::clamp(pitchSemitones, -72.0f, 72.0f), std::memory_order_relaxed);
            pendingPitchTriggers_[static_cast<size_t>(pad)].fetch_add(1, std::memory_order_release);
        }
    }

    void setStep(int pattern, int track, int step, bool enabled) {
        if (pattern >= 0 && pattern < kPatternCount && track >= 0 && track < kPadCount && step >= 0 && step < kStepCount)
            gSteps[static_cast<size_t>(pattern)][static_cast<size_t>(track)][static_cast<size_t>(step)].store(enabled);
    }
    void setTempo(int bpm) { gTempoBpm.store(std::max(40, std::min(240, bpm))); }
    void setEffect(int effectId) { gPendingEffect.store(std::clamp(effectId, 1, 16), std::memory_order_release); }
    void setEffectEvent(int pattern, int step, int effectId) {
        if (pattern >= 0 && pattern < kPatternCount && step >= 0 && step < kStepCount)
            gEffectSteps[static_cast<size_t>(pattern)][static_cast<size_t>(step)].store(effectId, std::memory_order_release);
    }
    void clearEffectEvents(int pattern) {
        if (pattern >= 0 && pattern < kPatternCount)
            for (auto& event : gEffectSteps[static_cast<size_t>(pattern)]) event.store(0, std::memory_order_release);
    }
    void copyEffectEvents(int source, int destination) {
        if (source < 0 || source >= kPatternCount || destination < 0 || destination >= kPatternCount) return;
        for (int step = 0; step < kStepCount; ++step) {
            const int value = gEffectSteps[static_cast<size_t>(source)][static_cast<size_t>(step)].load(std::memory_order_acquire);
            gEffectSteps[static_cast<size_t>(destination)][static_cast<size_t>(step)].store(value, std::memory_order_release);
        }
    }
    bool hasEffectEvents(int pattern) const {
        if (pattern < 0 || pattern >= kPatternCount) return false;
        for (const auto& event : gEffectSteps[static_cast<size_t>(pattern)]) {
            if (event.load(std::memory_order_acquire) != 0) return true;
        }
        return false;
    }
    void setPattern(int pattern) {
        if (pattern >= 0 && pattern < kPatternCount) {
            gActivePattern.store(pattern, std::memory_order_release);
            gActiveEffect.store(16, std::memory_order_release);
            gCurrentStep.store(0, std::memory_order_release);
            gRestartSequencer.store(true, std::memory_order_release);
        }
    }
    void setSequencerPlaying(bool playing) { gRestartSequencer.store(true); gSequencerPlaying.store(playing); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream*, void* audioData, int32_t numFrames) override {
        auto* output = static_cast<float*>(audioData);
        std::fill(output, output + numFrames * 2, 0.0f);
        // Enter the recording-reader guard before observing the active flag. This
        // closes the stop/read race: a callback that observes recording=true is
        // already counted, while callbacks entering after stop will observe false.
        gRecordingCallbacksInFlight.fetch_add(1, std::memory_order_seq_cst);
        const bool captureOutput = gRecordingActive.load(std::memory_order_seq_cst);
        if (!captureOutput) gRecordingCallbacksInFlight.fetch_sub(1, std::memory_order_seq_cst);
        uint32_t recordWrite = gRecordWriteIndex.load(std::memory_order_relaxed);
        float blockOutputPeak = 0.0f;

        const int liveEffect = gPendingEffect.exchange(0, std::memory_order_acq_rel);
        if (liveEffect > 0) gActiveEffect.store(liveEffect, std::memory_order_release);

        // Consume every queued pad trigger, not just one boolean event per callback.
        for (int pad = 0; pad < kPadCount; ++pad) {
            const size_t index = static_cast<size_t>(pad);
            const uint32_t requestedPitch = pendingPitchTriggers_[index].load(std::memory_order_acquire);
            uint32_t pitchDifference = requestedPitch - observedPitchTriggers_[index];
            observedPitchTriggers_[index] = requestedPitch;
            const float requestedSemitones = pendingTriggerPitch_[index].load(std::memory_order_relaxed);
            while (pitchDifference-- > 0) startVoice(pad, -1, 1, -1, -1, requestedSemitones);
            const uint32_t requested = pendingTriggers_[index].load(std::memory_order_acquire);
            uint32_t difference = requested - observedTriggers_[index];
            observedTriggers_[index] = requested;
            while (difference-- > 0) startVoice(pad);
            for (int slice = 0; slice < kStepCount; ++slice) {
                const uint32_t requestedSlices = pendingSliceTriggers_[index][static_cast<size_t>(slice)]
                        .load(std::memory_order_acquire);
                uint32_t sliceDifference = requestedSlices - observedSliceTriggers_[index][static_cast<size_t>(slice)];
                observedSliceTriggers_[index][static_cast<size_t>(slice)] = requestedSlices;
                while (sliceDifference-- > 0) startVoice(pad, slice, kStepCount);
            }
        }

        if (gRestartSequencer.exchange(false) && gSequencerPlaying.load(std::memory_order_acquire)) {
            currentStep_ = 0;
            gCurrentStep.store(0, std::memory_order_release);
            framesUntilNextStep_ = 0.0;
            // Every pattern starts dry; its own stored events re-enable effects.
            gActiveEffect.store(16, std::memory_order_release);
        }
        // Update filter coefficients once per audio block, not per sample.
        for (int pad = 0; pad < kPadCount; ++pad) {
            const auto& parameters = gPadParameters[static_cast<size_t>(pad)];
            const float cutoff = std::clamp(parameters.cutoffHz.load(std::memory_order_relaxed), 20.0f, outputRate_ * 0.45f);
            const float q = std::clamp(parameters.resonanceQ.load(std::memory_order_relaxed), 0.5f, 10.0f);
            const float g = std::tan(3.14159265358979323846f * cutoff / static_cast<float>(outputRate_));
            const float k = 1.0f / q;
            const float a1 = 1.0f / (1.0f + g * (g + k));
            filterCoefficients_[static_cast<size_t>(pad)] = FilterCoefficients{a1, g * a1, g * g * a1};
        }
        const bool sequencerActive = gSequencerPlaying.load();
        const double framesPerStep = static_cast<double>(outputRate_) * 60.0 /
                (static_cast<double>(gTempoBpm.load()) * 4.0);

        {
            const int pattern = gActivePattern.load(std::memory_order_acquire);
            const int quantize = std::clamp(gQuantizeSteps.load(std::memory_order_relaxed), 1, 4);
            const int effect = gActiveEffect.load(std::memory_order_relaxed);
            const double rhythmScale = effect == 13 ? 0.75 : (effect == 14 ? 0.5 : 1.0);
            const double swing = static_cast<double>(gSwingPercent.load(std::memory_order_relaxed)) / 100.0;
            for (int pad = 0; pad < kPadCount; ++pad) {
                const uint32_t requested = pendingRecordTriggers_[static_cast<size_t>(pad)].load(std::memory_order_acquire);
                uint32_t difference = requested - observedRecordTriggers_[static_cast<size_t>(pad)];
                observedRecordTriggers_[static_cast<size_t>(pad)] = requested;
                while (difference-- > 0) {
                    const int previousStep = (currentStep_ + kStepCount - 1) % kStepCount;
                    const double currentSwing = (previousStep % 2 == 0) ? (1.0 + swing) : (1.0 - swing);
                    const double stepDuration = framesPerStep * rhythmScale * currentSwing;
                    const double elapsed = std::clamp(stepDuration - framesUntilNextStep_, 0.0, stepDuration);
                    int target = currentStep_;
                    if (framesUntilNextStep_ > 0.0 && elapsed < stepDuration * 0.5)
                        target = (currentStep_ + kStepCount - 1) % kStepCount;
                    target = ((target + quantize / 2) / quantize * quantize) % kStepCount;
                    gSteps[static_cast<size_t>(pattern)][static_cast<size_t>(pad)][static_cast<size_t>(target)].store(true, std::memory_order_release);
                    const float notePitch = pendingRecordPitch_[static_cast<size_t>(pad)].load(std::memory_order_relaxed);
                    auto& noteLock = gParameterLocks[static_cast<size_t>(pattern)][static_cast<size_t>(pad)][static_cast<size_t>(target)];
                    noteLock.pitch.store(notePitch, std::memory_order_relaxed);
                    noteLock.mask.store(noteLock.mask.load(std::memory_order_relaxed) | 1, std::memory_order_release);
                }
            }
        }

        const int lookaheadFrames = std::max(1, std::min(512, outputRate_ / 200));
        for (int32_t frame = 0; frame < numFrames; ++frame) {
            if (sequencerActive && framesUntilNextStep_ <= 0.0) {
                const int activePattern = gActivePattern.load(std::memory_order_acquire);
                gCurrentStep.store(currentStep_);
                const int eventEffect = gEffectSteps[static_cast<size_t>(activePattern)][static_cast<size_t>(currentStep_)].load(std::memory_order_acquire);
                if (eventEffect > 0) {
                    gActiveEffect.store(eventEffect, std::memory_order_release);
                } else if (currentStep_ == 0) {
                    // Clear any effect left over from the previous pattern cycle.
                    gActiveEffect.store(16, std::memory_order_release);
                }
                for (int pad = 0; pad < kPadCount; ++pad) {
                    if (gSteps[static_cast<size_t>(activePattern)][static_cast<size_t>(pad)]
                            [static_cast<size_t>(currentStep_)].load()) {
                        startVoice(pad, -1, 1, activePattern, currentStep_);
                    }
                }
                int rhythmEffect = gActiveEffect.load(std::memory_order_relaxed);
                // 6/8 quantise keeps all 16 pattern steps, fitting them into a 12-sixteenth
                // (three-quarter-note) cycle. This changes the rhythmic duration,
                // not the number of steps or the pattern data.
                currentStep_ = (currentStep_ + 1) % kStepCount;
                if (currentStep_ == 0) {
                    const int chainLength = gPatternChainLength.load(std::memory_order_acquire);
                    if (chainLength > 0) {
                        const int nextIndex = (gPatternChainIndex.load(std::memory_order_relaxed) + 1) % chainLength;
                        gPatternChainIndex.store(nextIndex, std::memory_order_release);
                        gActivePattern.store(gPatternChain[static_cast<size_t>(nextIndex)].load(std::memory_order_acquire), std::memory_order_release);
                        gActiveEffect.store(16, std::memory_order_release);
                        rhythmEffect = 16;
                    }
                }
                const double stepScale = rhythmEffect == 13 ? 0.75 : (rhythmEffect == 14 ? 0.5 : 1.0);
                const double swing = static_cast<double>(gSwingPercent.load(std::memory_order_relaxed)) / 100.0;
                const double swingScale = ((currentStep_ + kStepCount - 1) % 2 == 0) ? (1.0 + swing) : (1.0 - swing);
                framesUntilNextStep_ += framesPerStep * stepScale * swingScale;
            }
            if (sequencerActive) framesUntilNextStep_ -= 1.0;

            float mixed = 0.0f;
            for (auto& voice : voices_) {
                if (!voice.active || voice.pad < 0) continue;
                const auto& sample = samples_[static_cast<size_t>(voice.pad)];
                const size_t length = sample.data.size();
                if (length == 0) { voice.active = false; continue; }
                if (voice.loopRepeats > 0 && (voice.reverse ? voice.position < voice.loopStart : voice.position >= voice.loopEnd)) {
                    --voice.loopRepeats;
                    voice.position = voice.reverse ? voice.loopEnd - 1.0 : voice.loopStart;
                }
                if (voice.reverse ? voice.position < voice.startPosition : voice.position >= voice.endPosition) {
                    voice.active = false; continue;
                }

                const size_t index = static_cast<size_t>(voice.position);
                const size_t next = std::min(index + 1, length - 1);
                const float fraction = static_cast<float>(voice.position - static_cast<double>(index));
                float rawSample = sample.data[index] + (sample.data[next] - sample.data[index]) * fraction;
                if (voice.unison) {
                    const size_t si = static_cast<size_t>(std::clamp(voice.secondaryPosition, 0.0, static_cast<double>(length - 1)));
                    const size_t sn = std::min(si + 1, length - 1);
                    const float sf = static_cast<float>(voice.secondaryPosition - static_cast<double>(si));
                    rawSample += (sample.data[si] + (sample.data[sn] - sample.data[si]) * sf) * 0.42f;
                }

                const auto& padParameters = gPadParameters[static_cast<size_t>(voice.pad)];
                const float padGain = voice.volumeLocked ? voice.lockedVolume : padParameters.volume.load(std::memory_order_relaxed);
                float pitchRatio = voice.pitchLocked ? voice.lockedPitchRatio : padParameters.pitchRatio.load(std::memory_order_relaxed);
                if (voice.effect == 7) pitchRatio *= 2.0f;
                else if (voice.effect == 8) pitchRatio *= 0.5f;
                else if (voice.effect == 11) pitchRatio *= 1.5f;
                else if (voice.effect == 12) pitchRatio *= 2.5f;

                // Express the envelope in output-time, accounting for playback-rate
                // transposition. Without this scaling, high notes shorten the ramps
                // and low notes lengthen them even though the intended times are fixed.
                const double attackFrames = std::max(1.0, sample.sampleRate * 0.001 * pitchRatio);
                const double releaseFrames = std::max(1.0, sample.sampleRate * 0.025 * pitchRatio);
                const double remainingFrames = voice.reverse
                        ? voice.position - voice.startPosition : voice.endPosition - voice.position;
                double envelope = 1.0;
                const double elapsedFrames = voice.reverse
                        ? voice.initialPosition - voice.position : voice.position - voice.startPosition;
                if (elapsedFrames < attackFrames) {
                    const double x = std::clamp(elapsedFrames / attackFrames, 0.0, 1.0);
                    envelope *= x * x * (3.0 - 2.0 * x);
                }
                if (remainingFrames < releaseFrames) {
                    const double x = std::clamp(remainingFrames / releaseFrames, 0.0, 1.0);
                    envelope *= x * x * (3.0 - 2.0 * x);
                }
                const FilterCoefficients targetCoefficients = voice.filterLocked
                        ? FilterCoefficients{voice.lockedFilterA1, voice.lockedFilterA2, voice.lockedFilterA3}
                        : filterCoefficients_[static_cast<size_t>(voice.pad)];
                // Smooth live cutoff/resonance changes over a few milliseconds to
                // avoid zippering while keeping step-locked filter values fixed.
                constexpr float kFilterCoefficientSmoothing = 0.0025f;
                voice.filterA1 += (targetCoefficients.a1 - voice.filterA1) * kFilterCoefficientSmoothing;
                voice.filterA2 += (targetCoefficients.a2 - voice.filterA2) * kFilterCoefficientSmoothing;
                voice.filterA3 += (targetCoefficients.a3 - voice.filterA3) * kFilterCoefficientSmoothing;
                const float v3 = rawSample - voice.filterIc2;
                const float v1 = voice.filterA1 * voice.filterIc1 + voice.filterA2 * v3;
                const float v2 = voice.filterIc2 + voice.filterA2 * voice.filterIc1 + voice.filterA3 * v3;
                voice.filterIc1 = 2.0f * v1 - voice.filterIc1;
                voice.filterIc2 = 2.0f * v2 - voice.filterIc2;
                mixed += v2 * static_cast<float>(envelope) * padGain;
                const double playbackIncrement = static_cast<double>(sample.sampleRate) /
                        static_cast<double>(outputRate_) * static_cast<double>(pitchRatio);
                voice.position += voice.reverse ? -playbackIncrement : playbackIncrement;
                if (voice.unison) {
                    voice.secondaryPosition += playbackIncrement * (voice.effect == 6 ? 0.5 : 0.997);
                    if (voice.secondaryPosition >= voice.endPosition) voice.secondaryPosition = voice.startPosition;
                }
                if (voice.reverse ? voice.position < voice.startPosition : voice.position >= voice.endPosition) voice.active = false;
            }

            // A short fixed look-ahead lets the limiter react before a transient
            // reaches the output, avoiding the crunchy overshoot of a reactive clamp.
            delayLine_[static_cast<size_t>(delayWriteIndex_)] = mixed;

            // Maintain the peak of the look-ahead window with a monotonic deque.
            // This preserves the same window as the former full-buffer scan while
            // reducing peak detection from O(lookaheadFrames) to amortized O(1).
            const uint64_t limiterFrame = limiterFrameIndex_++;
            while (peakDequeCount_ > 0) {
                const PeakEntry& oldest = peakDeque_[static_cast<size_t>(peakDequeHead_)];
                if (limiterFrame - oldest.frame < static_cast<uint64_t>(lookaheadFrames)) break;
                peakDequeHead_ = (peakDequeHead_ + 1) % static_cast<int>(peakDeque_.size());
                --peakDequeCount_;
            }
            const float currentMagnitude = std::abs(mixed);
            while (peakDequeCount_ > 0) {
                const int backIndex = (peakDequeHead_ + peakDequeCount_ - 1) % static_cast<int>(peakDeque_.size());
                if (peakDeque_[static_cast<size_t>(backIndex)].magnitude > currentMagnitude) break;
                --peakDequeCount_;
            }
            const int insertIndex = (peakDequeHead_ + peakDequeCount_) % static_cast<int>(peakDeque_.size());
            peakDeque_[static_cast<size_t>(insertIndex)] = PeakEntry{limiterFrame, currentMagnitude};
            ++peakDequeCount_;
            const float peak = peakDequeCount_ > 0
                    ? peakDeque_[static_cast<size_t>(peakDequeHead_)].magnitude : 0.0f;
            const float targetGain = peak > kLimiterThreshold ? kLimiterThreshold / peak : 1.0f;
            if (targetGain < limiterGain_) limiterGain_ = targetGain;
            else limiterGain_ += (targetGain - limiterGain_) * kLimiterRelease;

            const int delayedIndex = (delayWriteIndex_ + 1) % lookaheadFrames;
            const float outputSample = delayLine_[static_cast<size_t>(delayedIndex)] * limiterGain_;
            delayWriteIndex_ = (delayWriteIndex_ + 1) % lookaheadFrames;
            output[frame * 2] = outputSample;
            output[frame * 2 + 1] = outputSample;
            blockOutputPeak = std::max(blockOutputPeak, std::abs(outputSample));
            if (captureOutput && gRecordingActive.load(std::memory_order_relaxed)) {
                const uint32_t recordRead = gRecordReadIndex.load(std::memory_order_acquire);
                if (recordWrite - recordRead < kRecordCapacityFrames) {
                    const size_t recordIndex = static_cast<size_t>(recordWrite % kRecordCapacityFrames) * 2;
                    gRecordRing[recordIndex] = outputSample;
                    gRecordRing[recordIndex + 1] = outputSample;
                    ++recordWrite;
                } else {
                    gRecordingOverflow.store(true, std::memory_order_release);
                    gRecordingActive.store(false, std::memory_order_seq_cst);
                }
            }
        }
        gOutputPeak.store(blockOutputPeak, std::memory_order_relaxed);
        if (captureOutput) {
            gRecordWriteIndex.store(recordWrite, std::memory_order_release);
            gRecordingCallbacksInFlight.fetch_sub(1, std::memory_order_release);
        }
        return oboe::DataCallbackResult::Continue;
    }

private:
    struct FilterCoefficients { float a1 = 1.0f; float a2 = 0.0f; float a3 = 0.0f; };
    struct PeakEntry { uint64_t frame = 0; float magnitude = 0.0f; };

    void startVoice(int pad, int sliceIndex = -1, int sliceCount = 1, int lockPattern = -1, int lockStep = -1, float pitchOverride = 9999.0f) {
        if (pad < 0 || pad >= kPadCount || samples_[static_cast<size_t>(pad)].data.empty()) return;

        // In retrigger mode, stop this pad's current voices but leave other pads alone.
        if (gRetriggerMode.load(std::memory_order_relaxed)) {
            for (auto& voice : voices_) {
                if (voice.active && voice.pad == pad) voice.active = false;
            }
        }

        Voice* selected = nullptr;
        for (auto& voice : voices_) {
            if (!voice.active) {
                selected = &voice;
                break;
            }
        }
        // If the pool is full, steal the oldest voice. A retrigger can never reset
        // another instance of the same pad because every hit owns its own voice.
        if (selected == nullptr) {
            selected = &*std::min_element(voices_.begin(), voices_.end(),
                    [](const Voice& a, const Voice& b) { return a.age < b.age; });
        }
        selected->pad = pad;
        const auto& trim = gPadParameters[static_cast<size_t>(pad)];
        float pitchRatio = trim.pitchRatio.load(std::memory_order_relaxed);
        if (pitchOverride < 9998.0f) pitchRatio = std::pow(2.0f, pitchOverride / 12.0f);
        float volume = trim.volume.load(std::memory_order_relaxed);
        float cutoff = trim.cutoffHz.load(std::memory_order_relaxed);
        float resonance = trim.resonanceQ.load(std::memory_order_relaxed);
        float trimStart = trim.trimStart.load(std::memory_order_relaxed);
        float trimLength = trim.trimLength.load(std::memory_order_relaxed);
        int lockMask = 0;
        if (lockPattern >= 0 && lockPattern < kPatternCount && lockStep >= 0 && lockStep < kStepCount) {
            const auto& lock = gParameterLocks[static_cast<size_t>(lockPattern)][static_cast<size_t>(pad)][static_cast<size_t>(lockStep)];
            lockMask = lock.mask.load(std::memory_order_acquire);
            if (lockMask & 1) pitchRatio = std::pow(2.0f, lock.pitch.load(std::memory_order_relaxed) / 12.0f);
            if (lockMask & 2) volume = lock.volume.load(std::memory_order_relaxed);
            if (lockMask & 4) cutoff = lock.cutoff.load(std::memory_order_relaxed);
            if (lockMask & 8) resonance = lock.resonance.load(std::memory_order_relaxed);
            if (lockMask & 16) trimStart = lock.trimStart.load(std::memory_order_relaxed);
            if (lockMask & 32) trimLength = lock.trimLength.load(std::memory_order_relaxed);
        }
        // A direct melodic-note trigger supplies a per-voice pitch override even
        // when there is no sequencer step lock. Keep that ratio on the voice instead
        // of falling back to the pad's shared pitch parameter during rendering.
        selected->pitchLocked = (lockMask & 1) != 0 || pitchOverride < 9998.0f;
        selected->volumeLocked = (lockMask & 2) != 0;
        selected->filterLocked = (lockMask & (4 | 8)) != 0;
        selected->lockedPitchRatio = pitchRatio;
        selected->lockedVolume = volume;
        if (selected->filterLocked) {
            const float safeCutoff = std::clamp(cutoff, 20.0f, outputRate_ * 0.45f);
            const float safeQ = std::clamp(resonance, 0.5f, 10.0f);
            const float g = std::tan(3.14159265358979323846f * safeCutoff / static_cast<float>(outputRate_));
            const float k = 1.0f / safeQ;
            const float a1 = 1.0f / (1.0f + g * (g + k));
            selected->lockedFilterA1 = a1;
            selected->lockedFilterA2 = g * a1;
            selected->lockedFilterA3 = g * g * a1;
        }
        const FilterCoefficients initialFilterCoefficients = selected->filterLocked
                ? FilterCoefficients{selected->lockedFilterA1, selected->lockedFilterA2, selected->lockedFilterA3}
                : filterCoefficients_[static_cast<size_t>(pad)];
        selected->filterA1 = initialFilterCoefficients.a1;
        selected->filterA2 = initialFilterCoefficients.a2;
        selected->filterA3 = initialFilterCoefficients.a3;
        const double sampleLength = static_cast<double>(samples_[static_cast<size_t>(pad)].data.size());
        const double start = std::clamp(static_cast<double>(trimStart), 0.0, 0.99);
        const double lengthFraction = std::clamp(static_cast<double>(trimLength), 0.01, 1.0);
        const double regionStart = start * sampleLength;
        const double regionEnd = std::min(sampleLength, regionStart + lengthFraction * sampleLength);
        if (sliceIndex >= 0 && sliceCount > 0) {
            const double sliceLength = (regionEnd - regionStart) / static_cast<double>(sliceCount);
            selected->position = regionStart + sliceLength * static_cast<double>(sliceIndex);
            selected->endPosition = (sliceIndex == sliceCount - 1)
                    ? regionEnd : regionStart + sliceLength * static_cast<double>(sliceIndex + 1);
        } else {
            selected->position = regionStart;
            selected->endPosition = regionEnd;
        }
        selected->startPosition = selected->position;
        selected->effect = gActiveEffect.load(std::memory_order_acquire);
        selected->reverse = (selected->effect == 15 || selected->effect == 11 || selected->effect == 12);
        selected->unison = (selected->effect == 5 || selected->effect == 6);
        selected->secondaryPosition = selected->position;
        selected->loopRepeats = 0;
        const double regionLength = selected->endPosition - selected->startPosition;
        if (selected->effect >= 1 && selected->effect <= 4) {
            const double fraction = selected->effect == 1 ? 1.0/16.0 : selected->effect == 2 ? 1.0/12.0 : selected->effect == 3 ? 0.25 : 0.125;
            selected->loopStart = selected->startPosition;
            selected->loopEnd = std::min(selected->endPosition, selected->startPosition + std::max(2.0, regionLength * fraction));
            selected->loopRepeats = 15;
        } else if (selected->effect == 9 || selected->effect == 10) {
            selected->loopStart = selected->startPosition;
            selected->loopEnd = std::min(selected->endPosition, selected->startPosition + std::max(2.0, regionLength / (selected->effect == 9 ? 4.0 : 3.0)));
            selected->loopRepeats = selected->effect == 9 ? 3 : 2;
        }
        if (selected->reverse) {
            selected->position = std::max(selected->startPosition, selected->endPosition - 1.0);
        }
        selected->initialPosition = selected->position;
        selected->filterIc1 = 0.0f;
        selected->filterIc2 = 0.0f;
        selected->age = ++nextVoiceAge_;
        selected->active = true;
    }

    std::array<Sample, kPadCount> samples_{};
    std::array<std::atomic<uint32_t>, kPadCount> pendingTriggers_{};
    std::array<uint32_t, kPadCount> observedTriggers_{};
    std::array<std::atomic<uint32_t>, kPadCount> pendingRecordTriggers_{};
    std::array<uint32_t, kPadCount> observedRecordTriggers_{};
    std::array<std::atomic<float>, kPadCount> pendingRecordPitch_{};
    std::array<std::atomic<uint32_t>, kPadCount> pendingPitchTriggers_{};
    std::array<uint32_t, kPadCount> observedPitchTriggers_{};
    std::array<std::atomic<float>, kPadCount> pendingTriggerPitch_{};
    std::array<std::array<std::atomic<uint32_t>, kStepCount>, kPadCount> pendingSliceTriggers_{};
    std::array<std::array<uint32_t, kStepCount>, kPadCount> observedSliceTriggers_{};
    std::array<Voice, kVoiceCount> voices_{};
    std::array<FilterCoefficients, kPadCount> filterCoefficients_{};
    int32_t outputRate_ = 48000;
    int currentStep_ = 0;
    double framesUntilNextStep_ = 0.0;
    uint64_t nextVoiceAge_ = 0;
    float limiterGain_ = 1.0f;
    std::array<float, 512> delayLine_{};
    int delayWriteIndex_ = 0;
    std::array<PeakEntry, 512> peakDeque_{};
    int peakDequeHead_ = 0;
    int peakDequeCount_ = 0;
    uint64_t limiterFrameIndex_ = 0;
};

std::array<Sample, kPadCount> gSamples{};
std::shared_ptr<oboe::AudioStream> gStream;
std::shared_ptr<SamplerCallback> gCallback;
std::mutex gStreamMutex;

bool streamIsRunning() {
    return gStream && gStream->getState() == oboe::StreamState::Started;
}

void closeStream() {
    if (gStream) {
        if (gStream->getState() == oboe::StreamState::Started) gStream->requestStop();
        gStream->close();
        gStream.reset();
    }
    gCallback.reset();
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeStart(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_TRUE;
    closeStream();
    gCallback = std::make_shared<SamplerCallback>();

    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
            ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
            ->setSharingMode(oboe::SharingMode::Shared)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(oboe::ChannelCount::Stereo)
            ->setDataCallback(gCallback.get());

    const oboe::Result openResult = builder.openStream(gStream);
    if (openResult != oboe::Result::OK || !gStream) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "openStream failed: %s", oboe::convertToText(openResult));
        closeStream();
        return JNI_FALSE;
    }

    gCallback->loadSamples(gSamples, gStream->getSampleRate());
    const oboe::Result startResult = gStream->requestStart();
    if (startResult != oboe::Result::OK) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "requestStart failed: %s", oboe::convertToText(startResult));
        closeStream();
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeStop(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    closeStream();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeLoadSample(JNIEnv* env, jclass, jint pad, jfloatArray samples, jint sampleRate) {
    if (pad < 0 || pad >= kPadCount || samples == nullptr || sampleRate <= 0) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_FALSE;

    const jsize length = env->GetArrayLength(samples);
    if (length <= 0) return JNI_FALSE;
    std::vector<float> decoded(static_cast<size_t>(length));
    env->GetFloatArrayRegion(samples, 0, length, decoded.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    // A malformed or unusual float-PCM import must not inject NaNs/Infinities
    // into the mixer, filter state, or limiter peak tracker.
    for (float& value : decoded) {
        if (!std::isfinite(value)) value = 0.0f;
    }

    gSamples[static_cast<size_t>(pad)].data = std::move(decoded);
    gSamples[static_cast<size_t>(pad)].sampleRate = sampleRate;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_pd24gp_MainActivity_nativeGetSample(JNIEnv* env, jclass, jint pad) {
    if (pad < 0 || pad >= kPadCount) return nullptr;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    const auto& data = gSamples[static_cast<size_t>(pad)].data;
    if (data.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) return nullptr;
    const jsize length = static_cast<jsize>(data.size());
    jfloatArray result = env->NewFloatArray(length);
    if (result && length > 0) env->SetFloatArrayRegion(result, 0, length, data.data());
    return result;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeGetSampleRateForPad(JNIEnv*, jclass, jint pad) {
    if (pad < 0 || pad >= kPadCount) return 48000;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return gSamples[static_cast<size_t>(pad)].sampleRate;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeClearSample(JNIEnv*, jclass, jint pad) {
    if (pad < 0 || pad >= kPadCount) return JNI_FALSE;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (streamIsRunning()) return JNI_FALSE;
    gSamples[static_cast<size_t>(pad)].data.clear();
    gSamples[static_cast<size_t>(pad)].sampleRate = 48000;
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPadTone(JNIEnv*, jclass, jint pad, jfloat pitchSemitones, jfloat volume) {
    if (pad < 0 || pad >= kPadCount) return;
    const float boundedPitch = std::clamp(pitchSemitones, -12.0f, 12.0f);
    const float boundedVolume = std::clamp(volume, 0.0f, 1.0f);
    gPadParameters[static_cast<size_t>(pad)].pitchRatio.store(
            std::pow(2.0f, boundedPitch / 12.0f), std::memory_order_relaxed);
    gPadParameters[static_cast<size_t>(pad)].volume.store(boundedVolume, std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPadFilter(JNIEnv*, jclass, jint pad, jfloat cutoffHz, jfloat resonanceQ) {
    if (pad < 0 || pad >= kPadCount) return;
    gPadParameters[static_cast<size_t>(pad)].cutoffHz.store(std::clamp(cutoffHz, 20.0f, 20000.0f), std::memory_order_relaxed);
    gPadParameters[static_cast<size_t>(pad)].resonanceQ.store(std::clamp(resonanceQ, 0.5f, 10.0f), std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPadTrim(JNIEnv*, jclass, jint pad, jfloat startFraction, jfloat lengthFraction) {
    if (pad < 0 || pad >= kPadCount) return;
    auto& parameters = gPadParameters[static_cast<size_t>(pad)];
    parameters.trimStart.store(std::clamp(startFraction, 0.0f, 0.99f), std::memory_order_relaxed);
    parameters.trimLength.store(std::clamp(lengthFraction, 0.01f, 1.0f), std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeTriggerPad(JNIEnv*, jclass, jint pad) {
    if (pad < 0 || pad >= kPadCount) return;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gCallback && streamIsRunning()) gCallback->triggerPad(pad);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeTriggerPadWithPitch(JNIEnv*, jclass, jint pad, jfloat pitchSemitones) {
    if (pad < 0 || pad >= kPadCount) return;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gCallback && streamIsRunning()) gCallback->triggerPadWithPitch(pad, pitchSemitones);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeTriggerSlice(JNIEnv*, jclass, jint pad, jint sliceIndex, jint sliceCount) {
    if (pad < 0 || pad >= kPadCount) return;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gCallback && streamIsRunning()) gCallback->triggerSlice(pad, sliceIndex, sliceCount);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeBeginRecording(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (!streamIsRunning()) return JNI_FALSE;
    gRecordReadIndex.store(0, std::memory_order_relaxed);
    gRecordWriteIndex.store(0, std::memory_order_relaxed);
    gRecordingOverflow.store(false, std::memory_order_relaxed);
    gRecordingActive.store(true, std::memory_order_seq_cst);
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeStopRecording(JNIEnv*, jclass) {
    gRecordingActive.store(false, std::memory_order_seq_cst);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeReadRecordedFrames(JNIEnv* env, jclass, jfloatArray output) {
    if (output == nullptr) return 0;
    if (!gRecordingActive.load(std::memory_order_seq_cst) && gRecordingCallbacksInFlight.load(std::memory_order_seq_cst) > 0) return -1;
    const jsize capacityFrames = env->GetArrayLength(output) / 2;
    if (capacityFrames <= 0) return 0;
    const uint32_t read = gRecordReadIndex.load(std::memory_order_relaxed);
    const uint32_t write = gRecordWriteIndex.load(std::memory_order_acquire);
    const uint32_t available = write - read;
    const jsize frames = static_cast<jsize>(std::min<uint32_t>(available, static_cast<uint32_t>(capacityFrames)));
    if (frames <= 0) return 0;
    std::vector<jfloat> chunk(static_cast<size_t>(frames) * 2);
    for (jsize frame = 0; frame < frames; ++frame) {
        const size_t index = static_cast<size_t>((static_cast<uint64_t>(read) + static_cast<uint64_t>(frame)) % kRecordCapacityFrames) * 2;
        chunk[static_cast<size_t>(frame) * 2] = gRecordRing[index];
        chunk[static_cast<size_t>(frame) * 2 + 1] = gRecordRing[index + 1];
    }
    env->SetFloatArrayRegion(output, 0, frames * 2, chunk.data());
    if (env->ExceptionCheck()) return 0;
    gRecordReadIndex.store(read + static_cast<uint32_t>(frames), std::memory_order_release);
    return frames;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeRecordingOverflow(JNIEnv*, jclass) {
    return gRecordingOverflow.load(std::memory_order_acquire) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jfloat JNICALL
Java_com_pd24gp_MainActivity_nativeGetOutputLevel(JNIEnv*, jclass) {
    return gOutputPeak.load(std::memory_order_relaxed);
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativeIsRunning(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeSampleRate(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? gStream->getSampleRate() : 0;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeFramesPerBurst(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gStreamMutex);
    return streamIsRunning() ? gStream->getFramesPerBurst() : 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetStep(JNIEnv*, jclass, jint pattern, jint track, jint step, jboolean enabled) {
    if (pattern < 0 || pattern >= kPatternCount || track < 0 || track >= kPadCount || step < 0 || step >= kStepCount) return;
    gSteps[static_cast<size_t>(pattern)][static_cast<size_t>(track)][static_cast<size_t>(step)].store(enabled == JNI_TRUE, std::memory_order_release);
}
extern "C" JNIEXPORT jbooleanArray JNICALL
Java_com_pd24gp_MainActivity_nativeGetPatternSteps(JNIEnv* env, jclass, jint pattern) {
    if (pattern < 0 || pattern >= kPatternCount) return nullptr;
    jboolean values[kPadCount * kStepCount]{};
    for (int track = 0; track < kPadCount; ++track) {
        for (int step = 0; step < kStepCount; ++step) {
            values[track * kStepCount + step] =
                    gSteps[static_cast<size_t>(pattern)][static_cast<size_t>(track)][static_cast<size_t>(step)].load(std::memory_order_acquire)
                    ? JNI_TRUE : JNI_FALSE;
        }
    }
    jbooleanArray result = env->NewBooleanArray(kPadCount * kStepCount);
    if (result != nullptr) env->SetBooleanArrayRegion(result, 0, kPadCount * kStepCount, values);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetStepParameterLock(JNIEnv*, jclass, jint pattern, jint pad, jint step, jint mask,
        jfloat pitch, jfloat volume, jfloat cutoff, jfloat resonance, jfloat trimStart, jfloat trimLength) {
    if (pattern < 0 || pattern >= kPatternCount || pad < 0 || pad >= kPadCount || step < 0 || step >= kStepCount) return;
    auto& lock = gParameterLocks[static_cast<size_t>(pattern)][static_cast<size_t>(pad)][static_cast<size_t>(step)];
    lock.pitch.store(std::clamp(pitch, -72.0f, 72.0f), std::memory_order_relaxed);
    lock.volume.store(std::clamp(volume, 0.0f, 1.0f), std::memory_order_relaxed);
    lock.cutoff.store(std::clamp(cutoff, 20.0f, 20000.0f), std::memory_order_relaxed);
    lock.resonance.store(std::clamp(resonance, 0.5f, 10.0f), std::memory_order_relaxed);
    lock.trimStart.store(std::clamp(trimStart, 0.0f, 0.99f), std::memory_order_relaxed);
    lock.trimLength.store(std::clamp(trimLength, 0.01f, 1.0f), std::memory_order_relaxed);
    lock.mask.store(mask & 63, std::memory_order_release);
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_pd24gp_MainActivity_nativeGetPatternPitchLocks(JNIEnv* env, jclass, jint pattern) {
    if (pattern < 0 || pattern >= kPatternCount) return nullptr;
    std::array<jfloat, kPadCount * kStepCount * 2> values{};
    for (int pad = 0; pad < kPadCount; ++pad) for (int step = 0; step < kStepCount; ++step) {
        const auto& lock = gParameterLocks[static_cast<size_t>(pattern)][static_cast<size_t>(pad)][static_cast<size_t>(step)];
        const size_t index = static_cast<size_t>((pad * kStepCount + step) * 2);
        values[index] = static_cast<jfloat>(lock.mask.load(std::memory_order_acquire));
        values[index + 1] = lock.pitch.load(std::memory_order_relaxed);
    }
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (result != nullptr) env->SetFloatArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativePatternHasParameterLocks(JNIEnv*, jclass, jint pattern) {
    if (pattern < 0 || pattern >= kPatternCount) return JNI_FALSE;
    for (int pad = 0; pad < kPadCount; ++pad)
        for (int step = 0; step < kStepCount; ++step)
            if (gParameterLocks[static_cast<size_t>(pattern)][static_cast<size_t>(pad)][static_cast<size_t>(step)].mask.load(std::memory_order_acquire) != 0)
                return JNI_TRUE;
    return JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeCopyParameterLocks(JNIEnv*, jclass, jint source, jint destination) {
    if (source < 0 || source >= kPatternCount || destination < 0 || destination >= kPatternCount) return;
    for (int pad = 0; pad < kPadCount; ++pad) for (int step = 0; step < kStepCount; ++step) {
        const auto& from = gParameterLocks[static_cast<size_t>(source)][static_cast<size_t>(pad)][static_cast<size_t>(step)];
        auto& to = gParameterLocks[static_cast<size_t>(destination)][static_cast<size_t>(pad)][static_cast<size_t>(step)];
        to.pitch.store(from.pitch.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.volume.store(from.volume.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.cutoff.store(from.cutoff.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.resonance.store(from.resonance.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.trimStart.store(from.trimStart.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.trimLength.store(from.trimLength.load(std::memory_order_acquire), std::memory_order_relaxed);
        to.mask.store(from.mask.load(std::memory_order_acquire), std::memory_order_release);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetTempo(JNIEnv*, jclass, jint bpm) {
    gTempoBpm.store(std::max(40, std::min(240, static_cast<int>(bpm))), std::memory_order_release);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetRetriggerMode(JNIEnv*, jclass, jboolean enabled) {
    gRetriggerMode.store(enabled == JNI_TRUE, std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetSequencerPlaying(JNIEnv*, jclass, jboolean playing) {
    if (playing == JNI_TRUE) {
        const int chainLength = gPatternChainLength.load(std::memory_order_acquire);
        if (chainLength > 0) {
            gPatternChainIndex.store(0, std::memory_order_release);
            gActivePattern.store(gPatternChain[0].load(std::memory_order_acquire), std::memory_order_release);
        }
    }
    gRestartSequencer.store(true, std::memory_order_release);
    gSequencerPlaying.store(playing == JNI_TRUE, std::memory_order_release);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPattern(JNIEnv*, jclass, jint pattern) {
    if (pattern < 0 || pattern >= kPatternCount) return;
    gActivePattern.store(pattern, std::memory_order_release);
    gActiveEffect.store(16, std::memory_order_release);
    gCurrentStep.store(0, std::memory_order_release);
    gRestartSequencer.store(true, std::memory_order_release);
}
extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeGetCurrentStep(JNIEnv*, jclass) {
    return gCurrentStep.load();
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeGetActivePattern(JNIEnv*, jclass) {
    return gActivePattern.load(std::memory_order_acquire);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetLiveRecording(JNIEnv*, jclass, jboolean enabled, jint quantizeSteps) {
    gQuantizeSteps.store(std::clamp(static_cast<int>(quantizeSteps), 1, 4), std::memory_order_release);
    gLiveRecording.store(enabled == JNI_TRUE, std::memory_order_release);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeRecordLivePad(JNIEnv*, jclass, jint pad, jfloat pitchSemitones) {
    if (pad < 0 || pad >= kPadCount || !gLiveRecording.load(std::memory_order_acquire)) return;
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (gCallback && streamIsRunning()) gCallback->recordLivePad(pad, pitchSemitones);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetSwing(JNIEnv*, jclass, jint percent) {
    gSwingPercent.store(std::clamp(static_cast<int>(percent), 0, 45), std::memory_order_release);
}
extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetPatternChain(JNIEnv* env, jclass, jintArray patterns) {
    if (patterns == nullptr) {
        gPatternChainLength.store(0, std::memory_order_release);
        gPatternChainIndex.store(0, std::memory_order_release);
        return;
    }
    const jsize length = env->GetArrayLength(patterns);
    if (length > kPatternChainCapacity) return;
    std::array<jint, kPatternChainCapacity> values{};
    if (length > 0) env->GetIntArrayRegion(patterns, 0, length, values.data());
    if (env->ExceptionCheck()) return;
    for (jsize i = 0; i < length; ++i) if (values[static_cast<size_t>(i)] < 0 || values[static_cast<size_t>(i)] >= kPatternCount) return;
    for (int i = 0; i < kPatternChainCapacity; ++i)
        gPatternChain[static_cast<size_t>(i)].store(i < length ? values[static_cast<size_t>(i)] : 0, std::memory_order_release);
    gPatternChainIndex.store(0, std::memory_order_release);
    gPatternChainLength.store(static_cast<int>(length), std::memory_order_release);
    if (gSequencerPlaying.load(std::memory_order_acquire) && length > 0) {
        gActivePattern.store(values[0], std::memory_order_release);
        gRestartSequencer.store(true, std::memory_order_release);
    }
}


extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetEffect(JNIEnv*, jclass, jint effectId) {
    gPendingEffect.store(std::clamp(static_cast<int>(effectId), 1, 16), std::memory_order_release);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetEffectEvent(JNIEnv*, jclass, jint pattern, jint step, jint effectId, jboolean writeEnabled) {
    if (pattern < 0 || pattern >= kPatternCount || step < 0 || step >= kStepCount) return;
    const int bounded = std::clamp(static_cast<int>(effectId), 1, 16);
    std::lock_guard<std::mutex> lock(gStreamMutex);
    if (!gCallback) return;
    if (writeEnabled == JNI_TRUE) {
        // Pattern effects are stored only. They become audible when playback reaches
        // their step, rather than changing the live/global effect immediately.
        if (bounded == 16) gCallback->clearEffectEvents(pattern);
        else gCallback->setEffectEvent(pattern, step, bounded);
    } else {
        gCallback->setEffect(bounded);
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_com_pd24gp_MainActivity_nativeGetStoredEffectEvent(JNIEnv*, jclass, jint pattern, jint step) {
    if (pattern < 0 || pattern >= kPatternCount || step < 0 || step >= kStepCount) return 0;
    return gEffectSteps[static_cast<size_t>(pattern)][static_cast<size_t>(step)].load(std::memory_order_acquire);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeSetStoredEffectEvent(JNIEnv*, jclass, jint pattern, jint step, jint effectId) {
    if (pattern < 0 || pattern >= kPatternCount || step < 0 || step >= kStepCount) return;
    if (effectId < 0 || effectId > 15) return;
    gEffectSteps[static_cast<size_t>(pattern)][static_cast<size_t>(step)].store(effectId, std::memory_order_release);
}

extern "C" JNIEXPORT void JNICALL
Java_com_pd24gp_MainActivity_nativeCopyEffectEvents(JNIEnv*, jclass, jint source, jint destination) {
    if (source < 0 || source >= kPatternCount || destination < 0 || destination >= kPatternCount) return;
    for (int step = 0; step < kStepCount; ++step) {
        const int value = gEffectSteps[static_cast<size_t>(source)][static_cast<size_t>(step)].load(std::memory_order_acquire);
        gEffectSteps[static_cast<size_t>(destination)][static_cast<size_t>(step)].store(value, std::memory_order_release);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_pd24gp_MainActivity_nativePatternHasEffectEvents(JNIEnv*, jclass, jint pattern) {
    if (pattern < 0 || pattern >= kPatternCount) return JNI_FALSE;
    for (const auto& event : gEffectSteps[static_cast<size_t>(pattern)]) {
        if (event.load(std::memory_order_acquire) != 0) return JNI_TRUE;
    }
    return JNI_FALSE;
}
