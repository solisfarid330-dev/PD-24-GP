# PD-24 GP Integrated Regression Checklist

Run this checklist on a physical Android device after a release-candidate build. Mark each item only after testing it on-device; a successful GitHub Actions build is not a substitute for audio testing.

## Startup and lifecycle
- [ ] Fresh launch starts silently; no sample plays until a pad is triggered.
- [ ] Trigger several pads rapidly; playback remains clean and responsive.
- [ ] Start the sequencer, background the app, then return. If Android stopped the stream, it recovers without duplicate streams or stuck controls.
- [ ] Use STOP AUDIO, wait, and confirm the stream stays stopped; START AUDIO starts it again.
- [ ] Lock/unlock the screen and rotate/resize if supported; controls and audio state remain consistent.
- [ ] Force-stop and relaunch; autosaved project state returns.

## Sampling and sample memory
- [ ] Record a microphone sample, preview it, retry it, and commit it to a pad.
- [ ] Deny microphone permission and confirm the app remains usable; grant it later and retry.
- [ ] Import an audio file and replace a populated pad.
- [ ] Clear a pad; it remains empty after relaunch.
- [ ] Fill memory near the 40-second budget; an over-limit replacement is rejected without losing the old sample.
- [ ] Reset to defaults twice; the same factory sounds return each time.

## Playback, controls, and effects
- [ ] Test Overlap and Retrigger, including repeated hits on one pad while other pads play.
- [ ] Test Tone, Filter, Trim, slice playback, and slider snapping.
- [ ] Test all 16 effects on live pads and stored pattern events.
- [ ] Confirm effect events remain isolated by pattern and copy with pattern content.
- [ ] Confirm parameter locks affect only the intended step and sound; copy and clear locks.

## Sequencer
- [ ] Enter steps, live-record/overdub, and test all three quantise values.
- [ ] Compare swing at 0% and a higher value.
- [ ] Chain multiple patterns, including a repeated pattern.
- [ ] Confirm 6/8 quantise plays all 16 steps.
- [ ] Save and reload the project; steps, effects, locks, chain, swing, and quantise return.

## Projects and performance recording
- [ ] Save/load a named project.
- [ ] Export a project, import it again, and confirm the current session is replaced only after confirmation.
- [ ] Record a performance containing live pads, sequencer notes, and effects; export the MP3 and play it in another app.
- [ ] Cancel the MP3 save picker; the app returns to a usable state.
- [ ] Close the app during normal use and confirm autosave recovery on next launch.

## Release gate
- [ ] No crashes, stuck buttons, unexpected silence, clicks/pops, or sample loss.
- [ ] Re-run the core checks after any audio-engine or persistence change.
