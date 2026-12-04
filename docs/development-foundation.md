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

## Sampling milestone

- New sessions preload an offline starter bank: eight melodic and eight drum sample buffers.
- Starter sounds are original locally generated PCM samples, not a downloaded or copyrighted sample pack.
- Microphone sampling captures a short mono take, supports preview/retry, and confirms before replacing an occupied pad.
- Audio-file import remains available as a secondary sample source.
- Microphone sampling is distinct from future internal performance recording and MP3 export.
- User samples are currently held in memory and are not yet persisted across process restarts.

## Current prototype boundary

The current screen is deliberately temporary. It verifies app launch, the pad layout, native library loading, Oboe stream startup, starter sample playback, and microphone sampling. Project persistence and final instrument UI remain future work.
