package dev.co508.soundboard.session

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

internal data class TutorialLesson(
    val title: String,
    val introduction: String,
    val steps: List<String>,
    val tip: String,
)

internal val mixLessons =
    listOf(
        TutorialLesson(
            "One mix, one Play button",
            "My mix is where you listen AND edit. The old Soundboard is now an Audio library, so there is no second player to change by mistake.",
            listOf(
                "Add your recordings to My mix. Each audio appears as a card with its own volume slider.",
                "Tap Play mix to hear all scheduled audio together. Volume sliders on this screen change the playing mix immediately.",
                "For trims, fades or schedules, open the matching button on an audio card. Save & play mix restarts the mix with your changes. Save only keeps the change for the next Play.",
            ),
            "Your existing Soundboard files are still in Audio library. Add them to My mix without picking the files again.",
        ),
        TutorialLesson(
            "1 · Add and balance your audio",
            "Build your mix with the recordings already on your phone.",
            listOf(
                "Tap Add audio, then select meditation, white noise and background audio in the Android file picker. You can select several at once.",
                "Or tap Audio library to bring in sounds you added in the older app. Add to mix keeps their names and volume levels.",
                "Set white noise to 30% and background to 40% using their sliders. Tap Mix settings to choose the total duration and optional final fade.",
            ),
            "All times are customizable. Originals are never trimmed or overwritten; your mix stores playback settings.",
        ),
        TutorialLesson(
            "2 · Trim: choose where audio starts and ends",
            "Trimming means playing only a portion of the original recording. Start is A; End is B.",
            listOf(
                "Tap Trim on an audio card. Drag the colored handles on the waveform, or enter exact Start and End times.",
                "Example: Start 0:15.250 and End 0:45.000 plays from 15.250 seconds to 45 seconds. These are positions in the original file, not times on the mix clock.",
                "Use the Zoom slider and Scroll slider for long files. You can switch a time field to exact milliseconds if you prefer.",
                "Tap Listen to selection to hear the draft by itself. Save & play mix commits it and plays the whole mix from the beginning.",
            ),
            "Start must be before End. To undo a trim, tap Use whole recording, or use Undo in My mix.",
        ),
        TutorialLesson(
            "3 · Loop and fade smoothly",
            "Loop repeats the selected Start–End range. Fades gradually raise or lower its volume.",
            listOf(
                "Tap Loop. Choose Play once for meditation, and Until mix ends for continuous noise or background audio.",
                "Other choices are Total plays (3 means the first play plus 2 repeats), or Repeat for a duration. The last play is cut short if needed.",
                "Tap Fades. Fade in 0:00.500 means 500 ms; Fade out 0:00.600 means 600 ms. They are independent. Set either to zero to turn it off.",
                "For looping audio, choose fades on every play or just the first start/final end. Optional Loop crossfade overlaps the end and beginning to smooth the seam.",
                "Preview a fade or loop boundary before saving. These previews pause the main mix without advancing its clock.",
            ),
            "Fade in + Fade out must fit the selected range. A crossfade must be no longer than half that range; it replaces internal per-play fades.",
        ),
        TutorialLesson(
            "4 · Raise X when Y finishes",
            "Create the change on the audio whose volume should change — for example, background audio.",
            listOf(
                "On the background card, tap Volume changes → Add volume change.",
                "Choose When: After another audio ends. Then choose Meditation as the audio to wait for.",
                "Set Delay after it ends to 0:00.000, Target volume to 100%, and Transition duration to 0:15.000 for a 15-second rise. Zero transition changes volume immediately.",
                "Tap Add to audio, then Save & play mix. Meditation plays once; background stays at 40% until meditation ends, then rises to 100% over 15 seconds.",
                "For white noise, add another change: after Meditation ends, delay 1:00.000, target 80%, and your chosen transition duration. Save & play mix again.",
            ),
            "Meditation must finish before the mix ends. Its trim and repeat settings determine when it finishes, so the trigger follows edits automatically. The form explains conflicting or circular changes.",
        ),
        TutorialLesson(
            "5 · Listen, save and export",
            "The Play button and the edits now use the same mix.",
            listOf(
                "Pause freezes the mix clock, loops, fades and scheduled events. Resume continues from there. Stop returns to the beginning and cancels a temporary sleep timer.",
                "Edits are automatically saved. Saved mixes lets you create, open, rename, duplicate or delete mixes. Undo and Redo are in the main menu.",
                "Sleep timer is temporary: presets or a custom countdown pause with playback; a clock-time deadline keeps its deadline. It never changes the exported mix.",
                "Open Export & backup to create a WAV for Musicolet. Export uses the saved mix, including trims, fades, loops and volume changes. Previews and temporary mutes are not exported.",
                "If a recording goes missing, open its ⋮ menu → Replace file. Settings stay with that audio; shorter replacement files may need a new trim.",
            ),
            "Replay this tour anytime from the ? button. The How to use screen has the same step-by-step reference.",
        ),
    )

