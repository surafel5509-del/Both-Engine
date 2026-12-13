package com.ugse.studio.ui.screens.project

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.AnimationClip
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Keyframe
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.NumberField
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.SliderRow
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.ToggleRow
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.screens.editor.DropdownField
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Animation studio: sprite clips (frame ranges) and transform clips (keyframed
 * tracks). The timeline plays the clip through the same interpolation the
 * runtime uses, so what the scrubber shows is what plays in game.
 */
@Composable
fun AnimationStudioScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val state by editor.state.collectAsState()
    val project = state.project
    val clips = project?.clips ?: emptyList()
    var selectedClip by remember { mutableStateOf<String?>(clips.firstOrNull()?.id) }
    var playing by remember { mutableStateOf(false) }
    var time by remember { mutableStateOf(0f) }
    var creating by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }

    val clip = clips.firstOrNull { it.id == selectedClip } ?: clips.firstOrNull()

    LaunchedEffect(playing, clip?.id, clip?.fps, clip?.speed) {
        if (!playing || clip == null) return@LaunchedEffect
        var last = System.nanoTime()
        while (true) {
            delay(16)
            val now = System.nanoTime()
            val dt = (now - last) / 1_000_000_000f
            last = now
            time += dt * clip.speed
            val duration = durationOf(clip)
            if (duration > 0f && time > duration) {
                if (clip.loop) time -= duration else {
                    time = duration
                    playing = false
                }
            }
        }
    }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Animation studio", style = MaterialTheme.typography.titleMedium)
                Text("${clips.size} clip(s)", style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, "New clip") }
        }
        StatusBar(status)

        if (clips.isEmpty()) {
            EmptyState("No animation clips", "Create a clip to animate sprites or transforms.",
                Icons.Default.PlayArrow) { PrimaryButton("New clip") { creating = true } }
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(clips) { option ->
                    Chip(option.name, selected = option.id == clip?.id) {
                        selectedClip = option.id
                        time = 0f
                        playing = false
                    }
                }
            }
        }

        if (clip == null) return@Column

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { playing = !playing }) {
                Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                    "Play", tint = MaterialTheme.colorScheme.primary)
            }
            Text(
                String.format("%.2f / %.2f s", time, durationOf(clip)),
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.width(10.dp))
            Badge(clip.kind, UgseColors.Accent)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { confirmDelete = clip.id }) {
                Icon(Icons.Default.Delete, "Delete clip", Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.error)
            }
        }

        Timeline(
            clip = clip,
            time = time,
            onScrub = { time = it; playing = false },
            onAddKey = { path, at -> editor.addKeyframe(clip.id, path, Keyframe(at, Vec3.Zero)) },
            onMoveKey = { path, index, newTime -> editor.moveKeyframe(clip.id, path, index, newTime) },
            onRemoveKey = { path, index -> editor.removeKeyframe(clip.id, path, index) },
            modifier = Modifier.fillMaxWidth().height(190.dp)
        )

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
            Text("Clip settings", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DropdownField("Kind", clip.kind, listOf("sprite" to "Sprite frames", "transform" to "Transform")) {
                    editor.updateClip(clip.id) { c -> c.copy(kind = it) }
                }
                Chip("Loop", selected = clip.loop) {
                    editor.updateClip(clip.id) { c -> c.copy(loop = !c.loop) }
                }
            }
            SliderRow("FPS", clip.fps, { v -> editor.updateClip(clip.id, "fps") { c -> c.copy(fps = v) } },
                valueRange = 1f..60f, steps = 58, display = { "${it.toInt()} fps" })
            SliderRow("Speed", clip.speed, { v -> editor.updateClip(clip.id, "speed") { c -> c.copy(speed = v) } },
                valueRange = 0.1f..3f)

            if (clip.kind == "sprite") {
                Text("Sprite frames", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Frame W", clip.frameWidth.toFloat(),
                        { v -> editor.updateClip(clip.id) { c -> c.copy(frameWidth = v.toInt()) } },
                        allowNegative = false)
                    NumberField("Frame H", clip.frameHeight.toFloat(),
                        { v -> editor.updateClip(clip.id) { c -> c.copy(frameHeight = v.toInt()) } },
                        allowNegative = false)
                }
                Text(
                    "Frames: ${clip.frames.joinToString(", ").ifBlank { "none" }}",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Add frames 0..7") {
                        editor.updateClip(clip.id) { c -> c.copy(frames = (0..7).toList()) }
                    }
                    SecondaryButton("Clear frames") {
                        editor.updateClip(clip.id) { c -> c.copy(frames = emptyList()) }
                    }
                }
            } else {
                Text("Tracks", style = MaterialTheme.typography.titleSmall)
                clip.tracks.forEach { track ->
                    Text(
                        "${track.path}: ${track.keys.size} keyframe(s)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Add position track") {
                        editor.updateClip(clip.id) { c ->
                            c.copy(tracks = c.tracks + com.ugse.studio.model.AnimationTrack(
                                "position",
                                listOf(Keyframe(0f, Vec3.Zero), Keyframe(1f, Vec3(2f, 0f, 0f)))
                            ))
                        }
                    }
                    SecondaryButton("Add rotation track") {
                        editor.updateClip(clip.id) { c ->
                            c.copy(tracks = c.tracks + com.ugse.studio.model.AnimationTrack(
                                "rotation",
                                listOf(Keyframe(0f, Vec3.Zero), Keyframe(1f, Vec3(0f, 360f, 0f)))
                            ))
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }

    if (creating) {
        TextInputDialog(
            title = "New animation clip",
            initial = "Clip ${clips.size + 1}",
            onDismiss = { creating = false },
            onConfirm = { name ->
                val clip = AnimationClip(id = Ids.next("clip"), name = name, kind = "sprite",
                    frames = (0..7).toList())
                editor.addClip(clip)
                selectedClip = clip.id
                creating = false
                status = "Created '$name'"
            }
        )
    }
    confirmDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete clip?") },
            text = { Text("Objects playing this clip will stop animating.") },
            confirmButton = {
                TextButton(onClick = { editor.deleteClip(id); confirmDelete = null; status = "Clip deleted" }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

private fun durationOf(clip: AnimationClip): Float = when {
    clip.kind == "sprite" && clip.fps > 0f -> clip.frames.size / clip.fps
    clip.tracks.isNotEmpty() -> clip.tracks.flatMap { it.keys }.maxOfOrNull { it.time } ?: 1f
    else -> 1f
}

@Composable
private fun Timeline(
    clip: AnimationClip,
    time: Float,
    onScrub: (Float) -> Unit,
    onAddKey: (String, Float) -> Unit,
    onMoveKey: (String, Int, Float) -> Unit,
    onRemoveKey: (String, Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val duration = durationOf(clip)
    var widthPx by remember { mutableStateOf(1f) }
    Column(modifier.background(Color(0xFF0B0C10))) {
        Box(Modifier.fillMaxWidth().height(34.dp)) {
            Canvas(
                Modifier.fillMaxSize()
                    .pointerInput(clip.id, duration) {
                        detectDragGestures(
                            onDragStart = { offset -> onScrub((offset.x / size.width) * duration) },
                            onDrag = { change, _ -> onScrub((change.position.x / size.width) * duration) }
                        )
                    }
            ) {
                widthPx = size.width
                // Second ticks
                val ticks = duration.coerceAtLeast(0.5f).let { if (it > 6f) 1f else 0.1f }
                var t = 0f
                while (t <= duration) {
                    val x = (t / duration) * size.width
                    drawLine(UgseColors.Border, Offset(x, 0f), Offset(x, size.height), 1f)
                    t += ticks
                }
                val playhead = (time.coerceIn(0f, duration) / duration) * size.width
                drawLine(UgseColors.Accent, Offset(playhead, 0f), Offset(playhead, size.height), 2f)
            }
        }
        Column(Modifier.fillMaxWidth().padding(8.dp)) {
            if (clip.kind == "sprite") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("frames", color = UgseColors.TextMuted, fontSize = 10.sp,
                        modifier = Modifier.width(70.dp))
                    clip.frames.forEachIndexed { index, frame ->
                        Box(
                            Modifier
                                .padding(end = 3.dp)
                                .size(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (index / clip.fps <= time && time < (index + 1) / clip.fps)
                                        UgseColors.Accent.copy(alpha = 0.4f)
                                    else MaterialTheme.colorScheme.surfaceVariant
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$frame", fontSize = 8.sp, color = UgseColors.Text)
                        }
                    }
                }
            } else {
                clip.tracks.forEach { track ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(track.path, color = UgseColors.TextMuted, fontSize = 10.sp,
                            modifier = Modifier.width(70.dp))
                        Box(Modifier.weight(1f).height(20.dp)) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawLine(UgseColors.Border, Offset(0f, size.height / 2f),
                                    Offset(size.width, size.height / 2f), 1f)
                                track.keys.forEach { key ->
                                    val x = (key.time.coerceIn(0f, duration) / duration) * size.width
                                    drawCircle(UgseColors.Warning, 4f, Offset(x, size.height / 2f))
                                }
                            }
                        }
                        TextButton(onClick = { onAddKey(track.path, time) }) {
                            Text("+ key", fontSize = 9.sp)
                        }
                    }
                }
            }
        }
    }
}
