package com.ugse.studio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Scene
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.ToolButton
import com.ugse.studio.ui.UgseColors

/** Top bar shared by both editors: project name, save state, undo/redo, play. */
@Composable
fun EditorTopBar(
    projectName: String,
    sceneName: String,
    dirty: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    playing: Boolean,
    paused: Boolean,
    fps: Float,
    is3D: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onStop: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenBuild: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.Default.Close, "Close project") }
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(projectName, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                    if (dirty) {
                        Spacer(Modifier.width(6.dp))
                        Box(Modifier.size(6.dp).clip(CircleShape).background(UgseColors.Warning))
                    }
                }
                Text(
                    "$sceneName · ${if (is3D) "3D" else "2D"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (playing && fps > 0f) {
                Badge("${fps.toInt()} FPS", UgseColors.Success)
                Spacer(Modifier.width(6.dp))
            }
            IconButton(onClick = onUndo, enabled = canUndo) {
                Icon(Icons.Default.Undo, "Undo", Modifier.size(18.dp),
                    tint = if (canUndo) MaterialTheme.colorScheme.onSurface else UgseColors.TextFaint)
            }
            IconButton(onClick = onRedo, enabled = canRedo) {
                Icon(Icons.Default.Redo, "Redo", Modifier.size(18.dp),
                    tint = if (canRedo) MaterialTheme.colorScheme.onSurface else UgseColors.TextFaint)
            }
            IconButton(onClick = onSave) {
                Icon(Icons.Default.Save, "Save", Modifier.size(18.dp),
                    tint = if (dirty) MaterialTheme.colorScheme.primary else UgseColors.TextMuted)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (!playing) {
                PrimaryButton("Play", icon = Icons.Default.PlayArrow, modifier = Modifier.height(36.dp)) {
                    onPlay()
                }
            } else {
                TextButton(onClick = onPause) {
                    Text(if (paused) "Resume" else "Pause", fontSize = 12.sp)
                }
                TextButton(onClick = onStop) {
                    Text("Stop", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "History",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onOpenHistory() }.padding(6.dp)
            )
            Text(
                "Build",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.clickable { onOpenBuild() }.padding(6.dp)
            )
        }
    }
}

