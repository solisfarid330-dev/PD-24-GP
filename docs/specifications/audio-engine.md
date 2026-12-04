# Audio Engine Technical Specification — Working Baseline

This document captures the agreed engineering direction. Unverified details remain explicitly provisional.

## Architecture

- One shared Oboe stereo output stream.
- Mix voices inside that stream rather than opening one Android stream per voice.
- Kotlin owns Android UI and app-level lifecycle; C++ owns real-time audio.
- JNI connects the two layers.
- The audio callback must avoid file I/O, blocking operations, and unnecessary memory allocation.
- UI animation and updates must not control audio timing.

## Sampler model

- 16 slots: 8 melodic slots and 8 drum slots.
- Approximately 40 seconds of shared sample memory per project.
- Melodic samples play chromatically using playback-rate transposition.
- Drum samples can be divided into up to 16 slices that reference their parent sample.
- Imported audio is converted to the instrument's internal sample format on import. Exact encoding, sample rate, and bit depth remain to be established through research and reference testing.

## Parameters and effects

- Tone: A = pitch, B = volume.
- Filter: A = filter frequency, B = resonance.
- Trim: A = sample start, B = sample length.
- A/B controls use continuous horizontal sliders by default, with an optional discrete step mode.
- Preserve the instrument's 16-effect workflow; exact activation and momentary/latched behavior require verification.

## Sequencer

- Working baseline: 16 patterns, 16 steps per pattern.
- The same 16 pads are used for performance and step entry.
- Support live recording/overdubbing, quantization, swing, pattern chaining, and parameter locks as the implementation develops.
- A sample-frame-based master clock schedules events in the native audio engine.

## Voice management

A four-voice shared pool is a provisional hypothesis, not a confirmed hardware specification. Voice count, allocation, stealing order, and stop behavior remain research items.

## Performance recording and projects

- Capture the app's internal final output, not microphone or speaker loopback.
- Recording must not interrupt playback or introduce noticeable latency.
- Save performance recordings locally as MP3 after stopping capture; encoder licensing and integration require review.
- Projects preserve editable state, samples, patterns, tempo, swing, and settings.
- Projects and rendered performance recordings are separate local assets.

## Explicitly deferred

MIDI and external synchronization are out of scope for the initial release and may be revisited later.
