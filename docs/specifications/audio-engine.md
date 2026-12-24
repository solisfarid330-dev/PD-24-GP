# Audio Engine Technical Specification — Working Baseline

This document captures the agreed engineering direction. Unverified details remain explicitly provisional.

## Architecture

- One shared Oboe stereo output stream.
- Mix voices inside that stream rather than opening one Android stream per voice.
- Kotlin owns Android UI and app-level lifecycle; C++ owns real-time audio.
- JNI connects the two layers.
- The audio callback must avoid file I/O, blocking operations, mutex acquisition, and unnecessary memory allocation.
- JNI control calls that access the shared Oboe stream or callback object synchronize through the stream mutex; the real-time callback never acquires that mutex.
- The Activity tracks whether audio is desired. If the stream unexpectedly stops while the Activity is active or resumes, the UI lifecycle monitor attempts one normal stream restart. The explicit STOP AUDIO control disables automatic recovery until START AUDIO is requested.
- UI animation and updates must not control audio timing.
- Microphone capture has a bounded deadline, a cap on consecutive empty reads, and cancellation checks so a stalled input cannot hold the worker indefinitely.
- The built-in starter bank is generated locally and deterministically: eight original melodic one-shots and eight distinct drum/percussion sounds. It requires no network access or third-party sample assets.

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

- 16 patterns, 16 steps per pattern; the same 16 pads are used for performance and step entry.
- With playback stopped, WRITE toggles step-entry mode. The selected sound is the track; the numbered pads represent the 16 steps.
- With playback running, WRITE arms live recording. Pressing a populated sound pad plays it immediately and queues a note into the active pattern. Recording is additive: existing steps are not erased.
- Live note capture and step scheduling are handled by the native sample-clocked audio callback, not UI timers. The recording quantise setting supports 1/16, 1/8, and 1/4 note grids; default is 1/16.
- Swing is a continuous 0–45% timing adjustment, default 0%. Alternating step durations are lengthened/shortened in pairs while preserving the pair's average duration.
- Pattern chaining supports an ordered list of up to 128 pattern entries. Patterns may be repeated in the chain; the chain loops until playback is stopped. An empty chain preserves single-pattern playback.
- Pattern steps, quantise setting, swing, chain, and parameter locks are saved in the version-3 project format. Version-1 and version-2 projects remain importable with default parameter-lock data.
- Parameter locks are stored per pattern, sound track, and step. In stopped WRITE mode, long-press an enabled step to open its lock editor. Adjust the selected sound with the existing TONE, FILTER, or TRIM controls, then choose which current values that step should override: pitch, volume, filter cutoff, filter resonance, trim start, and/or trim length.
- Locked values are applied only to the voice triggered by that pattern step; other steps and live pad playing continue to use the sound's normal settings. A step's locks are cleared when its note is removed, can be cleared independently in the lock editor, and are included when copying a pattern.
- A sample-frame-based master clock schedules notes, effect events, parameter locks, swing, and chain transitions in the native audio engine.

## Voice management

A four-voice shared pool is a provisional hypothesis, not a confirmed hardware specification. Voice count, allocation, stealing order, and stop behavior remain research items.

## Performance recording and projects

- Capture the app's internal final output, not microphone or speaker loopback.
- Recording must not interrupt playback or introduce noticeable latency.
- Save performance recordings locally as MP3 after stopping capture; encoder licensing and integration require review.
- Projects preserve editable state, samples, patterns, tempo, swing, parameter locks, and settings.
- Projects and rendered performance recordings are separate local assets.

## Sample management — first implementation

- The SAMPLES control lists all 16 pads, their melodic/drum role, and each loaded sample's duration.
- Selecting a pad exposes clear, replace-from-audio, and microphone-resample actions.
- The instrument status and sample manager show total shared sample memory used out of 40 seconds.
- The 40-second budget is calculated as duration normalized to 48 kHz-equivalent frames, so samples at different source rates consume memory according to duration rather than raw frame count.
- Audio import and microphone sampling are rejected before replacing a pad if the resulting project would exceed the shared limit. Existing samples on the target pad are excluded from the capacity calculation because replacement releases that sample.
- Project import and save validation use the same duration-normalized accounting. Sample changes continue to trigger the existing project autosave.
- The current implementation stores sample buffers in app memory and the autosaved project file; it does not yet maintain a separate sample-library browser or sample-file cache.
- The factory starter bank is synthesized deterministically at reset/first launch. It is an original sound set, not a recording or emulation of the PO-33 factory samples.

## Local project persistence — first implementation

- Projects are stored in the app's private on-device `filesDir/projects` directory; no backend or account is involved.
- The versioned `.pd24` binary project format stores all 16 sample buffers and their sample rates, all per-pad Tone/Filter/Trim values, the complete 16 × 16 × 16 note-step matrix, the 16 × 16 effect-event matrix, per-step parameter locks, tempo, selected pad/pattern, and Overlap/Retrigger preference.
- A rolling `autosave.pd24` recovery file is updated after edits and when the app pauses. Startup restores this working session instead of regenerating the starter bank.
- Named projects can be saved and loaded from the PROJECTS menu. Loading replaces the current working session; the loaded project is then autosaved as the active session.
- Project writes use a temporary file and backup/rename replacement so an interrupted write is less likely to destroy the previous saved version.
- The initial project format enforces the planned approximately 40-second shared sample-memory limit. Project files remain separate from future MP3 performance renders.
- Project export uses Android Storage Access Framework (`ACTION_CREATE_DOCUMENT`) to write the same versioned `.pd24` format to a user-selected destination, such as Downloads or cloud-backed document providers. Export is independent of app-private named saves.
- Project import uses `ACTION_OPEN_DOCUMENT`, validates the complete file and sample-memory limit before changing the active session, then asks the user to confirm replacement. The previous working session is autosaved before applying the imported snapshot; the imported project becomes the active autosaved session.
- Export/import run off the UI thread and do not require broad storage permissions. Project files can be copied or shared like other documents.
- Project deletion/renaming UX remains future work.

## Explicitly deferred

MIDI and external synchronization are out of scope for the initial release and may be revisited later.