/** Bottom tab strip inside the editor: hierarchy / inspector / console. */
@Composable
fun EditorDockTabs(
    current: String,
    onSelect: (String) -> Unit,
    consoleUnread: Int
) {
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        listOf("hierarchy" to "Hierarchy", "inspector" to "Inspector",
            "console" to "Console${if (consoleUnread > 0) " ($consoleUnread)" else ""}",
            "scene" to "Scene")
            .forEach { (key, label) ->
                val selected = current == key
                Box(
                    Modifier
                        .weight(1f)
                        .clickable { onSelect(key) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            label,
                            fontSize = 11.sp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (selected) {
                            Box(
                                Modifier.padding(top = 3.dp).width(18.dp).height(2.dp)
                                    .clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }
    }
}

/** Scene hierarchy tree with visibility toggles and reordering. */
@Composable
fun HierarchyList(
    scene: Scene,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onToggleActive: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onAddObject: (String) -> Unit,
    onReorder: (String, Int) -> Unit,
    objectCategories: List<Pair<String, String>>,
    modifier: Modifier = Modifier
) {
    var addMenu by remember { mutableStateOf(false) }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Scene objects", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Box {
                TextButton(onClick = { addMenu = true }) {
                    Icon(Icons.Default.Add, null, Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add", fontSize = 12.sp)
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    objectCategories.forEach { (key, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = { addMenu = false; onAddObject(key) }
                        )
                    }
                }
            }
        }
        if (scene.objects.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Empty scene", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(4.dp))
                Text("Add an object with the + button above.",
                    style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(Modifier.fillMaxWidth()) {
                items(scene.objects.sortedBy { it.order }, key = { it.id }) { obj ->
                    HierarchyRow(
                        obj = obj,
                        scene = scene,
                        selected = obj.id == selectedId,
                        onSelect = { onSelect(obj.id) },
                        onToggleActive = { onToggleActive(obj.id, it) },
                        onDelete = { onDelete(obj.id) },
                        onDuplicate = { onDuplicate(obj.id) },
                        onUp = { onReorder(obj.id, -1) },
                        onDown = { onReorder(obj.id, 1) }
                    )
                }
            }
        }
    }
}

@Composable
private fun HierarchyRow(
    obj: GameObject,
    scene: Scene,
    selected: Boolean,
    onSelect: () -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val depth = generateSequence(obj.parentId) { id -> scene.objectById(id)?.parentId }.count()
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent)
            .clickable { onSelect() }
            .padding(start = (10 + depth * 12).dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Badge tint by object kind. `copy` is applied to the *colour*: calling
        // it on Modifier.background(...) would be a Modifier.copy, which does not
        // exist.
        val badgeTint = when {
            obj.component<com.ugse.studio.model.MeshRenderer>() != null -> UgseColors.Model3D
            obj.component<com.ugse.studio.model.SpriteRenderer>() != null -> UgseColors.Sprite2D
            obj.component<com.ugse.studio.model.Camera2D>() != null ||
                obj.component<com.ugse.studio.model.Camera3D>() != null -> UgseColors.Accent
            obj.component<com.ugse.studio.model.Light>() != null -> UgseColors.Warning
            obj.component<com.ugse.studio.model.UiComponent>() != null -> UgseColors.Ui
            else -> UgseColors.TextFaint
        }.copy(alpha = 0.25f)
        Box(
            Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(badgeTint),
            contentAlignment = Alignment.Center
        ) {
            Text(obj.name.take(1).uppercase(), fontSize = 9.sp, color = Color.White)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                obj.name,
                style = MaterialTheme.typography.bodyMedium,
                color = if (obj.active) MaterialTheme.colorScheme.onSurface else UgseColors.TextFaint,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                obj.components.joinToString(", ") { ComponentCodec.label(ComponentCodec.typeOf(it)) }
                    .ifBlank { "Empty" },
                style = MaterialTheme.typography.bodySmall, fontSize = 9.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { onToggleActive(!obj.active) }, modifier = Modifier.size(26.dp)) {
            Icon(
                if (obj.active) Icons.Default.PlayArrow else Icons.Default.Close,
                "Toggle active", Modifier.size(12.dp),
                tint = if (obj.active) UgseColors.Success else UgseColors.TextFaint
            )
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(26.dp)) {
                Text("⋮", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menu = false; onDuplicate() })
                DropdownMenuItem(text = { Text("Move up") }, onClick = { menu = false; onUp() })
                DropdownMenuItem(text = { Text("Move down") }, onClick = { menu = false; onDown() })
                DropdownMenuItem(
                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                    onClick = { menu = false; onDelete() }
                )
            }
        }
    }
}

/** Scene switcher shown in the Scene dock tab. */
@Composable
fun SceneDock(
    scenes: List<Scene>,
    activeSceneId: String?,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onRename: (String) -> Unit,
    onDuplicate: (String) -> Unit,
    onDelete: (String) -> Unit,
    onSetStart: (String) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Scenes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onAdd) { Text("+ Scene", fontSize = 12.sp) }
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(scenes, key = { it.id }) { scene ->
                PanelRow(
                    title = scene.name,
                    subtitle = "${scene.objects.size} objects · ${scene.dimension}",
                    selected = scene.id == activeSceneId,
                    onClick = { onSelect(scene.id) },
                    trailing = {
                        TextButton(onClick = { onSetStart(scene.id) }) {
                            Text("Start", fontSize = 10.sp)
                        }
                        TextButton(onClick = { onRename(scene.id) }) {
                            Text("Rename", fontSize = 10.sp)
                        }
                        TextButton(onClick = { onDuplicate(scene.id) }) {
                            Text("Copy", fontSize = 10.sp)
                        }
                        if (scenes.size > 1) {
                            IconButton(onClick = { onDelete(scene.id) }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.Delete, "Delete scene", Modifier.size(13.dp),
                                    tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        com.ugse.studio.ui.SecondaryButton("Scene settings", Modifier.fillMaxWidth()) { onOpenSettings() }
    }
}

@Composable
private fun PanelRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit = {}
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else Color.Transparent
            )
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, fontSize = 10.sp)
        }
        trailing()
    }
}

/** Compact vertical toolbar used beside the viewport. */
@Composable
fun ViewportToolbar(
    tools: List<Triple<String, ImageVector, String>>,
    current: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // Two columns keep the toolbar usable on a phone without covering the
    // viewport; the order is preserved left-to-right, top-to-bottom.
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        tools.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                row.forEach { (key, icon, label) ->
                    ToolButton(icon, label, selected = current == key) { onSelect(key) }
                }
            }
        }
    }
}
