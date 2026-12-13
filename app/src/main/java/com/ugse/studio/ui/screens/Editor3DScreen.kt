package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdsClick
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.MoveUp
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.engine.gl.SceneRenderer
import com.ugse.studio.model.Camera3D
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.screens.editor.ConsolePanel
import com.ugse.studio.ui.screens.editor.DockContent
import com.ugse.studio.ui.screens.editor.EditorConsole
import com.ugse.studio.ui.screens.editor.EditorDockTabs
import com.ugse.studio.ui.screens.editor.EditorTopBar
import com.ugse.studio.ui.screens.editor.GameViewport
import com.ugse.studio.ui.screens.editor.ViewportToolbar

/**
 * 3D editor. The viewport is the real OpenGL renderer (same one the game uses)
 * with an editor overlay: selection outline, transform gizmo, ground grid and
 * orbit/zoom camera. Transform tools manipulate the selected object through the
 * undo stack, and Play runs the scene with scripts and physics.
 */
@Composable
fun Editor3DScreen(
    editor: EditorViewModel,
    onOpenGraph: () -> Unit,
    onOpenScript: () -> Unit,
    onOpenAnimation: () -> Unit,
    onOpenBuild: () -> Unit,
    onOpenSceneSettings: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenHistory: () -> Unit = onOpenBuild
) {
    val app = UgseApplication.instance
    val state by editor.state.collectAsState()
    val project = state.project
    var dock by remember { mutableStateOf("hierarchy") }
    var tool by remember { mutableStateOf("move") }
    var playing by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var fps by remember { mutableStateOf(0f) }
    var showGrid by remember { mutableStateOf(true) }
    var quality by remember { mutableStateOf(SceneRenderer.RenderQuality.MEDIUM) }
    var renamingScene by remember { mutableStateOf<String?>(null) }
    var addingScene by remember { mutableStateOf(false) }
    val console = remember { EditorConsole() }

    LaunchedEffect(Unit) {
        editor.messages.collect { message ->
            console.log(if (message.contains("fail", true)) "error" else "log", message)
        }
    }

    if (project == null) {
        EmptyState("No project open", "Open or create a 3D project to use this editor.",
            Icons.Default.CenterFocusStrong) { PrimaryButton("Projects") { onOpenProjects() } }
        return
    }

    val scene = state.activeScene ?: project.scenes.firstOrNull() ?: return
    val selected = state.selectedObject

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        EditorTopBar(
            projectName = project.name,
            sceneName = scene.name,
            dirty = state.dirty,
            canUndo = state.canUndo,
            canRedo = state.canRedo,
            playing = playing,
            paused = paused,
            fps = fps,
            is3D = true,
            onBack = { editor.save(silent = true); onOpenProjects() },
            onSave = { editor.save() },
            onUndo = { editor.undo() },
            onRedo = { editor.redo() },
            onPlay = { playing = true; paused = false; console.log("log", "Playing '${scene.name}'") },
            onPause = { paused = !paused },
            onStop = { playing = false; paused = false; console.log("log", "Stopped") },
            onOpenHistory = { onOpenHistory() },
            onOpenBuild = onOpenBuild
        )

        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE

        val viewport: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier) {
                GameViewport(
                    project = project,
                    sceneId = scene.id,
                    playing = playing,
                    paused = paused,
                    is3D = true,
                    quality = quality,
                    showGrid = showGrid,
                    selectedObjectId = selected?.id,
                    onSelectObjectId = { editor.selectObject(it) },
                    onFrameStats = { value, _, _, _ -> fps = value },
                    onLog = { level, message -> console.log(level, message) },
                    onHudText = { name, text -> console.hud[name] = text },
                    onSceneChange = { },
                    onQuitToMenu = {
                        console.log("log", "Game quit to menu")
                        playing = false
                        paused = false
                    }
                )

                if (!playing) {
                    ViewportToolbar(
                        tools = listOf(
                            Triple("select", Icons.Default.AdsClick, "Select"),
                            Triple("move", Icons.Default.MoveUp, "Move"),
                            Triple("rotate", Icons.Default.RotateRight, "Rotate"),
                            Triple("scale", Icons.Default.UnfoldMore, "Scale"),
                            Triple("light", Icons.Default.Lightbulb, "Light")
                        ),
                        current = tool,
                        onSelect = { tool = it },
                        modifier = Modifier.align(Alignment.CenterStart).padding(8.dp)
                    )

                    Row(
                        Modifier.align(Alignment.TopStart).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("low" to "Low", "medium" to "Med", "high" to "High").forEach { (key, label) ->
                            Chip(label, selected = quality.name.equals(key, true)) {
                                quality = when (key) {
                                    "low" -> SceneRenderer.RenderQuality.LOW
                                    "high" -> SceneRenderer.RenderQuality.HIGH
                                    else -> SceneRenderer.RenderQuality.MEDIUM
                                }
                            }
                        }
                        Chip(if (showGrid) "Grid on" else "Grid off") { showGrid = !showGrid }
                    }

                    if (selected != null) {
                        TransformPad(
                            selected = selected,
                            tool = tool,
                            onChange = { position, rotation, scale ->
                                editor.transformObject(
                                    selected.id,
                                    position = position,
                                    rotation = rotation,
                                    scale = scale,
                                    coalesceKey = "gizmo-${selected.id}"
                                )
                            },
                            onEnd = { editor.endCoalesce() },
                            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp)
                        )
                    }
                }
            }
        }

        if (landscape) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                viewport(Modifier.weight(1f).fillMaxSize())
                Column(Modifier.width(320.dp).fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    EditorDockTabs(dock, { dock = it }, 0)
                    DockContent(dock, state, editor, console, true, onOpenScript, onOpenGraph,
                        onOpenAnimation, onOpenSceneSettings, { renamingScene = it }, { addingScene = true })
                }
            }
        } else {
            viewport(Modifier.weight(1f).fillMaxWidth())
            Column(Modifier.height(250.dp).fillMaxWidth()) {
                EditorDockTabs(dock, { dock = it }, 0)
                DockContent(dock, state, editor, console, true, onOpenScript, onOpenGraph,
                    onOpenAnimation, onOpenSceneSettings, { renamingScene = it }, { addingScene = true })
            }
        }
    }

    renamingScene?.let { sceneId ->
        TextInputDialog(
            title = "Rename scene",
            initial = project.scenes.firstOrNull { it.id == sceneId }?.name ?: "",
            onDismiss = { renamingScene = null },
            onConfirm = { editor.renameScene(sceneId, it); renamingScene = null }
        )
    }
    if (addingScene) {
        TextInputDialog(
            title = "New scene",
            initial = "Scene ${project.scenes.size + 1}",
            onDismiss = { addingScene = false },
            onConfirm = { editor.addScene(it); addingScene = false }
        )
    }
}

