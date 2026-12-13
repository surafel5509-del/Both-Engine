package com.ugse.studio.engine.android

import android.content.Context
import android.opengl.GLSurfaceView
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import com.ugse.studio.engine.InputState
import com.ugse.studio.engine.World
import com.ugse.studio.engine.gl.SceneRenderer
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * GLSurfaceView that drives a [World] and renders it with [SceneRenderer].
 *
 * Threading rule: the [World] is only touched on the GL thread. UI-thread input
 * is queued into [pendingTouches] and drained at the start of the frame, so no
 * locks are needed on the hot path.
 */
class UgseGlSurfaceView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    interface Callbacks {
        fun onFrameStats(fps: Float, frameMs: Float, drawCalls: Int, objects: Int)
        fun onSceneRequested(sceneId: String)
        fun onLog(level: String, message: String)
        fun onTouchPicked(worldX: Float, worldY: Float, objectId: String?)
        fun onTextChanged(objectName: String, text: String)
        fun onHaptic(millis: Int)
        fun onScreenShake(strength: Float, duration: Float)
        fun onQuitRequested()
    }

    var callbacks: Callbacks? = null
    /** Volatile because the GL thread reads it while the UI thread swaps it. */
    @Volatile var world: World? = null

    var quality: SceneRenderer.RenderQuality = SceneRenderer.RenderQuality.MEDIUM
    var assetProvider: SceneRenderer.AssetProvider? = null
    var showEditorOverlay: Boolean = false
    var selectedObjectId: String? = null

    /** Editor camera orbit (used when there is no Camera3D in the scene). */
    @Volatile var editorCamDistance: Float = 12f
    @Volatile var editorCamYaw: Float = 35f
    @Volatile var editorCamPitch: Float = 28f
    @Volatile var editorCamTarget: Vec3 = Vec3.Zero

    private var rendererInstance: Renderer? = null
    private val pendingTouches = ArrayList<TouchAction>()
    private var lastSurfaceW = 1
    private var lastSurfaceH = 1

    private sealed class TouchAction {
        data class Down(val id: Int, val x: Float, val y: Float) : TouchAction()
        data class Move(val id: Int, val x: Float, val y: Float) : TouchAction()
        data class Up(val id: Int) : TouchAction()
        data class Pick(val x: Float, val y: Float) : TouchAction()
        data object Reset : TouchAction()
    }

    init {
        setEGLContextClientVersion(3)
        preserveEGLContextOnPause = false
        setEGLConfigChooser(8, 8, 8, 8, 24, 8)
        rendererInstance = Renderer()
        setRenderer(rendererInstance)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    /** Called on the UI thread; the world swap happens on the GL thread. */
    fun setWorldSafe(newWorld: World?) {
        queueEvent { world = newWorld }
    }

    fun resetWorld() = queueEvent { world?.reset() }

    fun requestPick(x: Float, y: Float) {
        synchronized(pendingTouches) { pendingTouches.add(TouchAction.Pick(x, y)) }
    }

    fun orbit(dx: Float, dy: Float) {
        editorCamYaw = (editorCamYaw + dx * 0.4f) % 360f
        editorCamPitch = (editorCamPitch + dy * 0.3f).coerceIn(-5f, 85f)
    }

    fun zoom(factor: Float) {
        editorCamDistance = (editorCamDistance * factor).coerceIn(2f, 120f)
    }

    fun setEditorTarget(target: Vec3) { editorCamTarget = target }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                synchronized(pendingTouches) {
                    pendingTouches.add(TouchAction.Down(id, event.getX(idx), event.getY(idx)))
                }
            }
            MotionEvent.ACTION_MOVE -> {
                synchronized(pendingTouches) {
                    for (i in 0 until event.pointerCount) {
                        pendingTouches.add(TouchAction.Move(event.getPointerId(i), event.getX(i), event.getY(i)))
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                synchronized(pendingTouches) {
                    pendingTouches.add(TouchAction.Up(event.getPointerId(idx)))
                }
            }
            MotionEvent.ACTION_CANCEL -> synchronized(pendingTouches) {
                pendingTouches.add(TouchAction.Reset)
            }
        }
        return true
    }

    private inner class Renderer : GLSurfaceView.Renderer {
        // AssetProvider is read through the surface's volatile field so the UI
        // thread can swap it (e.g. editor project -> play-mode provider) without
        // recreating the renderer.
        private val providerAdapter = object : SceneRenderer.AssetProvider {
            override fun bitmap(assetId: String, maxSize: Int) =
                assetProvider?.bitmap(assetId, maxSize)

            override fun material(id: String?) = assetProvider?.material(id)

            override fun findMaterialIn(world: World, id: String?) =
                assetProvider?.findMaterialIn(world, id) ?: com.ugse.studio.model.Material()
        }
        private var activeQuality = quality
        private var sceneRenderer = SceneRenderer(providerAdapter, quality)
        private var lastNanos = 0L
        private var firstFrame = true
        private var renderTimeMs = 0f

        /** True while the current gesture is steering the joystick. */
        private var joystickActive = false

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            sceneRenderer.onSurfaceCreated()
            lastNanos = 0L
            firstFrame = true
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            sceneRenderer.onSurfaceChanged(width, height)
            lastSurfaceW = width.coerceAtLeast(1)
            lastSurfaceH = height.coerceAtLeast(1)
        }

        override fun onDrawFrame(gl: GL10?) {
            // Quality is switchable from the editor: rebuild the renderer (shadow
            // map size and post passes are baked in at construction).
            if (quality != activeQuality) {
                sceneRenderer.dispose()
                activeQuality = quality
                sceneRenderer = SceneRenderer(providerAdapter, quality)
                sceneRenderer.onSurfaceCreated()
                sceneRenderer.onSurfaceChanged(lastSurfaceW, lastSurfaceH)
            }
            val now = System.nanoTime()
            val dt = if (lastNanos == 0L) 0.016f else ((now - lastNanos) / 1_000_000_000.0).toFloat()
            lastNanos = now
            val current = world ?: return
            drainTouches(current)
            current.update(dt)
            handleEvents(current)

            val startRender = System.nanoTime()
            sceneRenderer.render(current, lastSurfaceW, lastSurfaceH)
            if (showEditorOverlay) {
                val eye = editorEye()
                val vp = sceneRenderer.editorViewProjection(
                    current, lastSurfaceW.toFloat() / lastSurfaceH, eye, editorCamTarget
                )
                sceneRenderer.renderEditorOverlay(
                    current,
                    vp,
                    selectedObjectId?.let { current.byId(it) },
                    showGrid = true,
                    showGizmo = true
                )
            }
            renderTimeMs = (System.nanoTime() - startRender) / 1_000_000f
            current.stats.drawCalls = sceneRenderer.drawCalls
            current.stats.spriteCount = sceneRenderer.spriteCount
            if (firstFrame) {
                firstFrame = false
                callbacks?.onLog("log", "Renderer ready: OpenGL ES 3.0, ${sceneRenderer.triangleCount} tris")
            }
        }

        private fun editorEye(): Vec3 {
            val yaw = Math.toRadians(editorCamYaw.toDouble())
            val pitch = Math.toRadians(editorCamPitch.toDouble())
            val x = editorCamTarget.x + (Math.sin(yaw) * Math.cos(pitch) * editorCamDistance).toFloat()
            val y = editorCamTarget.y + (Math.sin(pitch) * editorCamDistance).toFloat()
            val z = editorCamTarget.z + (Math.cos(yaw) * Math.cos(pitch) * editorCamDistance).toFloat()
            return Vec3(x, y, z)
        }

        private fun drainTouches(current: World) {
            val actions: List<TouchAction>
            synchronized(pendingTouches) {
                if (pendingTouches.isEmpty()) return
                actions = pendingTouches.toList()
                pendingTouches.clear()
            }
            for (a in actions) {
                when (a) {
                    is TouchAction.Down -> {
                        current.input.touchDown(a.id, Vec2(a.x, a.y))
                        // Touch = pick in the editor viewport, or a virtual button in play mode.
                        val vp = sceneRenderer.editorViewProjection(
                            current, lastSurfaceW.toFloat() / lastSurfaceH, editorEye(), editorCamTarget
                        )
                        val ray = sceneRenderer.rayFromScreen(vp, a.x, a.y, lastSurfaceW, lastSurfaceH)
                        val hit = current.physics3D.pick(ray, 200f)
                        callbacks?.onTouchPicked(a.x, a.y, hit?.first?.id)

                        val button = uiButtonAt(current, a.x, a.y)
                        if (button != null) {
                            // A virtual button was pressed: do not start a joystick
                            // drag, otherwise movement and jump fight each other.
                            val (obj, btn) = button
                            current.input.held.add(btn.action)
                            current.input.pressKey(btn.action)
                            if (btn.action == "jump") current.input.jumpPressed = true
                            if (btn.action == "fire" || btn.action == "action") current.input.actionHeld = true
                            current.events.emit(
                                com.ugse.studio.engine.GameEventBus.Event.UiPressed(obj.id, btn.action)
                            )
                        } else if (!hasJoystick(current)) {
                            // Classic full-screen control: drag anywhere to steer and
                            // tap to act (the sample games rely on this).
                            current.input.jumpPressed = true
                            updateJoystick(current, a.x, a.y)
                            joystickActive = true
                        } else if (uiJoystickAt(current, a.x, a.y) != null) {
                            updateJoystick(current, a.x, a.y)
                            joystickActive = true
                        } else {
                            // Tap outside the stick's area still acts.
                            current.input.jumpPressed = true
                            joystickActive = false
                        }
                    }
                    is TouchAction.Move -> {
                        current.input.touchMove(a.id, Vec2(a.x, a.y))
                        // Only drags that began on the stick steer; a thumb sliding
                        // off a virtual button must not move the player.
                        if (joystickActive && uiButtonAt(current, a.x, a.y) == null) {
                            updateJoystick(current, a.x, a.y)
                        }
                    }
                    is TouchAction.Up -> {
                        current.input.touchUp(a.id)
                        current.input.held.toList().forEach { current.input.releaseKey(it) }
                        current.input.held.clear()
                        current.input.actionHeld = false
                        if (current.input.touchesDown.isEmpty()) {
                            // Nothing is pressed any more: recentre the stick.
                            current.input.axis = Vec2.Zero
                            current.input.jumpHeld = false
                            joystickActive = false
                        }
                    }
                    is TouchAction.Reset -> {
                        current.input.clear()
                    }
                    is TouchAction.Pick -> {
                        val vp = sceneRenderer.editorViewProjection(
                            current, lastSurfaceW.toFloat() / lastSurfaceH, editorEye(), editorCamTarget
                        )
                        val ray = sceneRenderer.rayFromScreen(vp, a.x, a.y, lastSurfaceW, lastSurfaceH)
                        val hit = current.physics3D.pick(ray, 200f)
                        callbacks?.onTouchPicked(a.x, a.y, hit?.first?.id)
                    }
                }
            }
        }

        /** Screen radius the renderer uses for a virtual button (it clamps there too). */
        private fun touchRadius(radius: Float, w: Int, h: Int): Float =
            radius.coerceIn(20f, minOf(w, h) / 3f)

        /** Joystick radius used by the renderer, in physical pixels. */
        private fun joystickRadius(radius: Float, w: Int, h: Int): Float =
            radius.coerceIn(24f, minOf(w, h) / 2.5f)

        private fun hasJoystick(current: World): Boolean =
            current.uiObjects().any { it.definition.component<com.ugse.studio.model.UiJoystick>() != null }

        /**
         * The touch button under a screen point, paired with its object (the
         * event carries the object id so scripts know which button fired).
         */
        private fun uiButtonAt(
            current: World, x: Float, y: Float
        ): Pair<ObjectRuntime, com.ugse.studio.model.UiTouchButton>? {
            for (obj in current.uiObjects()) {
                val btn = obj.definition.component<com.ugse.studio.model.UiTouchButton>() ?: continue
                if (!btn.enabled) continue
                val radius = touchRadius(btn.radius, lastSurfaceW, lastSurfaceH)
                if (hitUi(x, y, lastSurfaceW, lastSurfaceH, btn.anchor, radius)) return obj to btn
            }
            return null
        }

        /** Joystick hit test against the area the renderer draws the stick in. */
        private fun uiJoystickAt(current: World, x: Float, y: Float): com.ugse.studio.model.UiJoystick? {
            for (obj in current.uiObjects()) {
                val joy = obj.definition.component<com.ugse.studio.model.UiJoystick>() ?: continue
                if (!joy.enabled) continue
                val radius = joystickRadius(joy.radius, lastSurfaceW, lastSurfaceH)
                if (hitUi(x, y, lastSurfaceW, lastSurfaceH, joy.anchor, radius * 1.6f)) return joy
            }
            return null
        }

        /** Hit test in the same screen space the renderer draws thumb controls in. */
        private fun hitUi(
            x: Float, y: Float, w: Int, h: Int, anchor: String, radius: Float
        ): Boolean {
            val margin = 60f
            val cx = when (anchor) {
                "bottomRight", "topRight" -> w - margin - radius
                "center" -> w / 2f
                else -> margin + radius
            }
            val cy = when (anchor) {
                "topRight", "topLeft" -> margin + radius
                "center" -> h / 2f
                else -> h - margin - radius
            }
            val dx = x - cx
            val dy = y - cy
            // A little generosity: thumbs overshoot and the visual is round.
            return dx * dx + dy * dy <= (radius * 1.35f) * (radius * 1.35f)
        }

        private fun updateJoystick(current: World, x: Float, y: Float) {
            val joy = current.uiObjects().mapNotNull { it.definition.component<com.ugse.studio.model.UiJoystick>() }
                .firstOrNull { it.enabled } ?: run {
                // Fall back to a full-screen drag joystick so touch movement
                // always works in play mode, even without UI objects.
                val cx = lastSurfaceW * 0.25f
                val cy = lastSurfaceH * 0.75f
                val dx = (x - cx) / (lastSurfaceW * 0.25f)
                val dy = (y - cy) / (lastSurfaceH * 0.25f)
                current.input.axis = Vec2(
                    dx.coerceIn(-1f, 1f),
                    -dy.coerceIn(-1f, 1f) // screen y grows down, gameplay y grows up
                )
                return
            }
            val radius = joystickRadius(joy.radius, lastSurfaceW, lastSurfaceH)
            val margin = 60f
            val cx = if (joy.anchor.endsWith("Right")) lastSurfaceW - margin - radius else margin + radius
            val cy = if (joy.anchor.startsWith("Top")) margin + radius else lastSurfaceH - margin - radius
            val dx = (x - cx) / radius
            val dy = (y - cy) / radius
            current.input.axis = Vec2(dx.coerceIn(-1f, 1f), -dy.coerceIn(-1f, 1f))
        }

        private fun handleEvents(current: World) {
            // Events are pushed to listeners as they are emitted; listeners are
            // installed by the player on the GL thread during setup.
            for (e in current.events.pending()) {
                when (e) {
                    is com.ugse.studio.engine.GameEventBus.Event.SceneRequest -> callbacks?.onSceneRequested(e.sceneId)
                    else -> {}
                }
            }
            current.pendingSceneSwitch?.let { callbacks?.onSceneRequested(it) }
            callbacks?.onFrameStats(current.stats.fps, renderTimeMs, sceneRenderer.drawCalls, current.objects.size)
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        rendererInstance = null
    }
}
