package com.ugse.studio.engine

import com.ugse.studio.model.AudioSource
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.Camera3D
import com.ugse.studio.model.CharacterController2D
import com.ugse.studio.model.CharacterController3D
import com.ugse.studio.model.Collider2D
import com.ugse.studio.model.Collider3D
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Light
import com.ugse.studio.model.MeshRenderer
import com.ugse.studio.model.ParticleEmitter2D
import com.ugse.studio.model.ParticleEmitter3D
import com.ugse.studio.model.Project
import com.ugse.studio.model.Rigidbody2D
import com.ugse.studio.model.Rigidbody3D
import com.ugse.studio.model.Scene
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.UiButton
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Live, mutable instance of a [Scene]. Created by the editor for Play mode and
 * by the exported player at runtime; the editor's authored data is never
 * mutated, so Stop always restores the exact previous state.
 */
class World(
    val project: Project,
    val sceneId: String,
    val mode: Mode = Mode.Play
) {
    enum class Mode {
        /** Full simulation with scripts, physics, audio and UI. */
        Play,

        /** Viewer used by the 2D/3D editor viewports (no scripts, no gravity). */
        EditorPreview
    }

    var projectSnapshot: Project = project
        private set

    var scene: Scene = project.scene(sceneId) ?: project.startScene ?: Scene()
        private set

    val objects = ArrayList<ObjectRuntime>()
    private val byId = HashMap<String, ObjectRuntime>()
    private val byName = HashMap<String, MutableList<ObjectRuntime>>()

    /** Seconds since the world started, advanced by [update]. */
    var time: Float = 0f
        private set
    var frame: Long = 0L
        private set
    var paused: Boolean = false
    var timeScale: Float = 1f

    val input = InputState()
    val events = GameEventBus()
    val stats = FrameStats()

    var physics2D: Physics2D = Physics2D(this)
        private set
    var physics3D: Physics3D = Physics3D(this)
        private set
    var particles2D: ParticleRuntime2D = ParticleRuntime2D(this)
        private set
    var particles3D: ParticleRuntime3D = ParticleRuntime3D(this)
        private set
    var animation: AnimationRuntime = AnimationRuntime(this)
        private set

    /** Set by the host (editor player / exported player). */
    var behaviourHost: BehaviourHost? = null
    var audio: AudioSink? = null

    /** Objects spawned this frame; appended after iteration to avoid CME. */
    private val pendingSpawns = ArrayList<GameObject>()
    private val pendingDestroy = HashSet<String>()

    /** Requests the host to switch scenes (handled outside the world). */
    var pendingSceneSwitch: String? = null
        private set

    /** Clears the per-frame input flags at the end of a frame. */
    fun endInputFrame() {
        input.endFrame()
    }

    /**
     * Drops this frame's input flags without dispatching them. Used while the
     * game is paused: `update()` returns early, so press flags would otherwise
     * pile up and fire all at once on resume.
     */
    fun clearInputFrame() {
        input.endFrame()
    }

    /** Latency (seconds) for spawned-object cleanup and self-destroy. */
    private var startEmitted = false

    /**
     * Marks `onStart` as already dispatched.
     *
     * A host that dispatches start for itself (the play session does, so scripts
     * exist before the first frame) calls this; otherwise [update] would fire
     * every `onStart` a second time on the first frame.
     */
    fun markStarted() {
        startEmitted = true
    }

    init {
        reset()
    }

    // ------------------------------------------------------------------ setup

    fun reset() {
        scene = projectSnapshot.scene(sceneId) ?: projectSnapshot.startScene ?: Scene()
        objects.clear()
        byId.clear()
        byName.clear()
        time = 0f
        frame = 0
        paused = false
        startEmitted = false
        pendingSpawns.clear()
        pendingDestroy.clear()
        physics2D = Physics2D(this)
        physics3D = Physics3D(this)
        particles2D = ParticleRuntime2D(this)
        particles3D = ParticleRuntime3D(this)
        animation = AnimationRuntime(this)
        for (def in scene.rootEntities()) addObjectInternal(def, forceInstantiate = true)
        physics2D.rebuild()
        physics3D.rebuild()
    }

    private fun addObjectInternal(def: GameObject, forceInstantiate: Boolean): ObjectRuntime? {
        if (mode == Mode.EditorPreview && !def.active) return null
        val rt = ObjectRuntime(def)
        objects.add(rt)
        byId[rt.id] = rt
        byName.getOrPut(rt.name) { ArrayList() }.add(rt)
        if (mode == Mode.Play) {
            for (c in def.components) {
                if (c is AudioSource && c.playOnAwake && c.enabled) {
                    audio?.play(
                        assetId = c.assetId ?: continue,
                        volume = c.volume * audioBusMultiplier(c.bus),
                        pitch = c.pitch,
                        loop = c.loop,
                        spatial = c.spatial,
                        position = def.position,
                        bus = c.bus
                    )
                }
            }
        }
        if (!forceInstantiate) return rt
        return rt
    }

    fun spawn(def: GameObject): ObjectRuntime? {
        pendingSpawns.add(def)
        return null
    }

    fun spawnImmediate(def: GameObject): ObjectRuntime? = addObjectInternal(def, true)?.also {
        physics2D.rebuild()
        physics3D.rebuild()
    }

    fun destroy(id: String) {
        pendingDestroy.add(id)
    }

    fun find(name: String): ObjectRuntime? = byName[name]?.firstOrNull { it.active }

    fun findTagged(tag: String): List<ObjectRuntime> = objects.filter { it.active && it.tag == tag }

    fun byId(id: String?): ObjectRuntime? = id?.let { byId[it] }

    fun byNameLike(query: String): List<ObjectRuntime> =
        objects.filter { it.name.contains(query, ignoreCase = true) }

    fun camera2D(): ObjectRuntime? =
        objects.firstOrNull { it.active && it.definition.component<Camera2D>()?.enabled == true }

    fun camera3D(): ObjectRuntime? =
        objects.firstOrNull { it.active && it.definition.component<Camera3D>()?.enabled == true }

    fun lights(): List<ObjectRuntime> =
        objects.filter { it.active && it.definition.component<Light>()?.enabled == true }

    fun loadScene(id: String) {
        // Applied by the host (GameSession) between frames, never mid-update.
        pendingSceneSwitch = id
    }

    /**
     * Rebuilds the world from another scene of the same project and returns the
     * new scene. Physics, particles and animation runtimes are recreated so no
     * body, emitter or clip leaks from the previous scene.
     */
    fun switchTo(newSceneId: String): Scene {
        // Scripts say `loadScene("Boss Room")` as often as they use ids, so both
        // are accepted here (ids are matched first, names case-insensitively).
        val target = projectSnapshot.scene(newSceneId)
            ?: projectSnapshot.scenes.firstOrNull { it.name.equals(newSceneId, ignoreCase = true) }
            ?: scene
        pendingSceneSwitch = null
        scene = target
        objects.clear(); byId.clear(); byName.clear()
        time = 0f; frame = 0; startEmitted = false
        paused = false
        pendingSpawns.clear(); pendingDestroy.clear()
        physics2D = Physics2D(this)
        physics3D = Physics3D(this)
        particles2D = ParticleRuntime2D(this)
        particles3D = ParticleRuntime3D(this)
        animation = AnimationRuntime(this)
        for (def in scene.rootEntities()) addObjectInternal(def, true)
        physics2D.rebuild(); physics3D.rebuild()
        return scene
    }

    fun applySceneSwitch() {
        val target = pendingSceneSwitch ?: return
        switchTo(target)
    }

    // ----------------------------------------------------------------- update

    /**
     * Advances the simulation. [deltaSeconds] is clamped so a stalled frame (GC,
     * app switch) never tunnels objects through the floor.
     */
    fun update(deltaSeconds: Float) {
        stats.beginFrame()
        if (paused) {
            stats.endFrame()
            return
        }
        val dt = (min(deltaSeconds, MAX_DELTA) * timeScale).coerceAtLeast(0f)
        time += dt
        frame++

        if (!startEmitted) {
            startEmitted = true
            if (mode == Mode.Play) {
                for (o in objects.toList()) behaviourHost?.dispatchStart(o)
            }
        }

        if (mode == Mode.Play) {
            for (o in objects.toList()) {
                if (!o.active) continue
                behaviourHost?.dispatchUpdate(o, dt)
            }
            events.drain()
        }

        // Input events are dispatched after every object updated, so a handler
        // sees the same frame's physics step, and before the host clears the
        // per-frame flags.
        if (mode == Mode.Play) dispatchInputEvents()

        // Physics runs on a fixed step so behaviour is identical on 30, 60 and
        // 120 Hz displays.
        physicsAccumulator += dt
        var steps = 0
        while (physicsAccumulator >= FIXED_STEP && steps < MAX_STEPS) {
            physics2D.step(FIXED_STEP)
            physics3D.step(FIXED_STEP)
            physicsAccumulator -= FIXED_STEP
            steps++
        }
        if (steps == MAX_STEPS) physicsAccumulator = 0f

        particles2D.step(dt)
        particles3D.step(dt)
        animation.step(dt)

        applyPendingChanges()
        applySceneSwitch()
        updateCameraFollow(dt)
        stats.endFrame(objects.size)
    }

    /**
     * Raises `onKey`, `onTouch` and `onButton` for everything that happened
     * this frame.
     *
     * Who gets what: a virtual touch button's own script receives the press as
     * `onButton` (so a button can be wired to a script without knowing object
     * ids), and every script sees the press globally as well. Keyboard presses
     * are always global - a keyboard key does not belong to an object.
     */
    private fun dispatchInputEvents() {
        val host = behaviourHost ?: return
        for (key in input.justPressedKeys()) host.dispatchGlobalEvent("onKey", key)
        for ((_, p) in input.touchesJustDown) host.dispatchTouch(p.x, p.y)
        for (action in input.justPressedButtons()) {
            // The button's own script gets a targeted event, everything else
            // (a game manager listening for "jump") gets the global one - and
            // never both, so one press runs one handler.
            val owners = uiObjects().filter { obj ->
                val btn = obj.definition.component<com.ugse.studio.model.UiTouchButton>()
                btn != null && btn.action.equals(action, ignoreCase = true)
            }
            for (obj in owners) host.dispatchEvent(obj, "onButton", action)
            host.dispatchGlobalEvent("onButton", action, owners.mapTo(HashSet()) { it.id })
        }
    }

    private var physicsAccumulator = 0f

    private fun applyPendingChanges() {
        if (pendingSpawns.isNotEmpty()) {
            for (def in pendingSpawns) addObjectInternal(def, true)
            pendingSpawns.clear()
            physics2D.rebuild()
            physics3D.rebuild()
        }
        if (pendingDestroy.isNotEmpty()) {
            val ids = HashSet(pendingDestroy)
            pendingDestroy.clear()
            // Also destroy children of destroyed objects.
            var changed = true
            while (changed) {
                changed = false
                for (o in objects) {
                    val pid = o.definition.parentId
                    if (pid != null && pid in ids && ids.add(o.id)) changed = true
                }
            }
            val it = objects.iterator()
            while (it.hasNext()) {
                val o = it.next()
                if (o.id in ids) {
                    behaviourHost?.dispatchDestroy(o)
                    o.definition.components.filterIsInstance<AudioSource>().forEach { a ->
                        a.assetId?.let { audio?.stop(it) }
                    }
                    it.remove()
                }
            }
            for (id in ids) byId.remove(id)
            byName.clear()
            for (o in objects) byName.getOrPut(o.name) { ArrayList() }.add(o)
            physics2D.rebuild()
            physics3D.rebuild()
        }
    }

    private fun updateCameraFollow(dt: Float) {
        for (o in objects) {
            if (!o.active) continue
            val cam2 = o.definition.component<Camera2D>()
            if (cam2 != null && cam2.followTargetId != null) {
                val target = byId[cam2.followTargetId]
                if (target != null) {
                    val k = MathUtil.clamp01(cam2.followSmoothing * dt)
                    val np = MathUtil.lerp(o.position, target.position, k)
                    o.position = Vec3(np.x, np.y, o.position.z)
                }
            }
            val cam3 = o.definition.component<Camera3D>()
            if (cam3 != null && cam3.followTargetId != null) {
                val target = byId[cam3.followTargetId] ?: continue
                val yaw = o.rotation.y
                val behind = Mat4.rotationY(yaw).transformDirection(Vec3(0f, 0f, 1f)) * cam3.followDistance
                val desired = Vec3(target.position.x + behind.x, target.position.y + cam3.followHeight,
                    target.position.z + behind.z)
                val k = MathUtil.clamp01(6f * dt)
                o.position = MatUtil_lerp(o.position, desired, k)
            }
        }
    }

    private fun MatUtil_lerp(a: Vec3, b: Vec3, t: Float) = Vec3(
        MathUtil.lerp(a.x, b.x, t), MathUtil.lerp(a.y, b.y, t), MathUtil.lerp(a.z, b.z, t)
    )

    private fun audioBusMultiplier(bus: String): Float = when (bus) {
        "music" -> projectSnapshot.settings.audioMusicVolume
        "voice" -> projectSnapshot.settings.audioSfxVolume
        else -> projectSnapshot.settings.audioSfxVolume
    } * projectSnapshot.settings.audioMasterVolume

    /** Applies `project` (e.g. after the user edits during Play) to the live scene. */
    fun rebindProject(updated: Project) {
        projectSnapshot = updated
        val oldActive = objects.associate { it.id to it.active }
        objects.clear(); byId.clear(); byName.clear()
        scene = updated.scene(sceneId) ?: scene
        for (def in scene.rootEntities()) {
            val rt = addObjectInternal(def, true) ?: continue
            oldActive[def.id]?.let { rt.active = it }
        }
        physics2D.rebuild(); physics3D.rebuild()
    }

    // ---------------------------------------------------------------- queries

    /** Objects with a sprite/animated sprite, sorted by sorting order then y. */
    fun spriteObjects(): List<ObjectRuntime> = objects.filter { it.active && it.visible && it.hasDrawable2D() }

    fun meshObjects(): List<ObjectRuntime> = objects.filter {
        it.active && it.visible && it.definition.component<MeshRenderer>()?.enabled == true
    }

    fun tilemaps(): List<Pair<ObjectRuntime, TilemapRenderer>> = objects.mapNotNull { o ->
        val t = o.definition.component<TilemapRenderer>()
        if (o.active && o.visible && t != null && t.enabled) o to t else null
    }

    fun particleEmitters2D(): List<Pair<ObjectRuntime, ParticleEmitter2D>> = objects.mapNotNull { o ->
        val p = o.definition.component<ParticleEmitter2D>()
        if (o.active && p != null && p.enabled) o to p else null
    }

    fun particleEmitters3D(): List<Pair<ObjectRuntime, ParticleEmitter3D>> = objects.mapNotNull { o ->
        val p = o.definition.component<ParticleEmitter3D>()
        if (o.active && p != null && p.enabled) o to p else null
    }

    fun uiObjects(): List<ObjectRuntime> = objects.filter {
        it.active && it.definition.components.any { c ->
            c is com.ugse.studio.model.UiComponent && c.enabled
        }
    }

    fun graphsFor(rt: ObjectRuntime): List<VisualGraph> {
        val comps = rt.definition.components.filterIsInstance<com.ugse.studio.model.ScriptComponent>()
        if (comps.isEmpty()) return emptyList()
        val ids = comps.flatMap { it.scriptIds }
        return ids.mapNotNull { id -> projectSnapshot.graph(id) ?: projectSnapshot.graphs.firstOrNull { it.id == id } }
    }

    /** Deterministic random source for gameplay (seeded by the world). */
    val random: Random = Random(0x51ED)

    fun toast(text: String) = events.log("log", text)

    companion object {
        const val FIXED_STEP = 1f / 60f
        const val MAX_DELTA = 1f / 20f
        const val MAX_STEPS = 5
    }
}

