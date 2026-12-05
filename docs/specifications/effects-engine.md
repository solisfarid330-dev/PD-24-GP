# Effects Engine — Complete 16-Key Implementation

## Reference behavior

The PO-33 guide defines the 16-key order and documents that effects are added while playing by holding FX and pressing a numbered key. When WRITE is enabled, those effect actions are saved in the pattern. FX 16 clears saved effects while WRITE is enabled.

The Android adaptation keeps the existing tap-FX-then-pad interaction. The effect command is a performance event, not a persistent global sound preset. When WRITE is enabled, the command is stored at the current native sequencer step and replayed at that step. Outside WRITE mode, it is applied immediately.

Exact internal hardware algorithms and effect durations are not specified by the public guide. Implementations should be musically useful and consistent with the named behavior, but must not be described as bit-for-bit emulation.

## Effect map and behavior targets

| Key | Name | Behavior target |
|---:|---|---|
| 1 | Loop 16 | Capture/repeat a 16-step-length section of the mixed performance |
| 2 | Loop 12 | Capture/repeat a 12-step-length section |
| 3 | Loop short | Short rhythmic loop/repeat |
| 4 | Loop shorter | Very short rhythmic loop/repeat |
| 5 | Unison | Add a second near-unison playback layer for a thicker sound |
| 6 | Unison low | Add a lower unison layer |
| 7 | Octave up | Pitch the active performance up one octave |
| 8 | Octave down | Pitch the active performance down one octave |
| 9 | Stutter 4 | Four-part rhythmic retrigger/stutter |
| 10 | Stutter 3 | Three-part rhythmic retrigger/stutter |
| 11 | Scratch | Short forward/reverse scrub gesture |
| 12 | Scratch fast | Faster scrub gesture |
| 13 | 6/8 quantise | Play all 16 pattern steps across a 6/8-length cycle (12 sixteenth-note durations); do not skip or delete steps |
| 14 | Retrigger pattern | Repeat/retrigger the active pattern according to the effect event |
| 15 | Reverse | Reverse triggered sample playback |
| 16 | No effect | Clear the active effect state; in WRITE mode, clear stored effect events for the pattern |

These are functional behavior targets. Exact durations, loop capture lengths, scratch curves, and retrigger-pattern behavior should be tuned through listening tests. For 6/8 quantise, preserve the complete 16-step pattern and scale each step interval to 0.75 of the normal 4/4 interval, producing a 12-sixteenth-duration cycle.

## Sequencer event model

- Add a 16-pattern × 16-step effect-event matrix, separate from the existing 16-track note-step matrix.
- Store effect key 1–15 as an event at the current native sequencer step when WRITE is active.
- FX 16 in WRITE mode clears the active pattern's effect-event lane.
- During playback, consume effect events at the same sample-clock boundary as note steps.
- Effect events must not depend on UI polling or Handler timers.
- Pattern selection changes the active effect-event lane along with the note matrix.
- Pattern copy must copy both note steps and effect events.
- Outside WRITE mode, FX commands are live performance commands and must not silently alter stored pattern data.

## Audio architecture and real-time safety

- Keep the single Oboe output stream and existing 32-voice shared pool.
- Effects must work with live pad triggers and sequencer-triggered voices.
- Preserve per-pad Tone, Filter, Trim, drum slicing, and global Overlap/Retrigger behavior.
- Use fixed-size buffers and callback-owned DSP state allocated before audio playback.
- No file I/O, mutex acquisition, heap allocation, or blocking work in the audio callback.
- Place shared-output effects after voice summing and before the final safety limiter unless a specific effect requires voice-level processing.
- Keep effect state transitions click-safe; avoid resetting delay/loop buffers abruptly.
- The final limiter remains the last processing stage.

## Full milestone acceptance criteria

1. All 16 keys have real, audible or sequencer-functional behavior; no key is merely a label or selection placeholder.
2. FX 16 restores dry playback and clears stored effect events when used in WRITE mode.
3. Live effects work while pads are played manually.
4. Stored effects replay at the correct sequencer step and tempo.
5. Pattern switching and copying preserve the correct effect events.
6. Existing sampler, slicing, Tone, Filter, Trim, sample import, microphone sampling, and Overlap/Retrigger behavior remain intact.
7. No startup sound, audio dropouts, clicks, callback allocations, blocking operations, or callback locks are introduced.
8. Phone testing covers each effect, rapid effect changes, empty patterns, multiple simultaneous pads, and pattern transitions.

## Implementation note

The 16 effects are not all the same kind of DSP. Keys 1–12 and 15 primarily affect audio playback; keys 13–14 also alter rhythmic/sequencer behavior. They must share one event/routing model without forcing every effect into the same DSP algorithm.


## Pattern effect event behaviour (refinement)
- In WRITE mode, selecting an effect stores it at the current sequencer playhead step. If the sequencer is stopped, the event is stored at step 1.
- Storing a pattern effect must not immediately change the live/global effect. It becomes active when playback reaches its stored step.
- An effect event remains active for subsequent steps until another effect event changes it. At the start of each pattern cycle, playback resets to dry unless that pattern has an event at step 1.
- Switching patterns restarts their playhead at step 1 and resets the active effect to dry before that pattern's own events are encountered.
- FX 16 clears all stored effect events in the current pattern. Outside WRITE mode it selects dry playback immediately.
