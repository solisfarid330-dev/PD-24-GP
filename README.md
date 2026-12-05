# PD-24 GP

An Android sampler inspired by the workflow and creative limitations of the Teenage Engineering PO-33 K.O., with an arcade racing display concept.

> **Status:** Early development foundation. This repository is public and actively evolving.

## Project principles

- Android-first and offline-first
- No accounts, subscriptions, advertisements, or required backend
- Kotlin for Android UI and app-level features
- C++ and Oboe for low-latency audio
- JNI for Kotlin/native communication
- Local project and sample storage
- Preserve the sampler-focused workflow rather than expanding into a DAW

PD-24 GP is an independent project and is not affiliated with or endorsed by Teenage Engineering.

## Current milestone

The initial foundation establishes an Android app, a native Oboe audio stream, a simple 4×4 pad-screen prototype, and a GitHub Actions debug-APK build. The audio callback currently outputs silence; sampler playback is the next implementation stage.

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