/** Mutable, per-instance state of a [GameObject]. */
class ObjectRuntime(val definition: GameObject) {
    val id: String get() = definition.id
    val name: String get() = definition.name
    /** Runtime tag; starts as the authored tag and can be changed by scripts. */
    var runtimeTag: String = definition.tag
    val tag: String get() = runtimeTag

    var position: Vec3 = definition.position
    var rotation: Vec3 = definition.rotation
    var scale: Vec3 = definition.scale
    var velocity: Vec3 = Vec3.Zero
    var active: Boolean = definition.active
    var visible: Boolean = definition.visible
    var grounded: Boolean = false
    var jumpCooldown: Float = 0f
    var coyoteTimer: Float = 0f
    var extraJumps: Int = 0

    /** Purely runtime values written by scripts (score, health, ...). */
    val state = HashMap<String, Float>()
    val stateStrings = HashMap<String, String>()

    /** Current animation playback, driven by [AnimationRuntime]. */
    var clipId: String? = null
    var clipTime: Float = 0f
    var clipFrame: Int = 0

    var lightRange: Float = 0f

    /**
     * Text override for UI text objects, written by `setText("Hud", "...")`.
     * null means "use the authored UiText.text".
     */
    var runtimeText: String? = null

    /** Visible string for a UI text object (runtime override wins). */
    val displayText: String get() = runtimeText
        ?: definition.component<com.ugse.studio.model.UiText>()?.text.orEmpty()

