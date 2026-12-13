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
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PanTool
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Objects
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.model.SpriteRenderer
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.UiJoystick
import com.ugse.studio.model.UiTouchButton
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.screens.editor.ConsolePanel
import com.ugse.studio.ui.screens.editor.Editor2DTool
import com.ugse.studio.ui.screens.editor.EditorConsole
import com.ugse.studio.ui.screens.editor.EditorDockTabs
import com.ugse.studio.ui.screens.editor.EditorTopBar
import com.ugse.studio.ui.screens.editor.HierarchyList
import com.ugse.studio.ui.screens.editor.ObjectInspector
import com.ugse.studio.ui.screens.editor.Scene2DViewport
import com.ugse.studio.ui.screens.editor.SceneDock
import com.ugse.studio.ui.screens.editor.ViewportToolbar
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 2D editor: hierarchy, canvas viewport with select/move/paint tools, inspector,
 * scene list and console. Play mode swaps the canvas for the GL viewport running
 * the actual game session.
 */
@Composable
fun Editor2DScreen(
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
    var tool by remember { mutableStateOf(Editor2DTool.Select) }
    val console = remember { EditorConsole() }
    var fps by remember { mutableStateOf(0f) }
    var playing by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var renamingScene by remember { mutableStateOf<String?>(null) }
    var addingScene by remember { mutableStateOf(false) }

    // Forward ViewModel messages into the console so failures are never silent.
    LaunchedEffect(Unit) {
        editor.messages.collect { message -> console.log(if (message.contains("fail", true)) "error" else "log", message) }
    }

    if (project == null) {
        EmptyState(
            "No project open",
            "Open or create a project to use the 2D editor.",
            Icons.Default.Brush
        ) { PrimaryButton("Projects") { onOpenProjects() } }
        return
    }

    val scene = state.activeScene ?: project.scenes.firstOrNull() ?: return
    val camera = scene.objects.firstOrNull { it.component<Camera2D>() != null }
    val selected = state.selectedObject

    // One provider per project for the Canvas viewport: it caches decoded
    // bitmaps, so it must outlive recompositions but follow project edits (a new
    // sprite must appear without reopening the editor).
    val bitmapProvider = remember(project.id) {
        com.ugse.studio.engine.android.ProjectAssetProvider(app, app.projectStore, project)
    }
    LaunchedEffect(project) { bitmapProvider.updateProject(project) }
    val bitmaps = remember(bitmapProvider) {
        val provider = bitmapProvider
        { assetId: String -> provider(assetId) }
    }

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
            is3D = false,
            onBack = {
                editor.save(silent = true)
                onOpenProjects()
            },
            onSave = { editor.save() },
            onUndo = { editor.undo() },
            onRedo = { editor.redo() },
            onPlay = {
                playing = true
                paused = false
                console.log("log", "Playing scene '${scene.name}'")
            },
            onPause = { paused = !paused },
            onStop = {
                playing = false
                paused = false
                console.log("log", "Stopped")
            },
            onOpenHistory = { onOpenHistory() },
            onOpenBuild = onOpenBuild
        )

        // Dock tabs below the top bar for portrait, dock on the right in landscape
        // is handled by the row/column switching below via LocalConfiguration.
        val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
            android.content.res.Configuration.ORIENTATION_LANDSCAPE

        if (landscape) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxSize()) {
                    ViewportArea(
                        project = project,
                        scene = scene,
                        camera = camera,
                        selected = selected,
                        playing = playing,
                        paused = paused,
                        tool = tool,
                        editor = editor,
                        bitmaps = bitmaps,
                        console = console,
                        onToolChange = { tool = it },
                        onFps = { fps = it },
                        onDock = { dock = it },
                        onStop = {
                            playing = false
                            paused = false
                            console.log("log", "Stopped")
                        }
                    )
                }
                Column(Modifier.width(310.dp).fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    EditorDockTabs(dock, { dock = it }, 0)
                    DockContent(
                        dock = dock,
                        state = state,
                        editor = editor,
                        console = console,
                        is3D = false,
                        onOpenScript = onOpenScript,
                        onOpenGraph = onOpenGraph,
                        onOpenAnimation = onOpenAnimation,
                        onOpenSceneSettings = onOpenSceneSettings,
                        onRenameScene = { renamingScene = it },
                        onAddScene = { addingScene = true }
                    )
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                ViewportArea(
                    project = project,
                    scene = scene,
                    camera = camera,
                    selected = selected,
                    playing = playing,
                    paused = paused,
                    tool = tool,
                    editor = editor,
                    bitmaps = bitmaps,
                    console = console,
                    onToolChange = { tool = it },
                    onFps = { fps = it },
                    onDock = { dock = it },
                    onStop = {
                        playing = false
                        paused = false
                        console.log("log", "Stopped")
                    }
                )
            }
            Column(Modifier.height(250.dp).fillMaxWidth()) {
                EditorDockTabs(dock, { dock = it }, 0)
                DockContent(
                    dock = dock,
                    state = state,
                    editor = editor,
                    console = console,
                    is3D = false,
                    onOpenScript = onOpenScript,
                    onOpenGraph = onOpenGraph,
                    onOpenAnimation = onOpenAnimation,
                    onOpenSceneSettings = onOpenSceneSettings,
                    onRenameScene = { renamingScene = it },
                    onAddScene = { addingScene = true }
                )
            }
        }
    }

    renamingScene?.let { sceneId ->
        val target = project.scenes.firstOrNull { it.id == sceneId }
        TextInputDialog(
            title = "Rename scene",
            initial = target?.name ?: "",
            onDismiss = { renamingScene = null },
            onConfirm = { name ->
                editor.renameScene(sceneId, name)
                renamingScene = null
            }
        )
    }
    if (addingScene) {
        TextInputDialog(
            title = "New scene",
            initial = "Scene ${project.scenes.size + 1}",
            onDismiss = { addingScene = false },
            onConfirm = { name ->
                editor.addScene(name)
                addingScene = false
            }
        )
    }
}

