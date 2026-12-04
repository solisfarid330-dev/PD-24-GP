# PD-24 GP — Development Foundation 0.1

## Confirmed project direction

- Public GitHub repository
- Android-first, offline-first application
- Kotlin for Android UI and app-level services
- C++ for audio processing and sequencing
- Oboe for low-latency Android audio
- JNI boundary between Kotlin and C++
- CMake for native compilation; Gradle for Android builds
- Local project/sample storage; no required backend

## Initial implementation sequence

1. Establish a reliable Oboe output stream.
2. Implement sample loading and immediate pad triggering.
3. Add shared voice management and playback-rate pitch.
4. Add sample trimming and the 16-slot model.
5. Build sequencer, effects, project persistence, and performance recording in stages.
6. Refine the instrument interface and arcade display alongside functional testing.

## CI workflow

A push or pull request targeting `main` runs the GitHub Actions Android build. The debug APK is uploaded as an artifact for installation and testing. Versioned GitHub Releases will be used for shareable builds when the app is ready.

## Current prototype boundary

The current screen is deliberately temporary. It verifies app launch, a 4×4 pad layout, native library loading, and Oboe stream startup. The native callback currently outputs silence. Pads are visual placeholders and do not yet trigger samples.