    /** Last grounded state reported by the 3D character controller. */
    var characterGroundedState: Boolean = false

    fun hasDrawable2D(): Boolean = definition.components.any {
        (it is com.ugse.studio.model.SpriteRenderer || it is com.ugse.studio.model.AnimatedSprite) &&
            it.enabled
    }

    fun collisionLayer(): Int = definition.component<Rigidbody2D>()?.layer
        ?: definition.component<Rigidbody3D>()?.layer ?: 1

    fun collisionMask(): Int = definition.component<Rigidbody2D>()?.mask
        ?: definition.component<Rigidbody3D>()?.mask ?: 0xFF

    fun body2D(): Rigidbody2D? = definition.component<Rigidbody2D>()
    fun collider2D(): Collider2D? = definition.component<Collider2D>()
    fun character2D(): CharacterController2D? = definition.component<CharacterController2D>()
    fun body3D(): Rigidbody3D? = definition.component<Rigidbody3D>()
    fun collider3D(): Collider3D? = definition.component<Collider3D>()
    fun character3D(): CharacterController3D? = definition.component<CharacterController3D>()

    /** World-space AABB used by both physics and picking. */
    fun aabb2D(): Aabb? {
        val c = collider2D()
        val p = position
        return when {
            c != null && c.enabled -> Aabb.fromCenterSize(
                Vec3(p.x + c.offset.x, p.y + c.offset.y, 0f),
                if (c.shape == com.ugse.studio.model.ColliderShape2D.Box)
                    Vec3(c.width * scale.x, c.height * scale.y, 1f)
                else Vec3(c.radius * 2 * scale.x, c.radius * 2 * scale.y, 1f)
            )
            else -> {
                val sprite = definition.component<com.ugse.studio.model.SpriteRenderer>()
                    ?: definition.component<com.ugse.studio.model.AnimatedSprite>()
                    ?: return null
                val w = when (sprite) {
                    is com.ugse.studio.model.SpriteRenderer -> sprite.width
                    is com.ugse.studio.model.AnimatedSprite -> sprite.width
                    else -> 64f
                }
                val h = when (sprite) {
                    is com.ugse.studio.model.SpriteRenderer -> sprite.height
                    is com.ugse.studio.model.AnimatedSprite -> sprite.height
                    else -> 64f
                }
                Aabb.fromCenterSize(p, Vec3(w * scale.x, h * scale.y, 1f))
            }
        }
    }

