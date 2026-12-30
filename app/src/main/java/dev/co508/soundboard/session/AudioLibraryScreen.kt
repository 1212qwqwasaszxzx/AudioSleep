package dev.co508.soundboard.session

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.co508.soundboard.SoundboardApp
import dev.co508.soundboard.data.SoundLibrary
import dev.co508.soundboard.ui.components.DrawerScaffold

/** Legacy files stay intact; library selection now feeds the one session playback engine. */
@Composable
fun AudioLibraryScreen(
    onOpenDrawer: () -> Unit,
    onOpenMix: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as SoundboardApp
    val library by remember { app.repository.library }.collectAsStateWithLifecycle(SoundLibrary())
    val current by app.sessions.session.collectAsStateWithLifecycle()
    val busy by app.sessions.busy.collectAsStateWithLifecycle()
    DrawerScaffold(onOpenDrawer = onOpenDrawer, title = { Text("Audio library") }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Your Soundboard files are safe", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Add them to My mix to trim, fade, loop and play them together. Playback and editing now happen in the same place.",
                )
                if (library.sounds.isNotEmpty()) {
                    Button(
                        onClick = {
                            app.sessions.importLibrary(library.sounds)
                            onOpenMix()
                        },
                        enabled =
                            busy == null,
                    ) { Text("Add all to My mix") }
                } else {
                    Text(
                        "No older Soundboard files found. Use Add audio in My mix to choose recordings from your phone.",
                    )
                }
                TextButton(onClick = onOpenMix) { Text("Go to My mix") }
            }
            items(library.sounds, key = { it.id }) { sound ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(sound.name, style = MaterialTheme.typography.titleMedium)
                        val added = current.tracks.any { it.uri == sound.uri }
                        TextButton(
                            onClick = {
                                app.sessions.importLibrary(listOf(sound))
                                onOpenMix()
                            },
                            enabled =
                                !added && busy == null,
                        ) { Text(if (added) "Already in My mix" else "Add to My mix") }
                    }
                }
            }
        }
    }
}
