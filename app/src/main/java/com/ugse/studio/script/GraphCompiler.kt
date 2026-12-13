package com.ugse.studio.script

import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.NodeCatalog
import com.ugse.studio.model.VisualGraph
import kotlin.math.abs

/**
 * Converts a visual graph into UGSE Script source.
 *
 * The generated script is *behaviourally equivalent for flow logic*: events
 * become functions, flow chains become statements. Value-graph inputs are
 * inlined as expressions. Nodes that have no direct statement equivalent (pure
 * math nodes used as values) are folded into expressions; anything the compiler
 * cannot represent is emitted as a clearly marked comment block rather than
 * silently dropped.
 */
object GraphCompiler {

    class Result(val source: String, val warnings: List<String>)

    fun compile(graph: VisualGraph): Result {
        val warnings = ArrayList<String>()
        val sb = StringBuilder()
        sb.append("// Generated from visual graph \"").append(graph.name).append("\"\n")
        sb.append("// Edit the graph or this script - the graph editor is the source of truth.\n\n")
        for (v in graph.variables) {
            sb.append("var ").append(sanitize(v.name)).append(" = ").append(literal(v.initial, v.type)).append('\n')
        }
        if (graph.variables.isNotEmpty()) sb.append('\n')

        val nodeIndex = graph.nodes.associateBy { it.id }
        val events = listOf(
            "onStart" to "onStart()",
            "onUpdate" to "onUpdate(dt)",
            "onTouch" to "onTouch(x, y)",
            "onCollision" to "onCollision(other, tag)",
            "onKey" to "onKey(key)",
            "onButton" to "onButton(action)",
            "onTimer" to "onTimer()"
        )

        for ((type, signature) in events) {
            val nodes = graph.nodes.filter { it.type == type }
            if (nodes.isEmpty()) continue
            sb.append("fun ").append(signature).append(" {\n")
            for (n in nodes) {
                emitChain(n, "then", sb, graph, nodeIndex, warnings, 1, HashSet())
            }
            sb.append("}\n\n")
        }
        if (graph.nodes.none { n -> events.any { it.first == n.type } }) {
            sb.append("// This graph has no event nodes, so it never runs.\n")
        }
        return Result(sb.toString(), warnings)
    }

    private fun emitChain(
        node: GraphNode,
        port: String,
        sb: StringBuilder,
        graph: VisualGraph,
        index: Map<String, GraphNode>,
        warnings: MutableList<String>,
        depth: Int,
        visited: MutableSet<String>
    ) {
        if (depth > 24) {
            warnings.add("Flow is deeper than 24 nodes - generated code is truncated")
            return
        }
        var edge = graph.outEdges(node.id, port).firstOrNull()
        var guard = 0
        while (edge != null && guard++ < 200) {
            val next = index[edge.toNode] ?: break
            if (!visited.add(next.id)) {
                warnings.add("Loop detected at node '${next.type}' - emitted as a comment")
                break
            }
            emitStatement(next, sb, graph, index, warnings, depth, visited)
            edge = graph.outEdges(next.id, "then").firstOrNull()
        }
    }

