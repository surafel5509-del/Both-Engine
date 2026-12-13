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

    class InstanceKey(val objectId: String, val scriptId: String)

    private val scripts = ConcurrentHashMap<InstanceKey, ScriptInstance>()
    private val graphs = ConcurrentHashMap<InstanceKey, GraphRunner>()
    private val compileErrors = ConcurrentHashMap<String, String>()
    private var lastDelta = 0f

    /** Text updates requested by scripts this frame (object name -> text). */
    private val textRequests = ArrayList<Pair<String, String>>()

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
            when (nodeType) {
                "onKey" -> inst.invokeEventHandler("onKey", listOf(Value.Str(arg)))
                "onTouch" -> inst.invokeEventHandler("onTouch", listOf(Value.Num(0.0), Value.Num(0.0)))
                "onButton" -> inst.invokeEventHandler("onButton", listOf(Value.Str(arg)))
            }
        }
        for ((key, g) in graphs) if (key.objectId == obj.id) g.onEvent(nodeType, arg)
    }

    /** Called by the world for global (object-independent) events. */
    fun dispatchGlobalEvent(nodeType: String, arg: String) {
        for ((_, inst) in scripts) {
            when (nodeType) {
                "onKey" -> inst.invokeEventHandler("onKey", listOf(Value.Str(arg)))
                "onTouch" -> inst.invokeEventHandler("onTouch", listOf(Value.Num(0.0), Value.Num(0.0)))
                "onButton" -> inst.invokeEventHandler("onButton", listOf(Value.Str(arg)))
            }
        }
        for ((_, g) in graphs) g.onEvent(nodeType, arg)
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

    fun drainTextRequests(): List<Pair<String, String>> {
        val out = textRequests.toList()
        textRequests.clear()
        return out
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
        override fun requestText(objectName: String, text: String) {
            textRequests.add(objectName to text)
            scriptHost.requestText(objectName, text)
        }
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