@Composable
private fun ViewportArea(
    project: com.ugse.studio.model.Project,
    scene: com.ugse.studio.model.Scene,
    camera: GameObject?,
    selected: GameObject?,
    playing: Boolean,
    paused: Boolean,
    tool: Editor2DTool,
    editor: EditorViewModel,
    bitmaps: (String) -> android.graphics.Bitmap?,
    console: EditorConsole,
    onToolChange: (Editor2DTool) -> Unit,
    onFps: (Float) -> Unit,
    onDock: (String) -> Unit,
    onStop: () -> Unit
) {
    val app = UgseApplication.instance
    val prefs = app.preferences
    var gridSize by remember { mutableStateOf(32f) }
    var snap by remember { mutableStateOf(true) }
    var showGrid by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        val current = prefs.current()
        gridSize = current.gridSize2d
        snap = current.snapEnabled
    }

    Box(Modifier.fillMaxSize()) {
        if (playing) {
            com.ugse.studio.ui.screens.editor.GameViewport(
                project = project,
                sceneId = scene.id,
                playing = true,
                paused = paused,
                is3D = false,
                showGrid = false,
                onFrameStats = { fpsValue, _, _, _ -> onFps(fpsValue) },
                onLog = { level, message -> console.log(level, message) },
                onHudText = { name, text -> console.hud[name] = text },
                onSceneChange = { },
                // Leaving the game is a state change owned by Editor2DScreen:
                // the viewport asks for it, it does not mutate play state itself.
                onQuitToMenu = onStop
            )
        } else {
            Scene2DViewport(
                scene = scene,
                camera = camera,
                selectedId = selected?.id,
                gridSize = gridSize,
                snapToGrid = snap,
                showGrid = showGrid,
                tool = tool,
                onSelect = { editor.selectObject(it) },
                onMove = { id, dx, dy ->
                    val obj = scene.objectById(id) ?: return@Scene2DViewport
                    var nx = obj.position.x + dx
                    var ny = obj.position.y + dy
                    if (snap && tool == Editor2DTool.Move) {
                        nx = (nx / gridSize).roundToInt() * gridSize
                        ny = (ny / gridSize).roundToInt() * gridSize
                    }
                    editor.transformObject(id, position = Vec3(nx, ny, obj.position.z),
                        coalesceKey = "move-$id")
                },
                onMoveEnd = { editor.endCoalesce() },
                onPaintTile = { layerIndex, x, y ->
                    val tilemapObj = scene.objects.firstOrNull { it.component<TilemapRenderer>() != null }
                    if (tilemapObj != null && x >= 0 && y >= 0) {
                        editor.paintTile(tilemapObj.id, layerIndex, x, y, tileFor(tool))
                    }
                },
                bitmaps = bitmaps,
                hud = console.hud,
                fps = 0f
            )

            ViewportToolbar(
                tools = listOf(
                    Triple("select", Icons.Default.AdsClick, "Select"),
                    Triple("move", Icons.Default.OpenWith, "Move"),
                    Triple("paint", Icons.Default.Brush, "Paint"),
                    Triple("erase", Icons.Default.Delete, "Erase"),
                    Triple("pan", Icons.Default.PanTool, "Pan")
                ),
                current = tool.name.lowercase(),
                onSelect = { key ->
                    onToolChange(
                        when (key) {
                            "move" -> Editor2DTool.Move
                            "paint" -> Editor2DTool.Paint
                            "erase" -> Editor2DTool.Erase
                            "pan" -> Editor2DTool.Pan
                            else -> Editor2DTool.Select
                        }
                    )
                },
                modifier = Modifier.align(Alignment.CenterStart).padding(8.dp)
            )

            Row(
                Modifier.align(Alignment.TopStart).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ViewportChip("${gridSize.toInt()} px", onClick = { gridSize = if (gridSize >= 64f) 16f else gridSize * 2f })
                ViewportChip(if (snap) "Snap on" else "Snap off") { snap = !snap }
                ViewportChip(if (showGrid) "Grid on" else "Grid off") { showGrid = !showGrid }
            }

            Column(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    if (selected != null) "${selected.name}  " +
                        "(${selected.position.x.roundToInt()}, ${selected.position.y.roundToInt()})"
                    else "Nothing selected",
                    fontSize = 10.sp,
                    color = UgseColors.TextMuted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ViewportChip("Scenes") { onDock("scene") }
                    ViewportChip("Console") { onDock("console") }
                }
            }
        }
    }
}