    fun aabb3D(): Aabb? {
        val col = collider3D() ?: return null
        val s = col.size
        val center = position + Vec3(col.center.x * scale.x, col.center.y * scale.y, col.center.z * scale.z)
        return when (col.shape) {
            "sphere" -> Aabb.fromCenterSize(center, Vec3.of(col.radius * 2 * max(scale.x, max(scale.y, scale.z))))
            "capsule" -> Aabb.fromCenterSize(center, Vec3(col.radius * 2 * scale.x, col.height * scale.y,
                col.radius * 2 * scale.z))
            else -> Aabb.fromCenterSize(center, Vec3(s.x * scale.x, s.y * scale.y, s.z * scale.z))
        }
    }

    fun addComponent(c: com.ugse.studio.model.Component) {
        replaceDefinition(definition.addComponent(c))
    }

    fun replaceDefinition(updated: GameObject) {
        // ObjectRuntime.definition is a val; components edited at runtime are
        // stored separately and merged when the object is re-read.
        extraComponents.addAll(updated.components.filterNot { n ->
            definition.components.any { ComponentCodec.typeOf(it) == ComponentCodec.typeOf(n) }
        })
    }

    private val extraComponents = ArrayList<com.ugse.studio.model.Component>()

    fun componentOrNull(type: String): com.ugse.studio.model.Component? =
        definition.components.firstOrNull { ComponentCodec.typeOf(it) == type }
            ?: extraComponents.firstOrNull { ComponentCodec.typeOf(it) == type }

