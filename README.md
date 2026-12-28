# PD-24 GP

**PD-24 GP (Portable Device-24 GP)** is an Android sampler inspired by the workflow and creative limitations of the Teenage Engineering PO-33 K.O., paired with an arcade-racing display concept.

> **Status:** The core sampler, sequencer, per-pad melodic note assignment, and project workflows are implemented. Builds are distributed as Android debug APKs for direct testing; device testing and refinement continue.

## Project principles

- Android-first and offline-first
- No accounts, subscriptions, advertisements, or required backend
- Kotlin for Android UI and app-level features
- C++ and Oboe for low-latency audio
- JNI for Kotlin/native communication
- Local project and sample storage
- Preserve the sampler-focused workflow rather than expanding into a DAW

PD-24 GP is an independent project and is not affiliated with or endorsed by Teenage Engineering.

## Features

### Sampling and sound design

- 16 sample pads with microphone recording and audio-file import
- Sample management and slicing
- Per-pad Sound, Tone, Filter, Trim, and effects controls
- 16 onboard effects
- Melodic sample pads with independent note assignment
- Long-press a melodic pad to choose its note; assignments are saved with the project
- Scaled-note and 16-key note-entry modes

### Sequencer and performance

- 16-pattern step sequencer with live recording and overdubbing
- Recording quantisation from 1/16 to 1/4 and continuous swing
- Pattern copying and ordered pattern chains of up to 128 entries
- Per-step parameter locks for pitch, volume, filter, and trim
- Tempo entry and tap tempo
- Selectable playback behavior: overlap or retrigger

### Projects and recording

- Local project autosave, import, and export
- Saved projects retain their pattern and sound setup
- Live performance recording to MP3
- Reset-to-defaults option for restoring the starter sound bank and instrument defaults

## In-app user manual

An offline user manual is available directly in the app:

**Settings → User Manual**

It covers getting started, loading and recording samples, pad controls, melodic note assignment, pattern creation, sequencer features, projects, performance recording, playback modes, reset, and troubleshooting.

## Build and installation

GitHub Actions builds the Android debug APK and uploads it as the `pd-24-gp-debug-apk` workflow artifact.

1. Open the repository's **Actions** tab.
2. Select a successful Android build run.
3. Download the **pd-24-gp-debug-apk** artifact and extract the ZIP.
4. Install `app-debug.apk` on an Android device. You may need to allow installation from the app used to open the APK.

The artifact is a debug build for testing, not a Play Store release.

To build locally, use Android Studio with the Android SDK, NDK, and CMake versions declared by the project, then run:

```bash
./gradlew assembleDebug
```

## Technical documentation

- [Audio engine technical specification](docs/specifications/audio-engine.md)
- [Development foundation](docs/development-foundation.md)
- [Third-party notices and LAME LGPL licensing](THIRD_PARTY_NOTICES.md)
