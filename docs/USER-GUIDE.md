# Your first AudioSleep mix

Use **My mix** for both playback and editing. Earlier builds had an independent
Soundboard player: changing a session did not change that player's audio. The
Soundboard destination is now **Audio library**, where your existing file references
and names are preserved. Add those sounds to My mix to use trimming and schedules.

Tap **?** in My mix for the first-use tour. You can replay it anytime, or open
**How to use** in the navigation drawer for the full reference.

## Start with three recordings

1. Tap **Add audio**, then select meditation, white noise and background audio.
   Alternatively use **Audio library → Add to My mix** for older Soundboard files.
2. Set white noise to **30%** and background to **40%** using their card sliders.
   Those sliders change the currently playing mix immediately.
3. Open **Mix settings** using the pencil beside the mix name. Choose any supported
   custom total duration and final fade. Save, then return to My mix.
4. On meditation, tap **Loop → Play once**. On noise and background, choose
   **Until mix ends**. Use **Save only** while preparing the tracks.
5. Tap **Play mix** to hear your setup. Pause freezes the mix clock; Stop rewinds.

## Trim out a beginning or ending

1. Tap **Trim** on the recording you want to change.
2. Drag the waveform's handles, or enter exact **Start · A** and **End · B** positions.
   These are positions in the original file, not times on the mix clock.
3. For example, Start `0:15.250` and End `0:45.000` selects 29.750 seconds beginning
   15.250 seconds into the original recording.
4. Zoom and scroll the waveform for long recordings. Choose **Enter milliseconds
   instead** for raw millisecond entry.
5. Tap **Listen to selection** to audition this draft alone. It pauses the main mix
   and does not change its progress or save settings. Close stops the audition.
6. **Save & play mix** saves the trim and restarts the full mix with it applied.
   **Save only** saves it for the next Play. **Use whole recording** resets the trim.

Original audio files are never cut, moved or overwritten.

## Add independent fades

1. Tap **Fades** on an audio card.
2. Set **Fade in** to `0:00.500` for 500 ms, and **Fade out** to `0:00.600` for 600 ms.
   The durations can differ. Zero disables either fade independently.
3. The envelope picture shows how the selection's gain rises and falls. Fade in +
   fade out must fit the selected range; invalid combinations show an explanation.
4. For loops, choose **Every play** or **First start and final end only**.
5. Use **Preview fade in/out**, then **Save & play mix** to hear the applied mix.

For loop seams, open **Loop → Loop crossfade**. This overlaps adjacent plays and
shortens their total duration. It must fit within half the trimmed range.
Crossfade replaces internal per-play fades so the boundary is not faded twice.

## Increase background audio when meditation ends

Make the change on **Background**, because that is the audio whose volume changes.

1. Tap **Volume changes → Add volume change** on Background.
2. Choose **When → After another audio ends**.
3. Under **Wait for this audio to finish**, choose **Meditation**.
4. Set **Delay after it ends** to `0:00.000`.
5. Set **Target volume** to **100%**.
6. Set **Transition duration** to `0:15.000` for a 15-second gradual rise. Use zero
   for an immediate change.
7. Read the sentence summary, then tap **Add to audio**.
8. Tap **Save & play mix** in the audio editor. Background starts at its initial
   40%, then rises to 100% when meditation finishes.

For white noise, repeat on its card: after Meditation ends, delay `1:00.000`,
target **80%**, and your chosen transition duration. You can add multiple changes.

Meditation must finish before the mix ends. Its trim and repeat settings determine
its effective end, and the trigger follows edits automatically. If meditation loops
until the mix ends, a later volume change cannot fit. Conflicting transitions,
missing references and circular dependencies are explained before playback.

**Preview this change** auditions the transition without saving it or advancing
My mix. Save the draft afterward to include it in playback and export.

## Save, undo and export

- Settings save automatically. Open the **⋮ Mix menu → Saved mixes** to create,
  open, duplicate or delete mixes. Rename using the pencil beside the name.
- **Undo/Redo** are in the Mix menu; a volume-slider gesture is one undo step.
- **⋮ Mix menu → More tools** contains Speech reduction and Sleep timer. A countdown
  freezes with playback; a clock-time timer keeps its deadline. Timers are temporary
  and never shorten exports. Stop cancels the active timer.
- **⋮ Mix menu → Export & backup → Export mix as WAV** renders the saved mix for
  Musicolet. Choose a filename and destination. Progress and cancellation are shown.
- Backups can contain settings only or include original source audio. Settings-only
  backups on another phone may require **⋮ on an audio card → Replace file**.

## Installing a development update

Back up valuable mixes using Export & backup before replacing a development build.
GitHub CI debug builds can use different signing certificates between runs. If Android
reports an incompatible signature, an in-place update is unavailable: retain your
backup before uninstalling/reinstalling, then restore it. Never uninstall first if
there are settings or included audio you need to keep. Production signing is separate.