    fun withPosition(p: Vec3): ObjectRuntime { position = p; return this }
}

/** Keyboard/virtual-control state, updated by the host each frame. */
class InputState {
    /** Normalised movement axis: x = horizontal, y = vertical. */
    var axis: Vec2 = Vec2.Zero
    var jumpPressed: Boolean = false
    var jumpHeld: Boolean = false
    var runHeld: Boolean = false
    var actionHeld: Boolean = false

    /** Virtual buttons currently held, by their `action` name. */
    val held = HashSet<String>()

    /** Set of key names pressed this frame (keyboard or virtual). */
    private val keysDown = HashSet<String>()
    private val keysJustPressed = HashSet<String>()

    /** Touch events in screen pixels for scripts and UI hit-testing. */
    val touchesDown = HashMap<Int, Vec2>()
    val touchesJustDown = ArrayList<Pair<Int, Vec2>>()
    val touchesJustUp = ArrayList<Pair<Int, Vec2>>()

    fun pressKey(name: String) {
        if (keysDown.add(name.lowercase())) keysJustPressed.add(name.lowercase())
    }

    fun releaseKey(name: String) {
        keysDown.remove(name.lowercase())
    }

    fun isKeyDown(name: String) = keysDown.contains(name.lowercase())
    fun wasKeyPressed(name: String) = keysJustPressed.contains(name.lowercase())
    fun heldAction(action: String) = held.contains(action)

