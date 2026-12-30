// ════════════════════════════════════════════════════════════════════════════════════════════════
//                                      BOTTOM PLAYER BAR
// ════════════════════════════════════════════════════════════════════════════════════════════════
// Always visible at the bottom of the main screen: song name, seek bar with times,
// and  shuffle | previous | play/pause | next | loop   plus stop and speed.
// It only DISPLAYS state and calls view-model functions (panels never own logic).

package com.example.musicplayer4.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.musicplayer4.core.LoopMode

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private val speeds = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)

@Composable
fun BottomPlayer(vm: MainViewModel) {
    vm.rev                                                     // redraw when the session changes
    val song = vm.currentSong()
    var dragging by remember { mutableStateOf<Float?>(null) }  // slider position while the finger is down
    val duration = vm.durationMs.coerceAtLeast(1L)
    val shown = dragging ?: vm.positionMs.toFloat()

    Surface(tonalElevation = 3.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {

            // song name and speed
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    song?.title ?: "Nothing playing",
                    style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    val next = speeds[(speeds.indexOf(vm.speed).let { if (it < 0) 1 else it } + 1) % speeds.size]
                    vm.setPlaybackSpeed(next)
                }) { Text("%gx".format(vm.speed)) }
            }

            // seek bar with times
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(clock(shown.toLong()), style = MaterialTheme.typography.labelSmall)
                Slider(
                    value = shown.coerceIn(0f, duration.toFloat()),
                    onValueChange = { dragging = it },
                    onValueChangeFinished = { dragging?.let { vm.seekTo(it.toLong()) }; dragging = null },
                    valueRange = 0f..duration.toFloat(),
                    enabled = song != null,
                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                )
                Text(clock(vm.durationMs), style = MaterialTheme.typography.labelSmall)
            }

            // buttons
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                val on = MaterialTheme.colorScheme.primary
                val off = MaterialTheme.colorScheme.onSurfaceVariant
                IconButton(onClick = { vm.toggleShuffle() }) {
                    Icon(Icons.Default.Shuffle, "Shuffle", tint = if (vm.session.shuffle) on else off)
                }
                IconButton(onClick = { vm.previous() }) { Icon(Icons.Default.SkipPrevious, "Previous") }
                IconButton(onClick = { vm.playPause() }, modifier = Modifier.size(56.dp)) {
                    Icon(if (vm.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "Play / pause", modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = { vm.next() }) { Icon(Icons.Default.SkipNext, "Next") }
                IconButton(onClick = { vm.cycleLoop() }) {
                    when (vm.session.loop) {
                        LoopMode.OFF -> Icon(Icons.Default.Repeat, "Loop off", tint = off)
                        LoopMode.PLAYLIST -> Icon(Icons.Default.Repeat, "Loop playlist", tint = on)
                        LoopMode.SONG -> Icon(Icons.Default.RepeatOne, "Loop song", tint = on)
                    }
                }
                IconButton(onClick = { vm.stopPlayback() }) { Icon(Icons.Default.Stop, "Stop", tint = off) }
            }
        }
    }
}
