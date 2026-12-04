# Effects Engine — Implementation Plan

## Reference interaction

The PO-33 reference workflow is: hold FX and press a numbered key (1–16). The Android adaptation uses a latched FX control: tap FX, then tap a numbered pad. The pad number selects the effect. This is a touchscreen adaptation of the same control combination, not a separate effect-selection screen.

When WRITE is enabled, an effect action is intended to be stored in the active pattern. Pattern effect storage and playback are part of the effects/sequencer integration milestone; do not imply they are implemented until tested.

## Effect map

| Key | Effect |
|---:|---|
| 1 | Loop 16 |
| 2 | Loop 12 |
| 3 | Loop short |
| 4 | Loop shorter |
| 5 | Unison |
| 6 | Unison low |
| 7 | Octave up |
| 8 | Octave down |
| 9 | Stutter 4 |
| 10 | Stutter 3 |
| 11 | Scratch |
| 12 | Scratch fast |
| 13 | 6/8 quantise |
| 14 | Retrigger pattern |
| 15 | Reverse (implemented: reverses the next triggered pad voice) |
| 16 | No effect |

Names and numbering follow the PO-33 guide. Exact DSP behavior and timing are not fully specified by the public guide; avoid claiming bit-for-bit hardware emulation.

## Audio architecture

- Effects operate on the shared mixed signal after voice summing and before the final safety limiter, unless an effect's behavior requires a documented exception.
- The audio callback remains real-time safe: no file I/O, locks, heap allocation, or blocking calls.
- UI/JNI sends compact atomic commands to the audio engine. The callback consumes commands at audio-block or sample boundaries.
- Reuse fixed-size buffers allocated before playback. Keep effect state owned by the audio callback.
- Keep the existing voice pool, per-pad Tone/Filter/Trim, slice triggers, and Overlap/Retrigger behavior intact.
- The limiter remains the final stage in the output path.
- Sequencer effect events must be sample-clocked by the same native sequencer clock, not UI timers.

## Delivery stages

1. **Framework and routing:** effect IDs, selection/trigger command path, fixed-memory DSP interface, FX pad interaction, and clear/no-effect behavior. No unimplemented effect should appear to work. **Complete:** key 16 maps to native dry state (0); key 15 reverses the next triggered sample voice, including sequencer-triggered voices.
2. **First DSP group:** implement and phone-test a small group with well-defined behavior before expanding. Validate live pad playback, sequencer playback, rapid retriggers, and audio continuity.
3. **Pattern integration:** store effect events per pattern/step when WRITE is active; replay them at the correct sample-clocked step. Copying a pattern must eventually include effect events.
4. **Remaining effects:** implement in small groups, preserving the 16-key mapping and testing each group on-device.

## Initial acceptance checks

- FX control arms and visibly indicates effect-key mode.
- Selecting keys 1–15 dispatches the correct effect ID; key 16 clears/cancels the effect state.
- Normal pad selection, SOUND, REC, SLICE, PATTERN, COPY, WRITE, and pad playback still work.
- FX commands do not cause startup sound, clicks, audio dropouts, or changes to unrelated pad parameters.
- Existing Overlap/Retrigger setting remains global and persistent.
- No callback allocations, blocking operations, or locks are introduced.

## Open implementation details

- Determine exact loop lengths, stutter subdivisions, scratch gesture behavior, and effect duration through reference listening/testing where possible.
- Decide which effects are momentary versus step/pattern events based on observed PO-33 behavior.
- The current app has no persisted project format or effect-event matrix. Pattern effect storage must be designed alongside the sequencer changes, not bolted onto the current boolean step matrix without a migration plan.
