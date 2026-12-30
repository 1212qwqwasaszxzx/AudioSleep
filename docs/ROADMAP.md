# AudioSleep implementation roadmap

AudioSleep is a GPL-3.0 derivative of [508-dev/soundboard](https://github.com/508-dev/soundboard),
imported from `9d3989bb627b0fbe4b81b5d6237ff4033a54e09a`. Upstream's license,
source notices, About and dependency attribution remain in this repository.

## Architecture and sequence

Upstream has a single Compose module, independent ExoPlayers, SAF references,
DataStore and a notification service. That board remains available. A new session
workspace will use immutable, serializable session documents and a deterministic
PCM renderer shared by preview and WAV export. Independent ExoPlayer clocks cannot
guarantee matching overlap, clipping protection and offline export. The session
renderer is a separate engine; upstream ExoPlayers stay main-thread-only.

1. **Timeline and editing domain:** millisecond A–B ranges, repeat policies,
   overlap-aware duration, independent fades, event dependency graph, automation,
   session clock and sleep deadlines, bookmarks, undo/redo. Pure unit tests first.
2. **Audio pipeline:** decode picked SAF files into a bounded disk cache, resample
   to stereo PCM, render overlapping voices and gain envelopes, master/clipping
   protection, speech-controlled reduction. Use the same renderer for AudioTrack
   playback and lossless PCM WAV export (Musicolet compatible).
3. **Session workspace:** explicit transport, session CRUD/duplication, atomic
   persistence, file imports/replacement, track editors and waveform selections.
4. **Advanced tools:** multiple automation events, dependency validation, bookmarks,
   transition previews isolated from transport, undo/redo, ZIP backup/restore with
   optional audio and safe conflict handling, temporary sleep timers.
5. **Android acceptance and release:** notification transport, focus and output
   changes, foreground/screen-off tests on device, export comparison, installable
   APK and release notes. Production signing stays outside Git.

## Required coverage (all remain in scope)

| Feature group | Acceptance requirements |
| --- | --- |
| Local mixing | Multi-import, independent playback/gain, master gain, clipping protection, non-destructive edits, foreground service and notification controls |
| Selection/repeats | Zoomable waveform and draggable A/B; exact ms; once, total plays, repeat-duration, until session; partial last iteration |
| Envelopes | Independent 0-ms-disable fade-in/out; every iteration vs outer edges; overlap-aware crossfade; validation and persistence |
| Scheduling | Immediate/delayed/session-time/after-track starts; multiple target/transition events; dynamic effective-end triggers; cycle/conflict validation |
| Speech reduction | Select voice and background targets; detection, adjustable reduction/attack/release relative to automation |
| Clock | Pause freezes media/events; resume, restart, stop; interruption and output-device policy |
| Session end | Custom H:M:S, all tracks truncated, optional final fade |
| Persistence | CRUD, rename, duplicate, order, all settings, notes/bookmarks; survives process restart |
| Replacement | Missing grant/file shown; choose replacement; preserve settings and report invalid selections/bookmarks/events |
| Backup | Settings-only or include sources; restore reconnects included files; missing-file and name-conflict handling |
| Sleep timer | 15/30/60/custom countdown, wall-clock deadline, remaining display, edit/cancel; pre-deadline ms fade; earliest deadline; never alters export |
| Preview | Short loop/fade/automation/end-trigger audition; independent clock and settings |
| History | Undo/redo every session edit including removed tracks and their settings |
| Bookmarks | Exact source time, name/note, waveform markers, jump/edit/delete, set selection/automation; source/session labels |
| Export | Full session parity including ducking, overlap and limiter; progress, cancel, errors, SAF filename/destination |
| Interface | Plain labels, exact numeric values, separate track settings, upcoming-events overview, advanced editors |

Excluded: chapters and panning.

## Timing decisions

All stored times are nonnegative integer milliseconds. Total plays includes the
first play. A loop of range L and overlap X advances by L-X; N total plays lasts
L+(N-1)(L-X). Duration/session-limited final iterations are truncated. Crossfades
use complementary linear gains; at internal boundaries crossfade replaces the
per-iteration fade to avoid multiplying two fade envelopes. Outer fades still
apply, including the truncated final edge. Reject fades whose sum exceeds the
available envelope, crossfade over half the range, duplicate event instants,
overlapping automation transitions and circular end dependencies.

Countdown sleep timers freeze with playback; wall-clock timers retain their
deadline while paused. Resume after a wall-clock deadline stops immediately.
Stop rewinds; restart begins at zero. Temporary timers never enter the saved
session or export. Editing during playback requires stopping/restarting the
render snapshot so exports and live settings cannot silently diverge.

## Verification and release gate

Run ktlint, JVM tests, Android lint and APK assembly. Render tests must inspect
samples at boundaries and compare playback/export processing, rather than merely
checking UI labels. Device tests must cover SAF, simultaneous audio, notification,
focus/route changes, pause, screen-off, and long-session drift. Run the user's
three-file scenario when those files are provided. Do not call unrun device
checks passed; do not close issues based only on controls being present.

GitHub milestones/issues mirror these groups. README and issue updates distinguish
implemented logic, build-verified integration, device-verified behavior and planned
work. Upstream automatic release/store jobs are archived, not active for this fork.

## GitHub tracking

All issues remain open while Android acceptance is pending. The session domain
and renderer have automated JVM coverage; Android controls and services are
implemented and build-verified, with instrumented tests compiled but unrun.

| Issue | Feature group |
| --- | --- |
| [#1](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/1) | Timeline, repeats and event dependencies |
| [#2](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/2) | Shared PCM mixer and WAV export |
| [#3](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/3) | Speech reduction |
| [#4](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/4) | Persistence and history |
| [#5](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/5) | Waveforms, bookmarks and precision editing |
| [#6](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/6) | Schedules and transition previews |
| [#7](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/7) | Session clock and sleep timers |
| [#8](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/8) | Replacement and backups |
| [#9](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/9) | Background, screen-off, focus and routes |
| [#10](https://github.com/1212qwqwasaszxzx/AudioSleep/issues/10) | Supplied recordings, acceptance and release |