    /** Keys pressed this frame, for `onKey` dispatch. */
    fun justPressedKeys(): List<String> = keysJustPressed.toList()

    /** Virtual buttons pressed this frame, for `onButton` dispatch. */
    fun justPressedButtons(): List<String> = held.filter { it.lowercase() in keysJustPressed }

    fun touchDown(id: Int, p: Vec2) {
        touchesDown[id] = p
        touchesJustDown.add(id to p)
    }

    fun touchMove(id: Int, p: Vec2) { if (touchesDown.containsKey(id)) touchesDown[id] = p }

    fun touchUp(id: Int) {
        val p = touchesDown.remove(id) ?: return
        touchesJustUp.add(id to p)
    }

    /** Call at the end of a frame. */
    fun endFrame() {
        keysJustPressed.clear()
        touchesJustDown.clear()
        touchesJustUp.clear()
        jumpPressed = false
    }

    fun clear() {
        held.clear(); keysDown.clear(); keysJustPressed.clear()
        touchesDown.clear(); touchesJustDown.clear(); touchesJustUp.clear()
        axis = Vec2.Zero; jumpPressed = false; jumpHeld = false
    }
}

/** Channel-based event bus used by the scripting layer. */
class GameEventBus {
    sealed interface Event {
        data class Collision(val aId: String, val bId: String, val tag: String, val trigger: Boolean) : Event
        data class Trigger(val aId: String, val bId: String, val entered: Boolean) : Event
        data class UiPressed(val objectId: String, val action: String) : Event
        data class Log(val level: String, val message: String) : Event
        data class SceneRequest(val sceneId: String) : Event
        data class TextUpdate(val objectId: String, val text: String) : Event
        data class Haptic(val millis: Int) : Event
    }

