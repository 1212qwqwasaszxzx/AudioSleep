package dev.co508.soundboard.session

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun TimeField(
    label: String,
    value: Long,
    onChange: (Long) -> Unit,
) {
    var milliseconds by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var raw by remember { mutableStateOf(editTime(value)) }
    LaunchedEffect(value, milliseconds) {
        if (!focused) raw = if (milliseconds) value.takeIf { it >= 0 }?.toString().orEmpty() else editTime(value)
    }
    Column {
        OutlinedTextField(
            raw,
            {
                raw = it
                onChange(
                    if (milliseconds) {
                        it.toLongOrNull()?.takeIf { n -> n in 0..604_800_000 } ?: -1
                    } else {
                        parseMixTime(it)
                            ?: -1
                    },
                )
            },
            label = { Text(label) },
            singleLine = true,
            supportingText = {
                Text(
                    if (milliseconds) {
                        "Exact milliseconds · 1000 ms = 1 second"
                    } else {
                        "Minutes:seconds.milliseconds · e.g. 0:15.500"
                    },
                )
            },
            isError = value < 0,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (milliseconds) KeyboardType.Number else KeyboardType.Text,
                ),
            modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
        )
        FilterChip(selected = milliseconds, onClick = {
            milliseconds = !milliseconds
            raw = if (milliseconds) value.takeIf { it >= 0 }?.toString().orEmpty() else editTime(value)
        }, label = { Text(if (milliseconds) "Milliseconds" else "Enter milliseconds instead") })
    }
}

@Composable
internal fun ChoiceField(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    choose: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        OutlinedCard(Modifier.fillMaxWidth().clickable { expanded = true }) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(selected, modifier = Modifier.weight(1f))
                Icon(Icons.Default.ExpandMore, "Choose $label")
            }
        }
        DropdownMenu(expanded, { expanded = false }) {
            options.forEach { (id, name) ->
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    expanded = false
                    choose(id)
                })
            }
        }
    }
}

@Composable
internal fun ExpandableSection(
    title: String,
    subtitle: String = "",
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable {
                    expanded = !expanded
                }.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                if (expanded) "Collapse $title" else "Expand $title",
            )
        }
        if (expanded) {
            Column(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}
