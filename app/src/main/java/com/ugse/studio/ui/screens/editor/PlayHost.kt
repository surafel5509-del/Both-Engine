package com.ugse.studio.ui.screens.editor

import android.content.Context
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ugse.studio.UgseApplication
import com.ugse.studio.engine.World
import com.ugse.studio.engine.android.UgseGlSurfaceView
import com.ugse.studio.engine.gl.SceneRenderer
import com.ugse.studio.model.Project
import com.ugse.studio.runtime.GameSession
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.UgseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Hosts the GL viewport for both editing (static preview) and play mode.
 *
 * Play mode builds a real [GameSession]: scripts compile, physics runs, audio
 * plays and touch input is forwarded. Leaving play destroys the session and
 * restores the authored project, so nothing a script does can corrupt a level.
 *
 * The viewport is a plain AndroidView around [UgseGlSurfaceView]; all the state
 * that crosses threads is pushed through the view's own queue.
 */
@Composable
fun GameViewport(
    project: Project,
    sceneId: String?,
    playing: Boolean,
    paused: Boolean,
    is3D: Boolean,
    quality: SceneRenderer.RenderQuality = SceneRenderer.RenderQuality.MEDIUM,
    showGrid: Boolean = true,
    selectedObjectId: String? = null,
    onSelectObjectId: ((String?) -> Unit)? = null,
    onFrameStats: (fps: Float, frameMs: Float, drawCalls: Int, objects: Int) -> Unit = { _, _, _, _ -> },
    onLog: (level: String, message: String) -> Unit = { _, _ -> },
    onHudText: (String, String) -> Unit = { _, _ -> },
    onSceneChange: (String) -> Unit = {},
    onQuitToMenu: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val app = UgseApplication.instance
    var surfaceView by remember { mutableStateOf<UgseGlSurfaceView?>(null) }
    val session = remember(project.id, sceneId, playing) {
        if (!playing) null else runCatching {
            GameSession(
                context = context,
                store = app.projectStore,
                project = project,
                sceneId = sceneId,
                mode = World.Mode.Play,
                listener = object : GameSession.Listener {
                    override fun onLog(level: String, message: String) = onLog(level, message)
                    override fun onSceneChange(sceneId: String) = onSceneChange(sceneId)
                    override fun onQuit() = onQuitToMenu()
                    override fun onHudText(objectName: String, text: String) = onHudText(objectName, text)
                    override fun onScreenShake(strength: Float, duration: Float) {}
                    // Haptics run through the shared helper, which already
                    // handles the API level split and missing hardware.
                    private val haptics = com.ugse.studio.engine.android.HapticFeedback(context)

                    override fun onHaptic(millis: Int) {
                        haptics.buzz(millis)
                    }
                }
            )
        }.onFailure {
            onLog("error", "Could not start game: ${it.message}")
            null
        }.getOrNull()
    }

    // One provider for the editor preview: it owns a bitmap LRU cache, so
    // recreating it on every recomposition would re-decode every sprite.
    val previewAssetProvider = remember(project.id) {
        com.ugse.studio.engine.android.ProjectAssetProvider(
            context, app.projectStore, project
        )
    }
    LaunchedEffect(project) { previewAssetProvider.updateProject(project) }

    // Editor preview world (no scripts/gravity) when not playing.
    val previewWorld = remember(project.id, project.modified, sceneId, playing) {
        if (playing) null else World(project, sceneId ?: project.startScene?.id ?: "", World.Mode.EditorPreview)
    }

    DisposableEffect(project.id, sceneId, playing) {
        onDispose {
            session?.stop()
        }
    }

    // Push the world and the asset provider onto the GL surface. `surfaceView`
    // is Compose state, so this effect re-runs as soon as the AndroidView has
    // created the view (and again if play mode swaps the world).
    LaunchedEffect(session, previewWorld, surfaceView) {
        val view = surfaceView ?: return@LaunchedEffect
        if (session != null) {
            view.showEditorOverlay = false
            view.assetProvider = session.assetProvider
            view.setWorldSafe(session.world)
            // Input events and scene switches are driven by the session once per
            // frame; without this hook touch buttons and loadScene did nothing.
            view.frameHook = { _, _ -> session.endFrame() }
            session.start()
            onLog("log", "Play mode · scene '${session.world.scene.name}'")
        } else if (previewWorld != null) {
            view.showEditorOverlay = true
            // Same provider contract as play mode: one per surface, refreshed when
            // the project changes so newly imported sprites appear immediately.
            view.assetProvider = previewAssetProvider
            view.frameHook = null
            view.setWorldSafe(previewWorld)
        }
    }

    LaunchedEffect(paused, session) {
        if (session == null) return@LaunchedEffect
        if (paused) session.pause() else session.resume()
    }

    LaunchedEffect(selectedObjectId) {
        surfaceView?.selectedObjectId = selectedObjectId
    }
    LaunchedEffect(quality) {
        surfaceView?.quality = quality
    }
    LaunchedEffect(is3D) {
        surfaceView?.showEditorOverlay = !playing
    }

    Box(modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                UgseGlSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    // The view's own `quality` property, not GameViewport's
                    // parameter of the same name (the parameter is a val).
                    this.quality = quality
                    // The effect below installs the right provider (play session
                    // or preview); start from the shared preview one.
                    assetProvider = previewAssetProvider
                    // The AndroidView factory runs before LaunchedEffect; publish
                    // the view so the effect can attach the world.
                    surfaceView = this@apply
                    callbacks = object : UgseGlSurfaceView.Callbacks {
                        override fun onFrameStats(fps: Float, frameMs: Float, drawCalls: Int, objects: Int) {
                            onFrameStats(fps, frameMs, drawCalls, objects)
                        }
                        override fun onSceneRequested(sceneId: String) = onSceneChange(sceneId)
                        override fun onLog(level: String, message: String) = onLog(level, message)
                        override fun onTouchPicked(worldX: Float, worldY: Float, objectId: String?) {
                            if (!playing) onSelectObjectId?.invoke(objectId)
                        }
                        override fun onTextChanged(objectName: String, text: String) = onHudText(objectName, text)
                        override fun onHaptic(millis: Int) {}
                        override fun onScreenShake(strength: Float, duration: Float) {}
                        override fun onQuitRequested() = onQuitToMenu()
                    }
                    preserveEGLContextOnPause = true
                }
            },
            update = { view -> if (surfaceView !== view) surfaceView = view }
        )

        if (playing) {
            PlayOverlay(
                paused = paused,
                onTogglePause = { },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
            )
        }
    }
}