@Composable
private fun ViewportChip(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(0.dp)
        )
    }
}

private fun tileFor(tool: Editor2DTool): Int = when (tool) {
    Editor2DTool.Erase -> 0
    else -> 1
}

/** Shared dock body used by both editors. */
@Composable
fun DockContent(
    dock: String,
    state: EditorViewModel.UiState,
    editor: EditorViewModel,
    console: EditorConsole,
    is3D: Boolean,
    onOpenScript: () -> Unit,
    onOpenGraph: () -> Unit,
    onOpenAnimation: () -> Unit,
    onOpenSceneSettings: () -> Unit,
    onRenameScene: (String) -> Unit,
    onAddScene: () -> Unit
) {
    val project = state.project ?: return
    val scene = state.activeScene ?: return
    when (dock) {
        "hierarchy" -> Column(Modifier.fillMaxSize()) {
            HierarchyList(
                scene = scene,
                selectedId = state.selectedObjectId,
                onSelect = { editor.selectObject(it) },
                onToggleActive = { id, active -> editor.setObjectActive(id, active) },
                onDelete = { editor.deleteObject(it) },
                onDuplicate = { editor.duplicateObject(it) },
                onAddObject = { key -> editor.addObject(objectFor(key, scene.objects.size, is3D)) },
                onReorder = { id, delta -> editor.moveObjectOrder(id, delta) },
                objectCategories = objectCategories(is3D),
                modifier = Modifier.weight(1f)
            )
            Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Scripts", Modifier.weight(1f)) { onOpenScript() }
                SecondaryButton("Graphs", Modifier.weight(1f)) { onOpenGraph() }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton("Animations", Modifier.weight(1f)) { onOpenAnimation() }
                SecondaryButton("Scene", Modifier.weight(1f)) { onOpenSceneSettings() }
            }
        }
        "inspector" -> {
            val selected = state.selectedObject
            if (selected == null) {
                EmptyState("Nothing selected", "Select an object in the hierarchy or the viewport.",
                    Icons.Default.AdsClick)
            } else {
                ObjectInspector(
                    obj = selected,
                    assets = project.assets,
                    scripts = project.scripts,
                    clips = project.clips,
                    materials = project.materials,
                    is3D = is3D,
                    sceneList = project.scenes.map { it.id to it.name },
                    objectList = scene.objects.map { it.id to it.name },
                    onUpdate = { key, change -> editor.updateObject(selected.id, key, change) },
                    onDelete = { editor.deleteObject(selected.id) },
                    onDuplicate = { editor.duplicateObject(selected.id) },
                    onAddComponent = { type -> editor.addComponent(selected.id, type) },
                    onRemoveComponent = { component -> editor.removeComponent(selected.id, component) },
                    onOpenScript = { id -> editor.selectScript(id); onOpenScript() },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        "console" -> ConsolePanel(console, console.hud)
        "scene" -> SceneDock(
            scenes = project.scenes,
            activeSceneId = state.activeSceneId,
            onSelect = { editor.setActiveScene(it) },
            onAdd = onAddScene,
            onRename = onRenameScene,
            onDuplicate = { editor.duplicateScene(it) },
            onDelete = { editor.deleteScene(it) },
            onSetStart = { editor.setStartScene(it) },
            onOpenSettings = onOpenSceneSettings,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** Add-object palette entries, split by dimension. */
fun objectCategories(is3D: Boolean): List<Pair<String, String>> = if (is3D) listOf(
    "cube" to "Cube",
    "sphere" to "Sphere",
    "cylinder" to "Cylinder",
    "capsule" to "Capsule",
    "cone" to "Cone",
    "plane" to "Ground plane",
    "terrain" to "Terrain",
    "sun" to "Directional light",
    "pointlight" to "Point light",
    "spotlight" to "Spot light",
    "camera" to "Camera",
    "character" to "Character controller",
    "dynamic" to "Dynamic box",
    "particles" to "Particles",
    "skybox" to "Skybox"
) else listOf(
    "sprite" to "Sprite",
    "animated" to "Animated sprite",
    "camera" to "Camera 2D",
    "tilemap" to "Tilemap",
    "physics" to "Physics box",
    "character" to "Character",
    "particles" to "Particle emitter",
    "parallax" to "Parallax layer",
    "joystick" to "Virtual joystick",
    "button" to "Touch button",
    "canvas" to "UI canvas",
    "text" to "UI text"
)

/** Builds the template object for an add-menu key. */
fun objectFor(key: String, index: Int, is3D: Boolean): GameObject {
    val n = index + 1
    return if (is3D) when (key) {
        "cube" -> Objects.mesh3d("Cube $n", com.ugse.studio.model.PrimitiveMesh.Cube, 0f, 0.5f, 0f)
        "sphere" -> Objects.mesh3d("Sphere $n", com.ugse.studio.model.PrimitiveMesh.Sphere, 1f, 0.6f, 0f)
        "cylinder" -> Objects.mesh3d("Cylinder $n", com.ugse.studio.model.PrimitiveMesh.Cylinder, -1f, 0.6f, 0f)
        "capsule" -> Objects.mesh3d("Capsule $n", com.ugse.studio.model.PrimitiveMesh.Capsule, 2f, 1f, 0f)
        "cone" -> Objects.mesh3d("Cone $n", com.ugse.studio.model.PrimitiveMesh.Cone, -2f, 0.7f, 0f)
        "plane" -> Objects.withCollider3d(
            Objects.mesh3d("Ground $n", com.ugse.studio.model.PrimitiveMesh.Plane, 0f, 0f, 0f),
            size = Vec3(20f, 0.2f, 20f)
        )
        "terrain" -> Objects.terrain("Terrain $n", seed = index + 3)
        "sun" -> Objects.light3d("Sun")
        "pointlight" -> Objects.light3d("Point Light $n", type = "point", y = 3f, range = 14f)
        "spotlight" -> Objects.light3d("Spot Light $n", type = "spot", y = 5f)
        "camera" -> Objects.camera3d("Camera $n", x = 5f, y = 3f, z = 6f)
        "character" -> Objects.withCharacter3d(
            Objects.mesh3d("Player $n", com.ugse.studio.model.PrimitiveMesh.Capsule, 0f, 1f, 0f),
            mode = "thirdPerson"
        )
        "dynamic" -> Objects.withCollider3d(
            Objects.mesh3d("Box $n", com.ugse.studio.model.PrimitiveMesh.Cube, 0f, 3f, 0f),
            size = Vec3(1f, 1f, 1f), dynamic = true
        )
        "particles" -> Objects.particles3d("Particles $n", 0f, 1f, 0f)
        "skybox" -> Objects.skybox()
        else -> Objects.mesh3d("Object $n")
    } else when (key) {
        "sprite" -> Objects.sprite("Sprite $n", 0f, 0f, 64f, 64f,
            com.ugse.studio.model.Rgba(0.42f, 0.39f, 1f, 1f))
        "animated" -> Objects.animatedSprite("Animated $n", 0f, 0f, 64f, 64f, null)
        "camera" -> Objects.camera2d("Camera $n")
        "tilemap" -> Objects.tilemap("Tilemap $n")
        "physics" -> Objects.withBody(
            Objects.sprite("Box $n", 0f, -100f, 48f, 48f, com.ugse.studio.model.Rgba(0.9f, 0.5f, 0.2f, 1f)),
            width = 48f, height = 48f
        )
        "character" -> Objects.withCharacter(
            Objects.withBody(
                Objects.sprite("Player $n", 0f, -150f, 32f, 48f,
                    com.ugse.studio.model.Rgba(0.3f, 0.9f, 0.6f, 1f)),
                width = 32f, height = 48f
            )
        )
        "particles" -> Objects.particles2d("Particles $n", 0f, 0f)
        "parallax" -> Objects.parallax("Parallax $n", 0.4f,
            com.ugse.studio.model.Rgba(0.15f, 0.2f, 0.3f, 1f))
        "joystick" -> Objects.joystick()
        "button" -> Objects.touchButton("A", "jump")
        "canvas" -> Objects.uiCanvas()
        "text" -> Objects.uiText("Score", "Score: 0", 40f, 40f)
        else -> Objects.sprite("Object $n")
    }
}