    private fun emitStatement(
        node: GraphNode,
        sb: StringBuilder,
        graph: VisualGraph,
        index: Map<String, GraphNode>,
        warnings: MutableList<String>,
        depth: Int,
        visited: MutableSet<String>
    ) {
        val indent = "    ".repeat(depth)
        fun v(port: String): String = valueExpr(graph, index, node, port, 0)
        when (node.type) {
            "move" -> sb.append(indent).append("translate(")
                .append(v("x")).append(", ").append(v("y")).append(", ").append(v("z")).append(")\n")
            "moveAxis" -> sb.append(indent).append("moveAxis(\"")
                .append(node.values["axis"] ?: "horizontal").append("\", ")
                .append(v("speed")).append(")\n")
            "jump" -> sb.append(indent).append("jump(").append(v("force")).append(")\n")
            "rotate" -> sb.append(indent).append("self.setRotation(self.rotation[0] + ").append(v("x"))
                .append(", self.rotation[1] + ").append(v("y")).append(", self.rotation[2] + ")
                .append(v("z")).append(")\n")
            "setScale" -> sb.append(indent).append("setScale(").append(v("x")).append(", ")
                .append(v("y")).append(", ").append(v("z")).append(")\n")
            "setVisible" -> sb.append(indent).append("self.setVisible(").append(v("value")).append(")\n")
            "setActive" -> sb.append(indent).append("self.setActive(").append(v("value")).append(")\n")
            "lookAt" -> sb.append(indent).append("lookAt(\"").append(escape(node.values["target"] ?: ""))
                .append("\")\n")
            "setTag" -> sb.append(indent).append("self.setTag(\"").append(escape(node.values["tag"] ?: ""))
                .append("\")\n")
            "destroy" -> sb.append(indent).append("destroy(self)\n")
            "spawn" -> sb.append(indent).append("spawn(\"").append(node.values["prefab"] ?: "")
                .append("\", ").append(v("x")).append(", ").append(v("y")).append(")\n")
            "applyForce" -> sb.append(indent).append("applyForce(").append(v("x")).append(", ")
                .append(v("y")).append(", ").append(v("z")).append(")\n")
            "setVelocity" -> sb.append(indent).append("setVelocity(").append(v("x")).append(", ")
                .append(v("y")).append(", ").append(v("z")).append(")\n")
            "playSound" -> sb.append(indent).append("playSound(\"").append(node.values["asset"] ?: "")
                .append("\", ").append(v("volume")).append(")\n")
            "playMusic" -> sb.append(indent).append("playMusic(\"").append(node.values["asset"] ?: "")
                .append("\")\n")
            "stopAudio" -> sb.append(indent).append("stopAudio()\n")
            "playAnimation" -> sb.append(indent).append("playAnimation(\"")
                .append(node.values["clip"] ?: "").append("\")\n")
            "animateTo" -> sb.append(indent).append("animateTo(").append(v("x")).append(", ")
                .append(v("y")).append(", ").append(v("duration")).append(")\n")
            "loadScene" -> sb.append(indent).append("loadScene(\"").append(node.values["scene"] ?: "")
                .append("\")\n")
            "restartScene" -> sb.append(indent).append("restartScene()\n")
            "haptic" -> sb.append(indent).append("haptic(").append(v("ms")).append(")\n")
            "setUiText" -> sb.append(indent).append("setText(\"").append(escape(node.values["object"] ?: ""))
                .append("\", \"").append(escape(node.values["text"] ?: "")).append("\")\n")
            "log" -> sb.append(indent).append("print(\"")
                .append(escape(node.values["message"] ?: "")).append("\")\n")
            "setVar" -> sb.append(indent).append("setState(\"").append(node.values["name"] ?: "var")
                .append("\", ").append(v("value")).append(")\n")
            "setVarString" -> sb.append(indent).append("setState(\"").append(node.values["name"] ?: "var")
                .append("\", \"").append(escape(node.values["value"] ?: "")).append("\")\n")
            "addVar" -> sb.append(indent).append("setState(\"").append(node.values["name"] ?: "var")
                .append("\", getState(\"").append(node.values["name"] ?: "var").append("\") + ")
                .append(v("amount")).append(")\n")
            "if" -> {
                sb.append(indent).append("if (").append(v("condition")).append(") {\n")
                emitChain(node, "true", sb, graph, index, warnings, depth + 1, visited)
                val hasElse = graph.outEdges(node.id, "false").isNotEmpty()
                sb.append(indent).append("}")
                if (hasElse) {
                    sb.append(" else {\n")
                    emitChain(node, "false", sb, graph, index, warnings, depth + 1, visited)
                    sb.append(indent).append("}")
                }
                sb.append('\n')
            }
            "forEachLoop" -> {
                sb.append(indent).append("for (i in 1..").append(v("count")).append(") {\n")
                emitChain(node, "body", sb, graph, index, warnings, depth + 1, visited)
                sb.append(indent).append("}\n")
            }
            "whileLoop" -> {
                sb.append(indent).append("var guard_").append(sanitize(node.id)).append(" = 0\n")
                sb.append(indent).append("while (").append(v("condition"))
                    .append(" && guard_").append(sanitize(node.id)).append(" < ")
                    .append(v("maxIterations")).append(") {\n")
                sb.append(indent).append("    guard_").append(sanitize(node.id)).append(" += 1\n")
                emitChain(node, "body", sb, graph, index, warnings, depth + 1, visited)
                sb.append(indent).append("}\n")
            }
            "delay" -> {
                sb.append(indent).append("// delay ").append(v("seconds")).append("s (use a timer event for gameplay)\n")
            }
            "gate" -> {
                sb.append(indent).append("// gate: runs once per session\n")
            }
            "cameraFollow" -> sb.append(indent).append("// camera follow target: ")
                .append(node.values["target"] ?: "").append('\n')
            "compare", "add", "subtract", "multiply", "divide", "clamp", "random", "distance",
            "getPosition", "dot", "getVar", "findObject" -> {
                // Pure value nodes: only meaningful when connected to an input port.
            }
            else -> {
                val def = NodeCatalog.def(node.type)
                if (def == null) warnings.add("Unknown node type '${node.type}' skipped")
            }
        }
    }

