# AudioSleep

Start here: [first-mix tutorial](docs/USER-GUIDE.md). The same six-step guide opens
on first use and can be replayed with **?**. Trim, Loop, Fades and Volume changes
now open focused editors directly from each audio card.

An offline Android mixer for local audio, derived from
[Soundboard by 508.dev](https://github.com/508-dev/soundboard). GPL-3.0; see
[LICENSE](LICENSE), [NOTICE](NOTICE.md) and the retained in-app attribution.
No account, telemetry, network permission, chapters or panning.

**Development snapshot, not an accepted production release.** The implementation
connects session controls to real rendering and storage. Passing host tests does
not establish audio quality, physical-device background reliability, or completion
of the user's acceptance scenario. Track remaining verification in the
[roadmap](docs/ROADMAP.md) and [GitHub issues](https://github.com/1212qwqwasaszxzx/AudioSleep/issues).

## Implemented behavior

- Multiple SAF file imports; read-only references to originals, independent track
  volume, master volume and linked stereo peak protection. My mix is the single playback/editing workspace. Older Soundboard files remain
  in Audio library and can be added without picking them again.
- Named sessions with custom H:M:S duration and final fade, create/open/rename/delete,
  duplication, track order, atomic JSON storage, automatic saves and undo/redo.
- Zoomable waveform with A/B handles and source-time bookmark markers; exact ms
  selection, notes, named bookmarks, and bookmark-based selections/volume events.
- Once, total plays (including the first), custom repeat duration, or until session
  end. Partial final iterations stop at the boundary. Independent 0-ms-disable
  fades, every-play/outer-edge modes, and complementary linear loop crossfades.
- Delayed/session-time/after-audio starts; multiple immediate/ramped volume changes;
  dynamic effective-end triggers; cycle, overlap and range validation.
- Shared sample clock, pause/resume, notification transport and foreground service;
  route-loss pause and centralized focus handling. Per-track mute keeps its timing
  aligned with the session. “Play audio only” auditions the selected source range.
- Speech-controlled reduction on selected backgrounds, relative to their scheduled
  gain, with configurable amount, threshold, attack and release.
- Short transition previews using draft settings and a separate clock; the main
  session stays paused without saving the draft or advancing its timeline.
- Temporary countdown/clock-time sleep timers, presets, edit/cancel, remaining time
  and a fade ending at the deadline. Countdown pauses; clock-time deadlines do not.
- Missing-file replacement preserves settings and reports selections, bookmarks,
  fades and events that need adjustment. Backups support settings-only or included
  audio; restore reconnects included sources and renames conflicting sessions.
- Streaming 48 kHz stereo PCM16 WAV export to the system-chosen filename/destination,
  with progress/cancellation and errors. The same PCM renderer handles playback
  and export, including envelopes, overlap, automation, speech reduction and limiter.
  Temporary sleep timers and live audition mutes are excluded from exports.

## Build and develop

Android 8.0+ (API 26); compile SDK 37.0, target 36; JDK 25; Gradle wrapper 9.4.1.
Kotlin/Compose, one Android module, no server. Use the existing checkout; a cloud
workspace already provides isolation and does not need another worktree.

In Android Studio, open this directory and install the required SDK/JDK. CLI:

```sh
export ANDROID_HOME=/path/to/android-sdk
export JAVA_HOME=/path/to/jdk-25
./gradlew ktlintCheck testDebugUnitTest lintDebug assembleDebug
./gradlew installDebug
adb shell am start -n io.github.audiosleep.mixer.debug/dev.co508.soundboard.MainActivity
```

In the Codex Linux environment:

```sh
bash scripts/cloud-setup.sh
source /workspace/toolchains/activate.sh
./gradlew check assembleDebug assembleDebugAndroidTest --max-workers=3
```

The cloud setup installs checksum-verified tools under `/workspace/toolchains`,
uses inherited proxy routes/system CA trust, accepts SDK development licenses,
and does not configure production signing. APK:
`app/build/outputs/apk/debug/app-debug.apk`. Debug signing is for development;
keep production keystores/passwords outside Git. See [tooling](docs/tooling.md).

With a connected device, run `./gradlew connectedDebugAndroidTest`. Instrumented
checks exercise codecs, storage/backup and the actual AudioTrack clock/foreground
service with a nonmusical fixture. See [acceptance checks](docs/ACCEPTANCE.md) for
physical-device and listening checks. No audio recordings are bundled.

## Operation and limits

- Edits stop and rewind playback; track/master volume sliders apply live. Slider
  gestures group into one undo step. Stop/restart cancels the temporary sleep timer.
  Pause retains positions, queued audio, fades, loop counts and countdown progress.
- Crossfade must fit within half the selected range (at most two overlapping
  voices). At internal loop boundaries it replaces per-play fades, avoiding double
  attenuation. Fade-in + fade-out must fit the selected and effective ranges.
- The speech detector uses 20 ms energy/zero-crossing windows on a designated
  voice stem. It is not language recognition; music/noise in that stem can trigger
  reduction. Listen and calibrate the threshold for the supplied recordings.
- Original files are never overwritten. Android codecs support common mono/stereo
  formats; unsupported/multichannel files report errors. Decoded sources use a
  bounded read cache and temporary PCM files; allow sufficient free disk space.
- Safety bounds: session/source duration up to seven days, 128 tracks, 2 MiB session
  JSON, 2 GiB decoded/source archive entry, 4 GiB total restored audio. Standard
  RIFF WAV exports must remain below 4 GiB (roughly 6 h 12 min at 48 kHz stereo).
  Longer-session compressed/RF64 export is not implemented.
- Transition previews do not alter main progress. A clock-time timer can expire
  while paused; resuming after its deadline stops immediately. The earlier of the
  saved session end and temporary timer wins. Temporary timers are not saved.
- Settings-only backups retain references; permissions do not transfer to another
  installation. Use Replace file if a source cannot be accessed. Included-audio
  restore copies only explicitly archived audio into app-private storage.
- Session history is bounded to 100 editing steps. Undo references retain source
  grants; originals are not deleted when a track/session is removed.

## Verification status

Host tests cover the meditation schedule, 500/600 ms fades, selections, repeat
limits, crossfade boundaries, gain transitions, ducking, timers, history,
serialization, cancellation, RIFF limits and exact playback-renderer/WAV sample
parity. See [the verification record](docs/ACCEPTANCE.md) for current run results.
Physical-device listening, OEM battery behavior, real output changes, Musicolet
playback and the acceptance run using the user's three recordings remain release
requirements. A UI control alone is not evidence of a completed feature.

Upstream's original documentation and release/store claims are retained in
[UPSTREAM-README](docs/UPSTREAM-README.md). Its automated publishing jobs are
archived under `docs/upstream-workflows/`; they are inactive in this fork.
