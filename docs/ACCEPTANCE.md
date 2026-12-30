# Verification and acceptance

This is a development implementation. Do not mark issues complete until their
required Android and listening checks are recorded. No user audio has been
provided to this workspace. Tests generate nonmusical signals locally.

## Automated checks

- JVM tests: timeline math, sample envelopes, crossfade gain/counts, truncated final
  loops, effective-end propagation, cycle/conflict rejection, saved model round-trip,
  history, sleep deadlines, speech reduction/restore, renderer seek/chunk parity,
  WAV sample parity and cancellation/size limits.
- Android instrumentation: real codec decode, waveform samples, AtomicFile session
  round-trip, audio-inclusive archive restore, AudioTrack clock, pause/resume and
  progression in a foreground service with the screen off. Tests require an online
  emulator/device and do not prove subjective audio quality.
- Required build checks: `./gradlew check assembleDebug assembleDebugAndroidTest`.
- Cloud run (2026-12-29): 78 JVM tests passed, zero failed/skipped. The full
  `check assembleDebug assembleDebugAndroidTest` invocation passed, including
  ktlint and Android lint. Both app and instrumentation APKs were built.
- Instrumented tests: **2 compiled, 0 executed**. The API 36 x86_64 software
  emulator reached ADB but did not finish Android startup. Installing the APK
  failed with `cmd: Can't find service: package`. `/dev/kvm` is unavailable on
  this machine. Shell/log requests also failed to establish readiness. The
  emulator was stopped; no device or screen-off check is claimed passed.
- Lint warnings remain for inherited target/dependency pins, a resource-folder
  convention, optional KTX spellings and cache-space reporting. No lint errors.
- `scripts/cloud-setup.sh` was executed successfully against the prepared machine.
  A clean new-machine restoration and production signing have not been tested.

## Initial three-file acceptance (pending supplied recordings and physical device)

1. Import meditation, white noise and background audio via the system document picker.
2. Set a custom session duration. Meditation: once. Noise: until session end at 30%.
   Background: until session end at 40%.
3. Test independent 500 ms fade-in and 600 ms fade-out, plus each disabled separately.
4. Background volume change: After meditation ends, delay 0, target 100%, custom
   transition duration. Noise change: After meditation ends, delay 60000 ms, target
   80%, independent custom transition.
5. Pause during a ramp and near a loop boundary; wait; resume. Confirm timing and
   loop continuity remain relative to the paused session clock.
6. Confirm the chosen session end truncates every track and final fade ends there.
7. Save, force-stop/reopen, open the session and compare every setting and file grant.
8. Export WAV to a chosen filename/destination; compare transition positions,
   lengths and levels with playback. Play the result in Musicolet.

## Additional device checks

- A/B precision including ms, long-source waveform zoom/pan and handle dragging.
- Fixed total plays vs additional repeats; custom duration with a partial final play;
  loops with 0 ms crossfade and with overlap; both fade repetition policies.
- Timer 15/30/60/custom, changing/canceling, 0 ms stop, pre-deadline fade, invalid
  fade longer than remaining time, earlier session end, pause/countdown and fixed
  clock-time behavior (including resuming after deadline).
- Previews of loop boundaries, fades, scheduled changes and end transitions;
  verify the main position and saved draft are untouched.
- Bookmarks/notes, source-vs-session labels, jump/audition, selection and event use.
- Undo/redo each edit and removed tracks; slider gesture coalescing; session duplicate
  preserves the original and settings persist across process restart.
- Restore settings-only with lost grants; restore included audio; conflicting names;
  reject traversal/duplicate entries, oversized archives and malformed documents.
- Missing file/revoked permission, replacement with a shorter source, clear validation
  of selection/bookmark/automation changes; originals remain byte-identical.
- Speech detection calibration, relative reduction during volume ramps, attack/release,
  silence/music/noise false triggers; compare export and live playback.
- Real device: lock screen, Home, notification pause/resume/stop, focus interruption,
  headset removal, Bluetooth route change, denied notifications, OEM battery policies,
  long-session clock drift, final fades, cancellation/low-storage/export errors.

## Release gate

Keep the development issues open for unverified behavior. A development APK/draft
release is for testing and is not production acceptance. A stable signed release
requires the physical-device pass and the supplied-recording scenario. Configure
signing securely in GitHub environment secrets; never commit keys or passwords.

The final regression test covers a duration cutoff inside an overlapping crossfade: both voices receive the final per-track fade. The initial hosted GitHub CI run also passed lint, JVM tests and APK assembly/upload; later branch updates run CI again.

## Guided mixer update (#12)

The UI now has one playback/editing workspace, My mix. Audio library preserves
older Soundboard files and adds their name, URI and volume to session tracks.
A six-page first-use tutorial and docs/USER-GUIDE.md explain trimming, independent
fades, repeat choices, after-audio volume changes, saving, previews and export.

The JVM suite now contains 84 tests, including exact time-entry round-trips,
invalid input, preserved library metadata and human-readable after-end schedules.
The former timing/rendering tests remain in place. Android UI interactions and
physical audio have not been executed in this cloud machine.

On the phone, verify:

- First launch shows the tour; Skip/Finish persists, and ? reopens it.
- The navigation drawer has My mix and Audio library, with no independent
  Soundboard playback screen. Older library sounds can be added to My mix.
- Trim accepts 0:15.250 to 0:45.000, waveform handles and numeric ms entry.
  Listen to selection auditions the draft; closing stops that preview.
- Fades accepts 500 ms in and 600 ms out separately, and the envelope responds.
- Volume changes: Background waits for Meditation, delay zero, target 100%,
  transition 15 seconds. Noise waits one further minute and rises to 80%.
- Save only persists for the next play. Save & play restarts the same mix and
  applies the edits. Main-screen volume sliders still change the live mix.
- Stop/Pause, timers, bookmarks, undo/redo and backups remain accessible, and
  existing session documents are retained without a migration/reset.