@Composable
internal fun MixTutorial(onClose: () -> Unit) {
    var page by rememberSaveable { mutableIntStateOf(0) }
    val lesson = mixLessons[page]
    EditorWindow("Your first mix", onClose, footer = {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = {
                if (page ==
                    0
                ) {
                    onClose()
                } else {
                    page--
                }
            }) { Text(if (page == 0) "Skip for now" else "Back") }
            Button(onClick = {
                if (page ==
                    mixLessons.lastIndex
                ) {
                    onClose()
                } else {
                    page++
                }
            }) {
                Text(
                    if (page ==
                        mixLessons.lastIndex
                    ) {
                        "Start mixing"
                    } else {
                        "Next"
                    },
                )
            }
        }
    }) {
        Text("${page + 1} of ${mixLessons.size}", style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(progress = { (page + 1f) / mixLessons.size }, modifier = Modifier.fillMaxWidth())
        TutorialPicture(page)
        Text(lesson.title, style = MaterialTheme.typography.headlineSmall)
        Text(lesson.introduction)
        lesson.steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "${index + 1}",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(step, modifier = Modifier.weight(1f))
            }
        }
        Card { Text(lesson.tip, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(8.dp))
    }
}

/** Silent visual explanation; it does not start playback or change the session. */
@Composable
internal fun TutorialPicture(page: Int) {
    val color = MaterialTheme.colorScheme.primary
    val accent = MaterialTheme.colorScheme.tertiary
    Canvas(Modifier.fillMaxWidth().height(100.dp)) {
        val mid = size.height / 2
        when (page) {
            2 -> {
                repeat(50) { i ->
                    val amplitude = (12 + (i * 17 % 32)).toFloat()
                    val x = size.width * i / 50
                    drawLine(color.copy(alpha = .5f), Offset(x, mid - amplitude), Offset(x, mid + amplitude), 3f)
                }
                listOf(.2f, .8f).forEach { x ->
                    drawLine(accent, Offset(size.width * x, 0f), Offset(size.width * x, size.height), 6f)
                }
            }
            3 -> {
                val p =
                    Path().apply {
                        moveTo(0f, size.height)
                        lineTo(size.width * .2f, 12f)
                        lineTo(size.width * .75f, 12f)
                        lineTo(size.width, size.height)
                    }
                drawPath(p, color, style = Stroke(6f))
            }
            else -> {
                listOf(.3f, .5f, .8f).forEachIndexed { i, end ->
                    val y = size.height * (i + 1) / 4
                    drawLine(color.copy(alpha = .2f), Offset(0f, y), Offset(size.width, y), 10f)
                    drawLine(if (i == 0) accent else color, Offset(0f, y), Offset(size.width * end, y), 10f)
                    drawCircle(color, 9f, Offset(size.width * end, y))
                }
            }
        }
    }
}
