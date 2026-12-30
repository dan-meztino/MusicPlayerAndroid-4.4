// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                         DIALOGS
// ════════════════════════════════════════════════════════════════════════════════════════════════
// The popups. Actions never build UI; they describe a popup with a DialogSpec and the screen shows it.
// (This is the Android twin of ui/dialogs.py: message, confirm, ask text, pick one, pick many.)

package com.example.musicplayer4.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** A description of a popup. */
sealed class DialogSpec {
    data class Message(val title: String, val text: String) : DialogSpec()
    data class Confirm(val title: String, val text: String, val onYes: () -> Unit, val onNo: () -> Unit = {}) : DialogSpec()
    data class TextInput(val title: String, val label: String, val initial: String, val onOk: (String) -> Unit) : DialogSpec()
    /** Type a new value or tap an existing one (artist / album / genre). */
    data class PickOrEnter(val title: String, val label: String, val options: List<String>, val onOk: (String) -> Unit) : DialogSpec()
    data class Choice(val title: String, val options: List<String>, val onPick: (String) -> Unit) : DialogSpec()
    data class Multi(val title: String, val options: List<String>, val preselected: Set<String>, val onOk: (List<String>) -> Unit) : DialogSpec()
    /** Minutes; empty field = no limit. */
    data class DurationRange(val minMinutes: Double?, val maxMinutes: Double?, val onOk: (Double?, Double?) -> Unit) : DialogSpec()
}

/** Shows [spec] (if any). [onDismiss] must clear it; it is called BEFORE a callback runs so callbacks can open another popup. */
@Composable
fun AppDialogs(spec: DialogSpec?, onDismiss: () -> Unit) {
    when (spec) {
        null -> Unit

        is DialogSpec.Message -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(spec.title) },
            text = { Text(spec.text) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
        )

        is DialogSpec.Confirm -> AlertDialog(
            onDismissRequest = { onDismiss(); spec.onNo() },                      // tapping outside counts as "No"
            title = { Text(spec.title) },
            text = { Text(spec.text) },
            confirmButton = { TextButton(onClick = { onDismiss(); spec.onYes() }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { onDismiss(); spec.onNo() }) { Text("No") } },
        )

        is DialogSpec.TextInput -> {
            var text by remember(spec) { mutableStateOf(spec.initial) }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(spec.title) },
                text = { OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(spec.label) }, singleLine = true) },
                confirmButton = { TextButton(onClick = { onDismiss(); spec.onOk(text.trim()) }) { Text("OK") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }

        is DialogSpec.PickOrEnter -> {
            var text by remember(spec) { mutableStateOf("") }
            val matches = remember(text, spec) { spec.options.filter { text.isBlank() || it.contains(text.trim(), ignoreCase = true) } }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(spec.title) },
                text = {
                    Column {
                        OutlinedTextField(value = text, onValueChange = { text = it }, label = { Text(spec.label) }, singleLine = true)
                        if (matches.isNotEmpty()) {
                            Text(if (text.isBlank()) "Or tap an existing one:" else "Existing matches:",
                                modifier = Modifier.padding(top = 12.dp, bottom = 4.dp), style = androidx.compose.material3.MaterialTheme.typography.labelMedium)
                            LazyColumn(Modifier.heightIn(max = 220.dp)) {
                                items(matches) { m -> Text(m, Modifier.fillMaxWidth().clickable { text = m }.padding(vertical = 10.dp)) }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { onDismiss(); spec.onOk(text.trim()) }) { Text("OK") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }

        is DialogSpec.Choice -> AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(spec.title) },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(spec.options) { option ->
                        Text(option, Modifier.fillMaxWidth().clickable { onDismiss(); spec.onPick(option) }.padding(vertical = 12.dp))
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        )

        is DialogSpec.Multi -> {
            val chosen: SnapshotStateList<String> = remember(spec) { mutableStateListOf<String>().apply { addAll(spec.preselected) } }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(spec.title) },
                text = {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(spec.options) { option ->
                            Row(
                                Modifier.fillMaxWidth().clickable { if (option in chosen) chosen.remove(option) else chosen.add(option) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = option in chosen, onCheckedChange = { if (it) chosen.add(option) else chosen.remove(option) })
                                Text(option)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { onDismiss(); spec.onOk(spec.options.filter { it in chosen }) }) { Text("OK") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }

        is DialogSpec.DurationRange -> {
            var low by remember(spec) { mutableStateOf(spec.minMinutes?.let { "%g".format(it) } ?: "") }
            var high by remember(spec) { mutableStateOf(spec.maxMinutes?.let { "%g".format(it) } ?: "") }
            AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text("Filter by duration") },
                text = {
                    Column {
                        OutlinedTextField(low, { low = it }, label = { Text("Longer than (minutes, empty = any)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                        OutlinedTextField(high, { high = it }, label = { Text("Shorter than (minutes, empty = any)") }, singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.padding(top = 8.dp))
                    }
                },
                confirmButton = { TextButton(onClick = { onDismiss(); spec.onOk(low.toDoubleOrNull(), high.toDoubleOrNull()) }) { Text("OK") } },
                dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
            )
        }
    }
}