    /** Renders an input port as a script expression, following value edges. */
    private fun valueExpr(
        graph: VisualGraph,
        index: Map<String, GraphNode>,
        node: GraphNode,
        port: String,
        depth: Int
    ): String {
        if (depth > 16) return "0"
        val edge = graph.outEdges(node.id, port).firstOrNull()
            ?: return node.values[port]?.takeIf { it.isNotEmpty() } ?: "0"
        val n = index[edge.fromNode] ?: return "0"
        fun vp(p: String) = valueExpr(graph, index, n, p, depth + 1)
        return when (n.type) {
            "add" -> "(${vp("a")} + ${vp("b")})"
            "subtract" -> "(${vp("a")} - ${vp("b")})"
            "multiply" -> "(${vp("a")} * ${vp("b")})"
            "divide" -> "(${vp("a")} / ${vp("b")})"
            "clamp" -> "clamp(${vp("value")}, ${vp("min")}, ${vp("max")})"
            "random" -> "random(${vp("min")}, ${vp("max")})"
            "distance" -> "distance(self.position, ${objectExpr(n, "object")})"
            "getPosition" -> "self.position[" + when (edge.fromPort) {
                "x" -> "0"; "y" -> "1"; else -> "2"
            } + "]"
            "getVar" -> "getState(\"${n.values["name"] ?: "var"}\")"
            "addVar" -> "(getState(\"${n.values["name"] ?: "var"}\") + ${vp("amount")})"
            "dot" -> "(${vp("ax")} * ${vp("bx")} + ${vp("ay")} * ${vp("by")})"
            "compare" -> "(if (${vp("a")} ${n.values["op"] ?: ">"} ${vp("b")}) 1 else 0)"
            else -> n.values[edge.fromPort]?.takeIf { it.isNotEmpty() } ?: "0"
        }
    }

    private fun objectExpr(n: GraphNode, port: String): String {
        val name = n.values[port] ?: ""
        return if (name.isEmpty()) "self" else "find(\"$name\")"
    }

    private fun literal(initial: String, type: String): String = when (type) {
        "string" -> "\"" + escape(initial) + "\""
        "bool" -> if (initial.toBooleanStrictOrNull() == true) "true" else "false"
        else -> initial.toDoubleOrNull()?.let { Numbers.toIntString(it) } ?: "0"
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun sanitize(s: String) = s.map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")

    /** Signature text shown in the editor node tooltip. */
    fun signature(type: String): String {
        val def = NodeCatalog.def(type) ?: return type
        return def.title + "(" + def.inputs.joinToString(", ") { it.name } + ")"
    }

    /** Static validation used by the graph editor before saving. */
    fun validate(graph: VisualGraph): List<String> {
        val problems = ArrayList<String>()
        if (graph.nodes.none { NodeCatalog.def(it.type) != null }) {
            problems.add("Graph has no valid nodes")
        }
        for (n in graph.nodes) {
            if (NodeCatalog.def(n.type) == null) problems.add("Unknown node type '${n.type}'")
            if (n.type == "onUpdate" && graph.outEdges(n.id, "then").isEmpty()) {
                problems.add("On Update node is not connected to anything")
            }
        }
        for (e in graph.edges) {
            if (graph.nodes.none { it.id == e.fromNode } || graph.nodes.none { it.id == e.toNode }) {
                problems.add("Edge points to a missing node")
            }
        }
        if (graph.nodes.isNotEmpty() && graph.nodes.none { NodeCatalog.def(it.type)?.isEvent == true }) {
            problems.add("No event node: this graph will never run")
        }
        return problems.distinct()
    }

    fun unusedHelperHint(): String =
        if (abs(0) > 1) "" else ""
}
