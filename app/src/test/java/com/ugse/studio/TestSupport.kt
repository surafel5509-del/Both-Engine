package com.ugse.studio

import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.model.Project
import com.ugse.studio.script.ScriptHost
import com.ugse.studio.script.ScriptRuntime
import java.io.File

/**
 * Tiny assertion helpers so the behaviour checks in `CoreChecks.kt` are plain
 * Kotlin: the exact same code runs (a) in this sandbox via `tools/run_checks.kt`
 * and (b) inside a JVM under JUnit on a developer machine. No hidden mocks.
 */
object Assert {
    fun fail(message: String): Nothing = throw AssertionError(message)

    fun isTrue(condition: Boolean, message: String = "expected true") {
        if (!condition) fail(message)
    }

    fun isFalse(condition: Boolean, message: String = "expected false") {
        if (condition) fail(message)
    }

    fun equal(expected: Any?, actual: Any?, message: String = "") {
        if (expected != actual) {
            fail("${if (message.isEmpty()) "value mismatch" else message}: expected <$expected> but was <$actual>")
        }
    }

    fun notEqual(unexpected: Any?, actual: Any?, message: String = "") {
        if (unexpected == actual) fail("${message}: did not expect <$unexpected>")
    }

    fun near(expected: Float, actual: Float, tolerance: Float = 0.01f, message: String = "") {
        if (kotlin.math.abs(expected - actual) > tolerance) {
            fail("${message}: expected ~$expected but was $actual (tolerance $tolerance)")
        }
    }

    fun notNull(value: Any?, message: String = "expected a value") {
        if (value == null) fail(message)
    }

    fun isNull(value: Any?, message: String = "expected null") {
        if (value != null) fail("$message but was <$value>")
    }

    fun throws(expected: Class<out Throwable>, block: () -> Unit) {
        try {
            block()
        } catch (e: Throwable) {
            if (expected.isInstance(e)) return
            fail("expected ${expected.simpleName} but got ${e.javaClass.simpleName}: ${e.message}")
        }
        fail("expected ${expected.simpleName} but nothing was thrown")
    }

    fun contains(haystack: String, needle: String, message: String = "") {
        if (!haystack.contains(needle)) fail("${message}: '$needle' not found in:\n$haystack")
    }
}

/** ScriptHost that records log lines instead of touching Android. */
class HeadlessHost(override val world: World) : ScriptHost {
    val logs = ArrayList<Pair<String, String>>()
    val sounds = ArrayList<String>()
    var requestedScene: String? = null
    var restarted = false
    var quit = false
    val texts = ArrayList<Pair<String, String>>()
    var haptics = 0
    var shake: Pair<Float, Float>? = null
    private var self: ObjectRuntime? = null

    fun asSelf(obj: ObjectRuntime?): HeadlessHost { self = obj; return this }

    override fun selfObject(): ObjectRuntime? = self

    override fun log(level: String, message: String) { logs.add(level to message) }

    override fun resolveAsset(name: String): String? {
        val p = world.projectSnapshot
        return p.asset(name)?.id ?: p.assets.firstOrNull {
            it.name.equals(name, true) || it.name.substringBeforeLast('.').equals(name, true)
        }?.id
    }

    override fun playSound(assetId: String, volume: Float, loop: Boolean) { sounds.add(assetId) }

    override fun stopAudio(assetId: String?) { }

    override fun loadScene(nameOrId: String) {
        requestedScene = nameOrId
        // Mirrors GameSession: the request is queued on the world and applied by
        // the host between frames, so the checks can exercise the real path.
        world.loadScene(nameOrId)
    }

    override fun restartScene() { restarted = true }

    override fun requestText(objectName: String, text: String) { texts.add(objectName to text) }

    override fun haptic(millis: Int) { haptics++ }

    override fun quitToMenu() { quit = true }

    override fun setScreenShake(strength: Float, duration: Float) { shake = strength to duration }

    fun hasError(): Boolean = logs.any { it.first == "error" }
    fun errorText(): String = logs.filter { it.first == "error" }.joinToString("\n") { it.second }
    fun logText(): String = logs.joinToString("\n") { "${it.first}: ${it.second}" }
}

/** A World plus its script runtime, driven headlessly at a fixed timestep. */
class HeadlessSession(val project: Project, sceneId: String? = null) {
    val world = World(project, sceneId ?: project.startScene?.id ?: "", World.Mode.Play)
    val host = HeadlessHost(world)
    val scripts = ScriptRuntime(world, host)

    init {
        world.behaviourHost = scripts
        scripts.reload()
        for (o in world.objects.toList()) scripts.dispatchStart(o)
        // Mirrors GameSession.start(): start runs here, not again on frame one.
        world.markStarted()
    }

    /**
     * Advances [seconds] in [fps] frames, mirroring what the GL host does each
     * frame: update, then clear the per-frame input flags.
     */
    fun step(seconds: Float, fps: Int = 60) {
        val dt = 1f / fps
        var t = 0f
        while (t < seconds) {
            world.update(dt)
            world.endInputFrame()
            t += dt
        }
    }

    /** Runs exactly one frame, as the renderer does. */
    fun frame(dt: Float = 1f / 60f) {
        world.update(dt)
        world.endInputFrame()
    }

    fun objectNamed(name: String): ObjectRuntime? = world.find(name)
}

class TempDir : AutoCloseable {
    val dir: File = createTempDir()
    private fun createTempDir(): File {
        val f = File(System.getProperty("java.io.tmpdir"), "ugse-test-" + System.nanoTime())
        f.mkdirs()
        return f
    }
    override fun close() {
        dir.deleteRecursively()
    }
}