/**
 * Coarse transform pad: reliable on touch where a free 3D gizmo drag is
 * imprecise. Each button applies one step through the undo stack.
 */
@Composable
private fun TransformPad(
    selected: GameObject,
    tool: String,
    onChange: (Vec3?, Vec3?, Vec3?) -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val step = when (tool) {
        "rotate" -> 15f
        "scale" -> 0.1f
        else -> 0.5f
    }
    val p = selected.position
    val r = selected.rotation
    val s = selected.scale
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(8.dp)
    ) {
        Text("${tool.replaceFirstChar { it.uppercase() }} · ${selected.name}",
            fontSize = 10.sp, color = UgseColors.TextMuted)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            AxisButton("X+", Color(0xFFE74C3C)) { applyAxis(tool, 0, step, p, r, s, onChange) }
            AxisButton("X-", Color(0xFFE74C3C)) { applyAxis(tool, 0, -step, p, r, s, onChange) }
            AxisButton("Y+", Color(0xFF2ECC71)) { applyAxis(tool, 1, step, p, r, s, onChange) }
            AxisButton("Y-", Color(0xFF2ECC71)) { applyAxis(tool, 1, -step, p, r, s, onChange) }
            AxisButton("Z+", Color(0xFF3498DB)) { applyAxis(tool, 2, step, p, r, s, onChange) }
            AxisButton("Z-", Color(0xFF3498DB)) { applyAxis(tool, 2, -step, p, r, s, onChange) }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton("Reset rot") {
                onChange(null, Vec3.Zero, null)
                onEnd()
            }
            SecondaryButton("Reset scale") {
                onChange(null, null, Vec3.One)
                onEnd()
            }
        }
    }
}

@Composable
private fun AxisButton(label: String, colour: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(colour.copy(alpha = 0.22f))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label, color = colour, fontSize = 10.sp)
    }
}

private fun applyAxis(
    tool: String,
    axis: Int,
    delta: Float,
    p: Vec3,
    r: Vec3,
    s: Vec3,
    onChange: (Vec3?, Vec3?, Vec3?) -> Unit
) {
    fun add(v: Vec3, d: Float): Vec3 = when (axis) {
        0 -> v.copy(x = v.x + d)
        1 -> v.copy(y = v.y + d)
        else -> v.copy(z = v.z + d)
    }
    when (tool) {
        "rotate" -> onChange(null, add(r, delta), null)
        "scale" -> onChange(null, null, add(s, delta).copy(
            x = add(s, delta).x.coerceAtLeast(0.05f),
            y = add(s, delta).y.coerceAtLeast(0.05f),
            z = add(s, delta).z.coerceAtLeast(0.05f)
        ))
        else -> onChange(add(p, delta), null, null)
    }
}
