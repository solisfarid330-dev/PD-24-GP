# PD-24 GP

An Android sampler inspired by the workflow and creative limitations of the Teenage Engineering PO-33 K.O., with an arcade racing display concept.

> **Status:** Core sampler and sequencer features are implemented; device testing and refinement are ongoing.

## Project principles

- Android-first and offline-first
- No accounts, subscriptions, advertisements, or required backend
- Kotlin for Android UI and app-level features
- C++ and Oboe for low-latency audio
- JNI for Kotlin/native communication
- Local project and sample storage
- Preserve the sampler-focused workflow rather than expanding into a DAW

PD-24 GP is an independent project and is not affiliated with or endorsed by Teenage Engineering.

## Current implementation

The app currently includes a 16-pad sampler, microphone sampling, audio-file import, sample slicing and management, per-pad Tone/Filter/Trim controls, 16 effects, a 16-pattern step sequencer, project autosave/import/export, and MP3 performance recording.

The sequencer supports live recording and additive overdubbing, selectable 1/16–1/4 recording quantisation, continuous swing, ordered pattern chains of up to 128 entries, and per-step parameter locks for pitch, volume, filter, and trim. Project format version 3 stores parameter locks and remains backward-compatible with version-1 and version-2 projects.

Current work is validating the integrated parameter-lock workflow and completing core reliability checks before the remaining visual-identity work.

## Build

Pushes and pull requests to `main` trigger the Android debug build workflow. The generated APK is uploaded as a workflow artifact.

To build locally, use Android Studio with the Android SDK, NDK, and CMake versions declared by the project, then run:

```bash
./gradlew assembleDebug
```

## Documentation

- [Audio engine technical specification](docs/specifications/audio-engine.md)
- [Development foundation](docs/development-foundation.md)
- [Third-party notices and LAME LGPL licensing](THIRD_PARTY_NOTICES.md)

- Reset to defaults: restores the original starter sample bank and instrument defaults while preserving named saved projects and exported backups.
