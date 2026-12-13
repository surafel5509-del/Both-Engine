package com.ugse.studio.script

import com.ugse.studio.engine.BehaviourHost
import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.model.ScriptComponent
import com.ugse.studio.model.ScriptLanguage
import com.ugse.studio.model.VisualGraph
import java.util.concurrent.ConcurrentHashMap

/**
 * Hosts all script + graph instances for a [World]. One instance per
 * (object, script) pair; graphs are instantiated per object as well so two
 * enemies with the same behaviour keep separate variables.
 */
class ScriptRuntime(
    private val world: World,
    private val scriptHost: ScriptHost
) : BehaviourHost {

    /**
     * Identity of one script instance.
     *
     * This must be a data class: `scripts` and `graphs` are keyed by it, and a
     * key without `equals`/`hashCode` never matches an equal-but-new key. Before
     * this was fixed, `instantiateMissing` re-instantiated every script on every
     * frame - each copy re-ran the top-level statements (reset variables), and
     * every handler fired several times per frame.
     */
    data class InstanceKey(val objectId: String, val scriptId: String)

    private val scripts = ConcurrentHashMap<InstanceKey, ScriptInstance>()
    private val graphs = ConcurrentHashMap<InstanceKey, GraphRunner>()
    private val compileErrors = ConcurrentHashMap<String, String>()
    private var lastDelta = 0f

    val errors: Map<String, String> get() = compileErrors.toMap()

    fun scriptSource(scriptId: String): String? = world.projectSnapshot.script(scriptId)?.source

    /** (Re)compiles everything; called on scene start and after editing a script. */
    override fun reload() {
        scripts.clear()
        graphs.clear()
        compileErrors.clear()
        for (obj in world.objects) {
            instantiateFor(obj)
        }
    }

    private fun instantiateFor(obj: ObjectRuntime) {
        val comps = obj.definition.components.filterIsInstance<ScriptComponent>()
        if (comps.isEmpty()) return
        for (scriptId in comps.flatMap { it.scriptIds }) {
            val key = InstanceKey(obj.id, scriptId)
            val script = world.projectSnapshot.script(scriptId)
            if (script != null) {
                if (!script.enabled) continue
                if (script.language == ScriptLanguage.KOTLIN) {
                    val program = ScriptAnalyzer.compile(script.source)
                    val errors = program.diagnostics.filter { it.severity == DiagnosticSeverity.Error }
                    if (errors.isNotEmpty()) {
                        compileErrors[scriptId] = errors.joinToString("\n") { it.toString() }
                        scriptHost.log("error", "Script '${script.name}' has ${errors.size} error(s): ${errors.first().message} (line ${errors.first().line})")
                    }
                    val host = ScopedHost(obj)
                    try {
                        scripts[key] = ScriptInstance(scriptId, program, script.name, host)
                    } catch (e: Exception) {
                        compileErrors[scriptId] = e.message ?: "Failed to load script"
                        scriptHost.log("error", "Could not load '${script.name}': ${e.message}")
                    }
                }
                continue
            }
            val graph = world.projectSnapshot.graph(scriptId)
            if (graph != null) {
                graphs[key] = GraphRunner(graph, ScopedHost(obj))
            } else {
                compileErrors[scriptId] = "Script or graph no longer exists in this project"
            }
        }
    }

    override fun dispatchStart(obj: ObjectRuntime) {
        instantiateMissing(obj)
        for ((key, inst) in scripts) if (key.objectId == obj.id) inst.start()
        for ((key, g) in graphs) if (key.objectId == obj.id) g.onStart()
    }

    override fun dispatchUpdate(obj: ObjectRuntime, dt: Float) {
        Builtins.lastDelta = dt
        lastDelta = dt
        instantiateMissing(obj)
        applyTagOverrides(obj)
        for ((key, inst) in scripts) {
            if (key.objectId != obj.id || inst.disabled) continue
            inst.update(dt)
        }
        for ((key, g) in graphs) {
            if (key.objectId != obj.id) continue
            g.onUpdate(dt)
            g.advanceTweens(dt)
        }
    }

    override fun dispatchCollision(obj: ObjectRuntime, otherId: String, tag: String) {
        val other = world.byId(otherId)
        for ((key, inst) in scripts) if (key.objectId == obj.id) inst.collision(other, tag)
        for ((key, g) in graphs) if (key.objectId == obj.id) g.onEvent("onCollision", tag)
    }

    override fun dispatchDestroy(obj: ObjectRuntime) {
        for ((key, inst) in scripts) if (key.objectId == obj.id) {
            inst.invokeEventHandler("onDestroy", emptyList())
        }
        scripts.keys.removeAll { it.objectId == obj.id }
        graphs.keys.removeAll { it.objectId == obj.id }
    }

    override fun dispatchEvent(obj: ObjectRuntime, nodeType: String, arg: String) {
        for ((key, inst) in scripts) {
            if (key.objectId != obj.id) continue
            inst.invokeEventHandler(nodeType, eventArgs(nodeType, arg))
        }
        for ((key, g) in graphs) if (key.objectId == obj.id) g.onEvent(nodeType, arg)
    }

    /**
     * Called by the world for global (object-independent) events. Objects in
     * [except] already received the event directly and are skipped.
     */
    override fun dispatchGlobalEvent(nodeType: String, arg: String, except: Set<String>) {
        for ((key, inst) in scripts) {
            if (key.objectId in except) continue
            inst.invokeEventHandler(nodeType, eventArgs(nodeType, arg))
        }
        for ((key, g) in graphs) if (key.objectId !in except) g.onEvent(nodeType, arg)
    }

    /** `onTouch(x, y)` with the real screen coordinates of the last tap. */
    override fun dispatchTouch(x: Float, y: Float) {
        val args = listOf(Value.Num(x.toDouble()), Value.Num(y.toDouble()))
        for ((_, inst) in scripts) inst.invokeEventHandler("onTouch", args)
        // Graph `On Touch` nodes take no arguments; they fire on any tap.
        for ((_, g) in graphs) g.onEvent("onTouch", "")
    }

    /** Handler arguments for an input event; `onTouch` takes (x, y), others one string. */
    private fun eventArgs(nodeType: String, arg: String): List<Value> = when (nodeType) {
        "onTouch" -> {
            val parts = arg.split(',')
            val x = parts.getOrNull(0)?.trim()?.toDoubleOrNull() ?: 0.0
            val y = parts.getOrNull(1)?.trim()?.toDoubleOrNull() ?: 0.0
            listOf(Value.Num(x), Value.Num(y))
        }
        else -> listOf(Value.Str(arg))
    }

    private fun instantiateMissing(obj: ObjectRuntime) {
        val comps = obj.definition.components.filterIsInstance<ScriptComponent>()
        if (comps.isEmpty()) return
        for (scriptId in comps.flatMap { it.scriptIds }) {
            val key = InstanceKey(obj.id, scriptId)
            if (scripts.containsKey(key) || graphs.containsKey(key)) continue
            instantiateFor(obj)
        }
    }

    private fun applyTagOverrides(obj: ObjectRuntime) {
        // Runtime tags live in Builtins.tagOverrides; ObjectRuntime.tag reads the
        // definition, so the runtime keeps its own copy for collision filtering.
        val override = Builtins.tagOverrides[obj.id]
        if (override != null) obj.runtimeTag = override
    }

    /** Evaluates a single expression (console / debugger). */
    fun evalExpression(expression: String, onObject: ObjectRuntime? = null): Value? {
        val program = ScriptAnalyzer.compile(expression)
        if (program.hasErrors) {
            val e = program.diagnostics.first { it.severity == DiagnosticSeverity.Error }
            scriptHost.log("error", "Console: ${e.message} (line ${e.line})")
            return null
        }
        val inst = ScriptInstance("console", program, "console", ScopedHost(onObject))
        return try {
            inst.evalExpression(expression)
        } catch (ex: Exception) {
            scriptHost.log("error", "Console: ${ex.message}")
            null
        }
    }

    fun variablesFor(graph: VisualGraph, objectId: String): Map<String, Value>? {
        var found: Map<String, Value>? = null
        for ((key, g) in graphs) {
            if (key.scriptId == graph.id && key.objectId == objectId) found = g.currentVariables()
        }
        return found
    }

    /** ScriptHost that resolves `self` to a specific object and forwards events. */
    private inner class ScopedHost(private val obj: ObjectRuntime?) : ScriptHost {
        override val world: World get() = this@ScriptRuntime.world
        override fun selfObject(): ObjectRuntime? = obj
        override fun log(level: String, message: String) {
            scriptHost.log(level, message)
        }
        override fun resolveAsset(name: String): String? = scriptHost.resolveAsset(name)
        override fun playSound(assetId: String, volume: Float, loop: Boolean) =
            scriptHost.playSound(assetId, volume, loop)
        override fun stopAudio(assetId: String?) = scriptHost.stopAudio(assetId)
        override fun loadScene(nameOrId: String) = scriptHost.loadScene(nameOrId)
        override fun restartScene() = scriptHost.restartScene()
        override fun requestText(objectName: String, text: String) =
            scriptHost.requestText(objectName, text)
        override fun haptic(millis: Int) = scriptHost.haptic(millis)
        override fun quitToMenu() = scriptHost.quitToMenu()
        override fun setScreenShake(strength: Float, duration: Float) =
            scriptHost.setScreenShake(strength, duration)
    }
}

/** Convert any value to a display string (console output, text binding). */
fun Value.display(): String = asString()

/** Returns true if a graph uses a node type (used by the editor's node search). */
fun VisualGraph.uses(type: String): Boolean = nodes.any { it.type == type }

/** Finds a node by type (first match) - handy for the graph editor toolbar. */
fun VisualGraph.nodeOfType(type: String): com.ugse.studio.model.GraphNode? = nodes.firstOrNull { it.type == type }
