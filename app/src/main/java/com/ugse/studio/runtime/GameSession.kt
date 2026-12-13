package com.ugse.studio.runtime

import android.content.Context
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.engine.AudioSink
import com.ugse.studio.engine.GameEventBus
import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.engine.android.HapticFeedback
import com.ugse.studio.engine.android.ProjectAssetProvider
import com.ugse.studio.engine.android.UgseAudioEngine
import com.ugse.studio.model.AssetType
import com.ugse.studio.model.Project
import com.ugse.studio.model.UiText
import com.ugse.studio.script.ScriptHost
import com.ugse.studio.script.ScriptRuntime
import kotlin.math.abs

/**
 * One running game: owns the [World], the script runtime, audio and the asset
 * provider. Used identically by Play-in-editor and by the exported player, so
 * "it worked in the editor" means "it works in the game".
 */
class GameSession(
    context: Context,
    private val store: ProjectStore,
    project: Project,
    sceneId: String?,
    val mode: World.Mode = World.Mode.Play,
    private val listener: Listener
) : ScriptHost {

    interface Listener {
        fun onLog(level: String, message: String)
        fun onSceneChange(sceneId: String)
        fun onQuit()
        fun onHudText(objectName: String, text: String)
        fun onScreenShake(strength: Float, duration: Float)
        fun onHaptic(millis: Int)
    }

    var project: Project = project
        private set

    val assetProvider = ProjectAssetProvider(context, store, project)
    val audio = UgseAudioEngine(context).apply {
        setFileResolver { assetId ->
            val asset = project.asset(assetId) ?: return@setFileResolver null
            store.assetPath(project.id, asset.path)
        }
        configureMixer(
            project.settings.audioMasterVolume,
            project.settings.audioMusicVolume,
            project.settings.audioSfxVolume,
            project.settings.audioSfxVolume
        )
    }
    private val haptics = HapticFeedback(context)

    override val world: World = World(project, sceneId ?: project.startScene?.id ?: "", mode)
    val scripts: ScriptRuntime = ScriptRuntime(world, this)
    private var shakeStrength = 0f
    private var shakeTime = 0f
    private var currentObject: ObjectRuntime? = null

    /** Scene that was running last frame, used to notice a requested switch. */
    private var lastSceneId: String? = null

    var paused: Boolean = false
        private set

    init {
        world.behaviourHost = scripts
        world.audio = audio as AudioSink
        world.events.listeners.add { event -> handleEvent(event) }
        // The HUD and scene switching are driven from the event bus.
        scripts.reload()
    }

    fun start() {
        lastSceneId = world.scene.id
        world.reset()
        scripts.reload()
        world.behaviourHost = scripts
        for (o in world.objects.toList()) scripts.dispatchStart(o)
        // The world would otherwise fire onStart again on its first update.
        world.markStarted()
        listener.onLog("log", "Playing scene '${world.scene.name}' (${world.objects.size} objects)")
    }

    fun pause() {
        paused = true
        world.paused = true
        audio.stopAll()
    }

    fun resume() {
        paused = false
        world.paused = false
    }

    fun stop() {
        audio.stopAll()
        audio.release()
        world.events.listeners.clear()
    }

    fun restart() {
        audio.stopAll()
        scripts.reload()
        world.reset()
        world.behaviourHost = scripts
        for (o in world.objects.toList()) scripts.dispatchStart(o)
        world.markStarted()
        listener.onLog("log", "Scene restarted")
    }

    private fun handleEvent(event: GameEventBus.Event) {
        when (event) {
            is GameEventBus.Event.Log -> listener.onLog(event.level, event.message)
            is GameEventBus.Event.SceneRequest -> loadScene(event.sceneId)
            is GameEventBus.Event.Haptic -> listener.onHaptic(event.millis)
            is GameEventBus.Event.UiPressed -> {
                // A UI button can switch scene directly (action = "scene").
                val obj = world.byId(event.objectId) ?: return
                val button = obj.definition.component<com.ugse.studio.model.UiButton>() ?: return
                when (button.action) {
                    "scene" -> button.sceneId?.let { loadScene(it) }
                    "quit" -> listener.onQuit()
                    "script" -> button.onPressedScriptId?.let { scripts.dispatchEvent(obj, "onButton", "pressed") }
                    else -> {}
                }
            }
            is GameEventBus.Event.Collision -> {
                if (event.trigger) listener.onLog("log", "Trigger: ${event.aId} <-> ${event.bId}")
            }
            is GameEventBus.Event.TextUpdate -> {
                listener.onHudText(event.objectId, event.text)
            }
            else -> {}
        }
    }

    // ------------------------------------------------------------- ScriptHost

    override fun selfObject(): ObjectRuntime? = currentObject

    fun setSelf(obj: ObjectRuntime?) { currentObject = obj }

    override fun log(level: String, message: String) = listener.onLog(level, message)

    override fun resolveAsset(name: String): String? {
        if (name.isBlank()) return null
        project.asset(name)?.let { return it.id }
        val byName = project.assets.firstOrNull {
            it.name.equals(name, ignoreCase = true) ||
                it.name.substringBeforeLast('.').equals(name, ignoreCase = true)
        }
        return byName?.id
    }

    override fun playSound(assetId: String, volume: Float, loop: Boolean) {
        val asset = project.asset(assetId) ?: return
        val bus = if (asset.type == AssetType.Music) "music" else "sfx"
        audio.play(assetId, volume, 1f, loop, false, com.ugse.studio.model.Vec3.Zero, bus)
    }

    override fun stopAudio(assetId: String?) {
        if (assetId == null) audio.stopAll() else audio.stop(assetId)
    }

    override fun loadScene(nameOrId: String) {
        val scene = project.scenes.firstOrNull { it.id == nameOrId }
            ?: project.scenes.firstOrNull { it.name.equals(nameOrId, ignoreCase = true) }
        if (scene == null) {
            log("warn", "Scene '$nameOrId' not found")
            return
        }
        // Switch inside this session: the renderer already owns `world`, so a
        // host-side activity swap would restart the game instead of continuing.
        switchScene(scene.id)
    }

    /**
     * Loads another scene of the same project in place: objects are rebuilt from
     * the authored definitions, scripts are recompiled and re-fired, and the
     * event listeners that carry HUD/scene events stay attached.
     */
    fun switchScene(sceneId: String, announce: Boolean = true) {
        val target = project.scene(sceneId) ?: return
        lastSceneId = target.id
        audio.stopAll()
        world.switchTo(target.id)
        scripts.reload()
        world.behaviourHost = scripts
        for (o in world.objects.toList()) scripts.dispatchStart(o)
        world.markStarted()
        if (announce) listener.onLog("log", "Loaded scene '${target.name}'")
        listener.onSceneChange(target.id)
    }

    override fun restartScene() {
        // Restart means "reload the scene we are in", not "go back to the first".
        switchScene(world.scene.id, announce = false)
        listener.onLog("log", "Scene restarted")
    }

    /**
     * Called by the host after every frame.
     *
     * A script's `loadScene` only queues the switch on the world (it must not
     * rebuild the object list while that object's `onUpdate` is running), so the
     * session applies it here and recompiles the scripts for the new scene.
     *
     * Input events are *not* dispatched here: [World.update] raises `onKey`,
     * `onTouch` and `onButton` itself, so every host (editor, exported player,
     * headless checks) behaves identically.
     */
    fun endFrame() {
        val pending = world.pendingSceneSwitch
        if (pending != null && pending != lastSceneId) {
            switchScene(pending)
        }
        lastSceneId = world.scene.id
    }

    override fun requestText(objectName: String, text: String) {
        listener.onHudText(objectName, text)
    }

    override fun haptic(millis: Int) {
        haptics.buzz(millis)
        listener.onHaptic(millis)
    }

    override fun quitToMenu() = listener.onQuit()

    override fun setScreenShake(strength: Float, duration: Float) {
        shakeStrength = strength
        shakeTime = duration
        listener.onScreenShake(strength, duration)
    }

    /** Screen-shake offset, consumed by the GL view each frame. */
    fun shakeOffset(dt: Float): Float {
        if (shakeTime <= 0f) return 0f
        shakeTime -= dt
        val k = (shakeTime).coerceAtLeast(0f)
        return (abs(kotlin.math.sin(shakeTime * 90f)) * shakeStrength * k)
    }

    val fps: Float get() = world.stats.fps
    val drawCalls: Int get() = world.stats.drawCalls
}