    private val queue = ArrayList<Event>()
    val listeners = ArrayList<(Event) -> Unit>()

    fun emit(e: Event) { queue.add(e); listeners.forEach { it(e) } }
    fun log(level: String, message: String) = emit(Event.Log(level, message))

    fun drain() {
        queue.clear()
    }

    fun pending(): List<Event> = queue.toList()
}

/** Frame timing + counters surfaced in the performance overlay. */
class FrameStats {
    var fps: Float = 0f
        private set
    var frameMs: Float = 0f
        private set
    var drawCalls: Int = 0
    var spriteCount: Int = 0
    var objectCount: Int = 0

    private var lastFrameNanos = 0L
    private var accumulated = 0f
    private var framesInWindow = 0
    private var beginNanos = 0L

    fun beginFrame() {
        beginNanos = System.nanoTime()
        val now = beginNanos
        if (lastFrameNanos != 0L) {
            val dt = (now - lastFrameNanos) / 1_000_000_000.0
            accumulated += dt.toFloat()
            framesInWindow++
            if (accumulated >= 0.5f) {
                fps = framesInWindow / accumulated
                frameMs = accumulated * 1000f / framesInWindow
                accumulated = 0f
                framesInWindow = 0
            }
        }
        lastFrameNanos = now
    }

    fun endFrame(objects: Int = 0) {
        objectCount = objects
    }

    fun reset() {
        fps = 0f; frameMs = 0f; drawCalls = 0; lastFrameNanos = 0L
        accumulated = 0f; framesInWindow = 0
    }
}

/** Callback surface implemented by the scripting host. */
interface BehaviourHost {
    fun dispatchStart(obj: ObjectRuntime)
    fun dispatchUpdate(obj: ObjectRuntime, dt: Float)
    fun dispatchCollision(obj: ObjectRuntime, otherId: String, tag: String)
    fun dispatchDestroy(obj: ObjectRuntime)
    /** Fires a graph event node (`onTouch`, `onKey`, `onButton`, `onTimer`). */
    fun dispatchEvent(obj: ObjectRuntime, nodeType: String, arg: String)
    fun reload()

    /**
     * Fires an input event on every script/graph, not just one object's.
     *
     * Input is global: a keyboard press does not belong to an object, so the
     * host fans it out to every instance that defines the handler. A host that
     * does not run scripts can leave the default no-op. [except] names objects
     * that already received the event directly, so nothing fires twice.
     */
    fun dispatchGlobalEvent(nodeType: String, arg: String, except: Set<String> = emptySet()) {}

    /**
     * `onTouch(x, y)` in screen pixels. Hosts that only understand the
     * coordinate-less form still get the event.
     */
    fun dispatchTouch(x: Float, y: Float) { dispatchGlobalEvent("onTouch", "") }
}
