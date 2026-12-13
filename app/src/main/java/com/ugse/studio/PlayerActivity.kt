package com.ugse.studio

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.ugse.studio.engine.World
import com.ugse.studio.engine.android.UgseGlSurfaceView
import com.ugse.studio.engine.gl.SceneRenderer
import com.ugse.studio.model.Project
import com.ugse.studio.runtime.GameSession
import com.ugse.studio.ui.UgseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * In-studio player activity. Used by "Play" flows that need their own window
 * (e.g. launching a saved project full-screen) and by exported-style previews.
 *
 * Intent extras: `projectId` (required) and optional `sceneId`.
 */
class PlayerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Games are full-screen: draw behind the system bars and keep the screen
        // awake while play mode is running.
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val projectId = intent.getStringExtra("projectId")
        val sceneId = intent.getStringExtra("sceneId")
        val app = application as UgseApplication

        setContent {
            var project by remember { mutableStateOf<Project?>(null) }
            var error by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(projectId) {
                if (projectId == null) {
                    error = "No project id supplied"
                    return@LaunchedEffect
                }
                val loaded = withContext(Dispatchers.IO) {
                    runCatching { app.projectStore.load(projectId) }
                }
                loaded.onSuccess { project = it }
                loaded.onFailure { error = it.message ?: "Could not open the project" }
            }

            Box(Modifier.fillMaxSize().background(UgseColors.Background)) {
                val current = project
                if (current != null) {
                    PlayerScreen(
                        project = current,
                        sceneId = sceneId,
                        onExit = { finish() }
                    )
                } else {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            error ?: "Loading project…",
                            color = if (error != null) UgseColors.Error else UgseColors.TextMuted,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp
                        )
                        if (error != null) {
                            Text(
                                "Return to the studio and try again.",
                                color = UgseColors.TextFaint, fontSize = 12.sp,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerScreen(project: Project, sceneId: String?, onExit: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = context.applicationContext as UgseApplication
    val logs = remember { mutableStateListOf<String>() }
    val session = remember(project.id, sceneId) {
        GameSession(
            context = context,
            store = app.projectStore,
            project = project,
            sceneId = sceneId ?: project.startScene?.id,
            mode = World.Mode.Play,
            listener = object : GameSession.Listener {
                override fun onLog(level: String, message: String) {
                    if (logs.size > 40) logs.removeAt(0)
                    logs.add("$level: $message")
                }
                override fun onSceneChange(sceneId: String) {
                    // Scene switches inside a launched game relink the surface.
                    // GameSession keeps its own world; nothing to do here, but
                    // the log line makes a switch visible in debug builds.
                    if (BuildConfig.ENGINE_DEBUG) logs.add("scene: $sceneId")
                }
                override fun onQuit() = onExit()
                override fun onHudText(objectName: String, text: String) {}
                override fun onScreenShake(strength: Float, duration: Float) {}
                override fun onHaptic(millis: Int) {
                    com.ugse.studio.engine.android.HapticFeedback(context).buzz(millis)
                }
            }
        )
    }

    DisposableEffect(session) {
        session.start()
        onDispose {
            session.stop()
        }
    }

    // Pause simulation and audio when the player is backgrounded, resume when it
    // comes back: sounds must not keep playing behind another app.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> session.pause()
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> session.resume()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx: android.content.Context ->
                UgseGlSurfaceView(ctx).apply {
                    setEGLContextClientVersion(3)
                    quality = SceneRenderer.RenderQuality.MEDIUM
                    assetProvider = session.assetProvider
                    callbacks = object : UgseGlSurfaceView.Callbacks {
                        override fun onFrameStats(fps: Float, frameMs: Float, drawCalls: Int, objects: Int) {}
                        override fun onSceneRequested(sceneId: String) {}
                        override fun onLog(level: String, message: String) {
                            if (logs.size > 40) logs.removeAt(0)
                            logs.add("$level: $message")
                        }
                        override fun onTouchPicked(worldX: Float, worldY: Float, objectId: String?) {}
                        override fun onTextChanged(objectName: String, text: String) {}
                        override fun onHaptic(millis: Int) {
                            com.ugse.studio.engine.android.HapticFeedback(ctx).buzz(millis)
                        }
                        override fun onScreenShake(strength: Float, duration: Float) {}
                        override fun onQuitRequested() = onExit()
                    }
                    frameHook = { _, _ -> session.endFrame() }
                    setWorldSafe(session.world)
                }
            }
        )

        // Exit affordance: a small, deliberately unobtrusive corner button so a
        // game with no quit button can still be left without killing the app.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .size(36.dp)
                .background(Color.Black.copy(alpha = 0.4f), RoundedCornerShape(18.dp))
                .clickable { onExit() },
            contentAlignment = Alignment.Center
        ) {
            Text("✕", color = Color.White, fontSize = 14.sp)
        }
        if (logs.isNotEmpty() && BuildConfig.ENGINE_DEBUG) {
            Column(
                Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp))
                    .padding(6.dp)
            ) {
                logs.takeLast(3).forEach {
                    Text(it, color = Color.White.copy(alpha = 0.8f), fontSize = 9.sp,
                        fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}