@Composable
private fun PlayOverlay(paused: Boolean, onTogglePause: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (paused) Icons.Default.PlayArrow else Icons.Default.Pause,
            null, Modifier.size(14.dp), tint = Color.White
        )
        Spacer(Modifier.width(4.dp))
        Text(if (paused) "Paused" else "Playing", color = Color.White, fontSize = 11.sp)
    }
}

/** Console model shared by the editor screens. */
class EditorConsole {
    data class Line(val level: String, val message: String, val count: Int = 1)

    val lines = mutableStateListOf<Line>()
    /** HUD strings requested by scripts, keyed by object name. */
    val hud = mutableStateMapOfCompat()

    fun log(level: String, message: String) {
        val existing = lines.firstOrNull { it.level == level && it.message == message }
        if (existing != null) {
            val index = lines.indexOf(existing)
            lines[index] = existing.copy(count = existing.count + 1)
            return
        }
        lines.add(Line(level, message))
        if (lines.size > 400) lines.removeAt(0)
    }

    fun clear() = lines.clear()
}

/** Small helper so the console can own an observable HUD map without extra imports. */
fun mutableStateMapOfCompat(): androidx.compose.runtime.snapshots.SnapshotStateMap<String, String> =
    androidx.compose.runtime.mutableStateMapOf()

@Composable
fun ConsolePanel(
    console: EditorConsole,
    hud: Map<String, String>,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxSize().background(UgseColors.Background)) {
        if (hud.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                hud.entries.take(4).forEach { (name, text) ->
                    Column {
                        Text(name, fontSize = 9.sp, color = UgseColors.TextFaint)
                        Text(text, fontSize = 12.sp, color = UgseColors.Accent,
                            fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
        if (console.lines.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Console is empty — run a scene to see logs",
                    fontSize = 12.sp, color = UgseColors.TextFaint)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 4.dp)) {
                items(console.lines.reversed()) { line ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                        Text(
                            line.level.take(4).uppercase().padEnd(4),
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = when (line.level) {
                                "error" -> UgseColors.Error
                                "warn" -> UgseColors.Warning
                                else -> UgseColors.TextMuted
                            }
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            line.message,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = if (line.level == "error") UgseColors.Error else UgseColors.Text,
                            modifier = Modifier.weight(1f)
                        )
                        if (line.count > 1) {
                            Text("×${line.count}", fontSize = 10.sp, color = UgseColors.TextFaint)
                        }
                    }
                }
            }
        }
    }
}
