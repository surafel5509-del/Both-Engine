package com.ugse.studio.script

import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.NodeCatalog
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Executes a [VisualGraph]. The same runner powers Play mode, the graph editor's
 * "Run" button and the exported game; there is no separate "preview" path.
 *
 * Execution model: event nodes start a flow; flow edges (`then`, `true`, `false`,
 * `body`, `done`) are followed depth-first with a step budget. Value ports either
 * read a literal typed into the node (`values[port]`) or evaluate the node
 * connected to them.
 */
class GraphRunner(
    val graph: VisualGraph,
    private val host: ScriptHost
) {
    companion object {
        const val MAX_STEPS = 2000
        const val MAX_REVISITS = 64
        const val MAX_VALUE_DEPTH = 32
        const val MAX_LOOP_ITERATIONS = 500
    }

    private val world: World get() = host.world
    private val self: ObjectRuntime? get() = host.selfObject()
    private val variables = HashMap<String, Value>()
    private val nodeIndex = graph.nodes.associateBy { it.id }
    private var steps = 0
    private var started = false
    private val timers = HashMap<String, Float>()
    private val gates = HashSet<String>()

    init {
        for (v in graph.variables) {
            variables[v.name] = when (v.type) {
                "string" -> Value.Str(v.initial)
                "bool" -> Value.Bool(v.initial.toBooleanStrictOrNull() ?: false)
                else -> Value.Num(v.initial.toDoubleOrNull() ?: 0.0)
            }
        }
    }

    private fun starts() = graph.nodes.filter { it.type == "onStart" }
    private fun updates() = graph.nodes.filter { it.type == "onUpdate" }

    fun onStart() {
        if (started) return
        started = true
        resetSteps()
        for (n in starts()) runFlowFrom(n, "then")
    }

    fun onUpdate(dt: Float) {
        if (!started) onStart()
        resetSteps()
        for (n in updates()) runFlowFrom(n, "then")
        // Timers are evaluated every frame so "Every N Seconds" works without
        // extra state in the graph.
        for (n in graph.nodes.filter { it.type == "onTimer" }) {
            val interval = number(n, "interval", 1f).coerceAtLeast(0.05f)
            val acc = (timers[n.id] ?: 0f) + dt
            if (acc >= interval) {
                timers[n.id] = 0f
                runFlowFrom(n, "then")
            } else {
                timers[n.id] = acc
            }
        }
    }

    /** Fires event nodes of [nodeType] whose argument matches [arg]. */
    fun onEvent(nodeType: String, arg: String = ""): Boolean {
        var fired = false
        for (n in graph.nodes.filter { it.type == nodeType }) {
            val expected = when (nodeType) {
                "onKey" -> n.values["key"] ?: "space"
                "onCollision" -> n.values["with"] ?: ""
                "onButton" -> n.values["action"] ?: ""
                else -> ""
            }
            if (expected.isNotEmpty() && !expected.equals(arg, ignoreCase = true) &&
                nodeType != "onCollision"
            ) continue
            resetSteps()
            runFlowFrom(n, "then")
            fired = true
        }
        return fired
    }

    private fun resetSteps() { steps = 0 }

    private fun tick(node: GraphNode) {
        if (++steps > MAX_STEPS) {
            host.log("error", "Graph '${graph.name}' stopped: ${MAX_STEPS} node steps in one frame (infinite loop?)")
            throw StopGraph()
        }
    }

    private class StopGraph : RuntimeException(null, null, false, false)

    // -------------------------------------------------------------- flow exec

    /**
     * Runs a chain iteratively (never recursively), so a cycle in the graph is
     * bounded by [MAX_STEPS] instead of overflowing the stack. Revisiting the
     * same node more than [MAX_REVISITS] times in one chain means the graph loops
     * without a loop node, which is reported instead of hanging.
     */
    private fun runFlowFrom(node: GraphNode, port: String) {
        val visits = HashMap<String, Int>()
        try {
            // Start at the node the port connects to (the event/loop node itself
            // was just executed by the caller).
            var current: GraphNode? = graph.outEdges(node.id, port).firstOrNull()?.let { nodeIndex[it.toNode] }
            var currentPort = "then"
            var guard = 0
            while (current != null && guard++ < MAX_STEPS) {
                tick(current)
                val count = (visits[current.id] ?: 0) + 1
                visits[current.id] = count
                if (count > MAX_REVISITS) {
                    host.log("error",
                        "Graph '${graph.name}': flow revisits node '${current.type}' $count times - " +
                            "add a loop node (Repeat/While) instead of a cycle")
                    return
                }
                current = executeNode(current, currentPort)
                currentPort = "then"
            }
            if (guard >= MAX_STEPS) {
                host.log("error", "Graph '${graph.name}' stopped after $MAX_STEPS node steps in one frame")
            }
        } catch (e: StopGraph) {
            // budget exhausted; stop this chain
        }
    }

    /** Executes [node] arriving from [fromPort]; returns the next node in the flow. */
    private fun executeNode(node: GraphNode, fromPort: String): GraphNode? {
        fun next(port: String = "then"): GraphNode? =
            graph.outEdges(node.id, port).firstOrNull()?.let { nodeIndex[it.toNode] }

        val def = NodeCatalog.def(node.type) ?: run {
            host.log("warn", "Graph node '${node.type}' is not supported")
            return next()
        }
        if (def.isEvent) return next("then")

        val obj = self
        return when (node.type) {
            // --- transform
            "move" -> {
                obj?.let {
                    val space = node.values["space"] ?: "world"
                    val delta = Vec3(number(node, "x", 0f), number(node, "y", 0f), number(node, "z", 0f))
                    it.position = if (space == "local") it.position + rotateDir(it.rotation, delta) else it.position + delta
                }
                next()
            }
            "moveAxis" -> {
                obj?.let {
                    val axisName = node.values["axis"] ?: "horizontal"
                    val speed = number(node, "speed", 5f)
                    val a = if (axisName == "vertical") world.input.axis.y else world.input.axis.x
                    if (it.character2D() != null) {
                        it.velocity = Vec3(a * speed * 60f, it.velocity.y, it.velocity.z)
                    } else {
                        it.position = it.position + Vec3(a * speed * 0.05f, 0f, 0f)
                    }
                    it.rotation = Vec3(it.rotation.x, if (a < -0.1f) 180f else if (a > 0.1f) 0f else it.rotation.y, it.rotation.z)
                }
                next()
            }
            "jump" -> {
                obj?.let {
                    val force = number(node, "force", 6f)
                    if (it.grounded || it.character3D() != null) it.velocity = Vec3(it.velocity.x, -abs(force), it.velocity.z)
                    it.grounded = false
                }
                next()
            }
            "rotate" -> {
                obj?.let {
                    it.rotation = Vec3(
                        it.rotation.x + number(node, "x", 0f),
                        it.rotation.y + number(node, "y", 0f),
                        it.rotation.z + number(node, "z", 0f)
                    )
                }
                next()
            }
            "lookAt" -> {
                val targetName = node.values["target"] ?: ""
                val target = world.find(targetName)
                if (obj != null && target != null) {
                    val d = target.position - obj.position
                    obj.rotation = Vec3(obj.rotation.x, Math.toDegrees(kotlin.math.atan2(-d.x.toDouble(), -d.z.toDouble())).toFloat(), obj.rotation.z)
                }
                next()
            }
            "setScale" -> {
                obj?.scale = Vec3(number(node, "x", 1f), number(node, "y", 1f), number(node, "z", 1f))
                next()
            }
            "setVisible" -> { obj?.visible = bool(node, "value", true); next() }
            "setActive" -> { obj?.active = bool(node, "value", true); next() }
            "destroy" -> {
                obj?.let { world.destroy(it.id) }
                null
            }
            "spawn" -> {
                val prefabName = node.values["prefab"] ?: ""
                val template = world.projectSnapshot.scenes.flatMap { it.objects }.firstOrNull { it.name == prefabName }
                if (template == null) {
                    host.log("warn", "Spawn node: no object named '$prefabName'")
                } else {
                    world.spawnImmediate(
                        template.copy(
                            id = com.ugse.studio.model.Ids.next("spawned"),
                            parentId = null,
                            position = Vec3(number(node, "x", 0f), number(node, "y", 0f), number(node, "z", 0f))
                        )
                    )
                }
                next()
            }

            // --- physics
            "applyForce" -> {
                obj?.let {
                    it.velocity = it.velocity + Vec3(number(node, "x", 0f), number(node, "y", 0f), number(node, "z", 0f))
                }
                next()
            }
            "setVelocity" -> {
                obj?.velocity = Vec3(number(node, "x", 0f), number(node, "y", 0f), number(node, "z", 0f))
                next()
            }

            // --- audio / animation / scenes / ui
            "playSound" -> {
                host.resolveAsset(node.values["asset"] ?: "")?.let {
                    host.playSound(it, number(node, "volume", 1f), false)
                } ?: host.log("warn", "Play Sound node: asset '${node.values["asset"]}' not found")
                next()
            }
            "playMusic" -> {
                host.resolveAsset(node.values["asset"] ?: "")?.let {
                    host.playSound(it, number(node, "volume", 0.8f), bool(node, "loop", true))
                }
                next()
            }
            "stopAudio" -> { host.stopAudio(null); next() }
            "playAnimation" -> {
                val name = node.values["clip"] ?: ""
                val clip = world.projectSnapshot.clips.firstOrNull { it.name == name || it.id == name }
                if (obj != null && clip != null) world.animation.play(obj, clip.id)
                next()
            }
            "animateTo" -> {
                obj?.let {
                    val target = Vec3(number(node, "x", it.position.x), number(node, "y", it.position.y), it.position.z)
                    tweens.add(Tween(it, it.position, target, number(node, "duration", 0.5f).coerceAtLeast(0.01f)))
                }
                next()
            }
            "loadScene" -> { host.loadScene(node.values["scene"] ?: ""); null }
            "restartScene" -> { host.restartScene(); null }
            "haptic" -> { host.haptic(number(node, "ms", 30f).toInt()); next() }
            "setUiText" -> {
                // Bind the value on the named UI Text object as well as notifying
                // the host, so the on-device renderer actually shows the change.
                val targetName = node.values["object"] ?: ""
                val text = node.values["text"] ?: ""
                host.world.byNameLike(targetName)
                    .firstOrNull { it.definition.component<com.ugse.studio.model.UiText>() != null }
                    ?.let { it.runtimeText = text }
                host.requestText(targetName, text)
                next()
            }

            // --- logic
            "if" -> {
                val cond = bool(node, "condition", true)
                next(if (cond) "true" else "false")
            }
            "compare" -> next()
            "gate" -> {
                if (gates.add(node.id)) next() else null
            }
            "forEachLoop" -> {
                val count = number(node, "count", 1f).toInt().coerceIn(0, MAX_LOOP_ITERATIONS)
                repeat(count) { runFlowFrom(node, "body") }
                next("done")
            }
            "whileLoop" -> {
                val maxIterations = number(node, "maxIterations", 100f).toInt().coerceIn(1, MAX_LOOP_ITERATIONS)
                var i = 0
                while (bool(node, "condition", false) && i++ < maxIterations) {
                    runFlowFrom(node, "body")
                    if (i > MAX_LOOP_ITERATIONS) break
                }
                next("done")
            }
            "delay" -> {
                val seconds = number(node, "seconds", 1f)
                tweens.add(
                    Tween(obj, Vec3.Zero, Vec3.Zero, seconds, onComplete = { pendingFlows.add(graph.outEdges(node.id, "then").firstOrNull()?.toNode) })
                )
                null
            }

            // --- variables
            "setVar" -> {
                variables[node.values["name"] ?: "var"] = NumberOrString(node)
                next()
            }
            "setVarString" -> {
                variables[node.values["name"] ?: "var"] = Value.Str(node.values["value"] ?: "")
                next()
            }
            "addVar" -> {
                val name = node.values["name"] ?: "var"
                val current = variables[name]?.asDouble() ?: 0.0
                variables[name] = Value.Num(current + number(node, "amount", 1f).toDouble())
                next()
            }
            "getVar" -> next()
            "add", "subtract", "multiply", "divide", "clamp", "random", "distance", "getPosition", "dot" -> next()

            // --- game
            "findObject" -> next()
            "setTag" -> {
                obj?.let { Builtins.tagOverrides[it.id] = node.values["tag"] ?: "" }
                next()
            }
            "cameraFollow" -> {
                val target = world.find(node.values["target"] ?: "")
                world.camera3D()?.let { cam ->
                    // Record intent; the Camera3D follow logic reads this id.
                    if (target != null) cam.state["followTarget"] = 0f
                }
                next()
            }
            "log" -> {
                host.log("log", node.values["message"] ?: "")
                next()
            }
            else -> next()
        }
    }

    private fun NumberOrString(node: GraphNode): Value =
        (node.values["value"] ?: "0").let { raw ->
            raw.toDoubleOrNull()?.let { Value.Num(it) } ?: Value.Str(raw)
        }

    private fun rotateDir(euler: Vec3, v: Vec3): Vec3 =
        com.ugse.studio.engine.Mat4.rotation(euler).transformDirection(v)

    // ------------------------------------------------------------ value ports

    /** Reads a numeric input port: either a literal or an upstream node output. */
    fun number(node: GraphNode, port: String, default: Float, depth: Int = 0): Float {
        if (depth > MAX_VALUE_DEPTH) return default
        val edge = graph.outEdges(node.id, port).firstOrNull()
        if (edge != null) {
            return numberFromPort(edge.fromNode, edge.fromPort, default, depth + 1)
        }
        return node.values[port]?.toFloatOrNull() ?: default
    }

    private fun numberFromPort(nodeId: String, port: String, default: Float, depth: Int): Float {
        if (depth > MAX_VALUE_DEPTH) return default
        val n = nodeIndex[nodeId] ?: return default
        return when (n.type) {
            "add" -> number(n, "a", 0f, depth) + number(n, "b", 0f, depth)
            "subtract" -> number(n, "a", 0f, depth) - number(n, "b", 0f, depth)
            "multiply" -> number(n, "a", 1f, depth) * number(n, "b", 1f, depth)
            "divide" -> {
                val d = number(n, "b", 1f, depth)
                if (abs(d) < 1e-6f) 0f else number(n, "a", 1f, depth) / d
            }
            "clamp" -> number(n, "value", 0f, depth).coerceIn(
                number(n, "min", 0f, depth), number(n, "max", 1f, depth)
            )
            "random" -> {
                val lo = number(n, "min", 0f, depth)
                val hi = number(n, "max", 1f, depth)
                lo + world.random.nextFloat() * (hi - lo)
            }
            "distance" -> {
                val target = world.find(n.values["object"] ?: "") ?: return default
                self?.position?.distanceTo(target.position) ?: default
            }
            "getPosition" -> self?.let {
                when (port) { "x" -> it.position.x; "y" -> it.position.y; "z" -> it.position.z; else -> 0f }
            } ?: default
            "getVar" -> (variables[n.values["name"] ?: ""]?.asDouble() ?: 0.0).toFloat()
            "addVar" -> (variables[n.values["name"] ?: ""]?.asDouble() ?: 0.0).toFloat()
            "compare" -> if (compare(n, depth)) 1f else 0f
            "dot" -> number(n, "ax", 0f, depth) * number(n, "bx", 0f, depth) +
                number(n, "ay", 0f, depth) * number(n, "by", 0f, depth)
            else -> n.values[port]?.toFloatOrNull() ?: default
        }
    }

    /**
     * Reads a boolean input port. Literals are `true`/`false` (or any nonzero
     * number); a connected node is evaluated as a comparison/condition.
     */
    fun bool(node: GraphNode, port: String, default: Boolean, depth: Int = 0): Boolean {
        if (depth > MAX_VALUE_DEPTH) return default
        val edge = graph.outEdges(node.id, port).firstOrNull()
        if (edge == null) {
            val raw = node.values[port]
            return when {
                raw == null -> default
                raw.equals("true", true) -> true
                raw.equals("false", true) -> false
                else -> raw.toFloatOrNull()?.let { it != 0f } ?: default
            }
        }
        val n = nodeIndex[edge.fromNode] ?: return default
        return when (n.type) {
            "compare" -> compare(n, depth + 1)
            "if" -> bool(n, "condition", default, depth + 1)
            "getVar" -> variables[n.values["name"] ?: ""]?.truthy() ?: default
            else -> n.values[edge.fromPort]?.toBooleanStrictOrNull() ?: default
        }
    }

    private fun compare(n: GraphNode, depth: Int): Boolean {
        val a = number(n, "a", 0f, depth)
        val b = number(n, "b", 0f, depth)
        return when (n.values["op"] ?: ">") {
            "<" -> a < b
            "<=" -> a <= b
            ">=" -> a >= b
            "==" -> abs(a - b) < 1e-5f
            "!=" -> abs(a - b) >= 1e-5f
            else -> a > b
        }
    }

    // ------------------------------------------------------------------ tweens

    private class Tween(
        val target: ObjectRuntime?,
        val from: Vec3,
        val to: Vec3,
        val duration: Float,
        val onComplete: (() -> Unit)? = null
    ) {
        var t = 0f
    }

    private val tweens = ArrayList<Tween>()
    private val pendingFlows = ArrayList<String?>()

    /** Advances tweens and delayed flows; call after [onUpdate]. */
    fun advanceTweens(dt: Float) {
        val it = tweens.iterator()
        while (it.hasNext()) {
            val tw = it.next()
            tw.t += dt
            val k = min(1f, tw.t / tw.duration)
            tw.target?.let { rt ->
                rt.position = Vec3(
                    com.ugse.studio.engine.MathUtil.lerp(tw.from.x, tw.to.x, k),
                    com.ugse.studio.engine.MathUtil.lerp(tw.from.y, tw.to.y, k),
                    com.ugse.studio.engine.MathUtil.lerp(tw.from.z, tw.to.z, k)
                )
            }
            if (k >= 1f) {
                tw.onComplete?.invoke()
                it.remove()
            }
        }
        if (pendingFlows.isNotEmpty()) {
            val queued = pendingFlows.toList()
            pendingFlows.clear()
            for (nodeId in queued) nodeId?.let { nodeIndex[it]?.let { n -> runFlowFrom(n, "then") } }
        }
    }

    /** Exposed for the graph editor's variable inspector. */
    fun currentVariables(): Map<String, Value> = variables.toMap()
}

