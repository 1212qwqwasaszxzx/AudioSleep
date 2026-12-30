package dev.co508.soundboard.ui.help

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.co508.soundboard.session.ExpandableSection
import dev.co508.soundboard.session.MixTutorial
import dev.co508.soundboard.session.mixLessons
import dev.co508.soundboard.ui.components.DrawerScaffold

@Composable
fun HowToUseScreen(
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tutorial by remember { mutableStateOf(false) }
    DrawerScaffold(onOpenDrawer = onOpenDrawer, modifier = modifier, title = { Text("How to use") }) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Make your first mix", style = MaterialTheme.typography.headlineSmall)
            Text("A guide to trimming, looping, fading and making one recording react to another.")
            Button(onClick = { tutorial = true }) { Text("Start step-by-step tutorial") }
            mixLessons.forEach { lesson ->
                ExpandableSection(lesson.title, lesson.introduction) {
                    lesson.steps.forEachIndexed { index, step -> Text("${index + 1}. $step") }
                    Text(lesson.tip, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
    if (tutorial) MixTutorial { tutorial = false }
}
