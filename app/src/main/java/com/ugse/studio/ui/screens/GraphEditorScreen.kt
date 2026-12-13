package com.ugse.studio.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.GraphEdge
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.Ids
import com.ugse.studio.model.NodeCatalog
import com.ugse.studio.model.VisualGraph
import com.ugse.studio.script.GraphCompiler
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.screens.editor.DropdownField
import kotlin.math.max
import kotlin.math.min

private const val NODE_W = 168f
private const val NODE_HEADER = 26f
private const val PORT_ROW = 20f
private const val PORT_RADIUS = 5f

/**
 * Visual scripting editor. Nodes are dragged on an infinite canvas, ports are
 * connected by tapping an output then an input, and the same graph the runtime
 * executes is compiled to UGSE Script for inspection.
 */
@Composable
fun GraphEditorScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val state by editor.state.collectAsState()
    val project = state.project
    val graphs = project?.graphs ?: emptyList()
    val graph = graphs.firstOrNull { it.id == state.selectedGraphId } ?: graphs.firstOrNull()

    var status by remember { mutableStateOf<String?>(null) }
    var pendingOutput by remember { mutableStateOf<Pair<String, String>?>(null) }
    var selectedNode by remember { mutableStateOf<String?>(null) }
    var addingNode by remember { mutableStateOf(false) }
    var showCode by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { if (showCode) showCode = false else onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
            }
            Column(Modifier.weight(1f)) {
                Text("Graph editor", style = MaterialTheme.typography.titleMedium)
                Text(
                    graph?.let { "${it.name} · ${it.nodes.size} nodes · ${it.edges.size} links" }
                        ?: "No graph selected",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = { addingNode = true }, enabled = graph != null) {
                Icon(Icons.Default.Add, "Add node")
            }
            IconButton(onClick = { showCode = !showCode }, enabled = graph != null) {
                Text("</>", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = FontFamily.Monospace)
            }
            IconButton(onClick = { renaming = true }, enabled = graph != null) {
                Icon(Icons.Default.Save, "Rename graph")
            }
        }

        if (graph == null) {
            EmptyState("No graphs yet", "Create a visual graph to describe behaviour without code.",
                Icons.Default.Add) {
                PrimaryButton("New graph") {
                    project?.let { p ->
                        editor.addGraph("Behaviour ${p.graphs.size + 1}")
                        status = "Graph created"
                    }
                }
            }
            return@Column
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            graphs.forEach { option ->
                Chip(option.name, selected = option.id == graph.id) {
                    editor.selectGraph(option.id)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                project?.let { p ->
                    editor.addGraph("Behaviour ${p.graphs.size + 1}")
                }
            }) { Text("+ Graph", fontSize = 11.sp) }
        }
        StatusBar(status)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (showCode) {
                CompiledCodePanel(graph)
            } else {
                GraphCanvas(
                    graph = graph,
                    offsetX = offsetX,
                    offsetY = offsetY,
                    pendingOutput = pendingOutput,
                    selectedNode = selectedNode,
                    onPan = { dx, dy -> offsetX += dx; offsetY += dy },
                    onNodeDrag = { nodeId, dx, dy ->
                        val node = graph.nodes.firstOrNull { it.id == nodeId } ?: return@GraphCanvas
                        editor.moveNode(graph.id, nodeId, node.x + dx, node.y + dy)
                    },
                    onNodeTap = { nodeId -> selectedNode = nodeId },
                    onPortTap = { nodeId, port, isOutput ->
                        if (isOutput) {
                            pendingOutput = nodeId to port
                            status = "Tap an input port to connect"
                        } else {
                            val source = pendingOutput
                            if (source == null) {
                                status = "Tap an output port first"
                            } else if (source.first == nodeId) {
                                pendingOutput = null
                                status = "Cannot connect a node to itself"
                            } else {
                                editor.connect(graph.id, source.first, source.second, nodeId, port)
                                pendingOutput = null
                                status = "Connected ${source.second} → $port"
                            }
                        }
                    },
                    onDeleteEdge = { edgeId ->
                        editor.disconnect(graph.id, edgeId)
                        status = "Link removed"
                    }
                )
            }

            Row(
                Modifier.align(Alignment.BottomEnd).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SecondaryButton("Reset view") { offsetX = 0f; offsetY = 0f }
                SecondaryButton("Validate") {
                    val result = GraphCompiler.compile(graph)
                    status = if (result.warnings.isEmpty()) {
                        "Graph compiles cleanly (${result.source.lines().size} lines of UGSE Script)"
                    } else {
                        "Warnings: " + result.warnings.joinToString("; ")
                    }
                }
            }
        }

        selectedNode?.let { nodeId ->
            val node = graph.nodes.firstOrNull { it.id == nodeId }
            if (node != null) {
                NodeProperties(
                    graph = graph,
                    node = node,
                    assets = project?.assets?.map { it.id to it.name } ?: emptyList(),
                    onValue = { key, value ->
                        editor.setNodeValue(graph.id, node.id, key, value)
                    },
                    onDelete = {
                        editor.removeNode(graph.id, node.id)
                        selectedNode = null
                    },
                    onClose = { selectedNode = null }
                )
            }
        }
    }

    // The dialogs live outside the Column, so the graph is re-checked here
    // instead of relying on a smart cast from inside that scope.
    graph?.let { openGraph ->
        if (addingNode) {
            AddNodeDialog(
                defs = NodeCatalog.defs,
                onPick = { type ->
                    editor.addNode(openGraph.id, type, 120f - offsetX, 120f - offsetY)
                    addingNode = false
                    status = "Added ${NodeCatalog.def(type)?.title ?: type}"
                },
                onDismiss = { addingNode = false }
            )
        }
        if (renaming) {
            TextInputDialog(
                title = "Rename graph",
                initial = openGraph.name,
                onDismiss = { renaming = false },
                onConfirm = { name ->
                    editor.updateGraph(openGraph.id) { it.copy(name = name) }
                    renaming = false
                }
            )
        }
    }
}

@Composable
private fun AddNodeDialog(
    defs: List<NodeCatalog.NodeDef>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var category by remember { mutableStateOf(NodeCatalog.CAT_EVENTS) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add node") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        NodeCatalog.CAT_EVENTS, NodeCatalog.CAT_ACTIONS, NodeCatalog.CAT_MATH,
                        NodeCatalog.CAT_LOGIC, NodeCatalog.CAT_VARIABLES, NodeCatalog.CAT_GAME
                    ).forEach { cat ->
                        Chip(cat, selected = category == cat) { category = cat }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier.height(280.dp).verticalScroll(rememberScrollState())
                ) {
                    defs.filter { it.category == category }.forEach { def ->
                        Text(
                            def.title,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(def.type) }
                                .padding(vertical = 8.dp)
                        )
                    }
                    if (defs.none { it.category == category }) {
                        Text("No nodes in this category", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun CompiledCodePanel(graph: VisualGraph) {
    val result = remember(graph) { GraphCompiler.compile(graph) }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Compiled UGSE Script", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f))
            Badge(if (result.warnings.isEmpty()) "COMPILES" else "WARNINGS",
                if (result.warnings.isEmpty()) UgseColors.Success else UgseColors.Warning)
        }
        Spacer(Modifier.height(8.dp))
        if (result.warnings.isNotEmpty()) {
            result.warnings.forEach {
                Text("• $it", color = UgseColors.Warning, fontSize = 11.sp)
            }
            Spacer(Modifier.height(8.dp))
        }
        Column(
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF0B0C10))
                .verticalScroll(rememberScrollState())
                .padding(10.dp)
        ) {
            Text(
                result.source,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = Color(0xFFD8DEE9)
            )
        }
    }
}

@Composable
private fun GraphCanvas(
    graph: VisualGraph,
    offsetX: Float,
    offsetY: Float,
    pendingOutput: Pair<String, String>?,
    selectedNode: String?,
    onPan: (Float, Float) -> Unit,
    onNodeDrag: (String, Float, Float) -> Unit,
    onNodeTap: (String) -> Unit,
    onPortTap: (String, String, Boolean) -> Unit,
    onDeleteEdge: (String) -> Unit
) {
    var dragNode by remember { mutableStateOf<String?>(null) }

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(graph.id) {
                    detectTapGestures { position ->
                        val local = Offset(position.x - offsetX, position.y - offsetY)
                        val node = graph.nodes.lastOrNull { local.x in it.x..(it.x + NODE_W) && local.y in it.y..(it.y + nodeHeight(it)) }
                        if (node == null) {
                            onNodeTap("")
                            return@detectTapGestures
                        }
                        val port = portAt(node, local)
                        if (port != null) onPortTap(node.id, port.first, port.second)
                        else onNodeTap(node.id)
                    }
                }
                .pointerInput(graph.id) {
                    detectDragGestures(
                        onDragStart = { position ->
                            val local = Offset(position.x - offsetX, position.y - offsetY)
                            val node = graph.nodes.lastOrNull {
                                local.x in it.x..(it.x + NODE_W) && local.y in it.y..(it.y + nodeHeight(it))
                            }
                            dragNode = node?.id
                        },
                        onDrag = { change, drag ->
                            val nodeId = dragNode
                            if (nodeId == null) onPan(drag.x, drag.y)
                            else onNodeDrag(nodeId, drag.x, drag.y)
                        },
                        onDragEnd = { dragNode = null }
                    )
                }
        ) {
            drawGraphGrid(offsetX, offsetY)
            val byId = graph.nodes.associateBy { it.id }

            for (edge in graph.edges) {
                val from = byId[edge.fromNode] ?: continue
                val to = byId[edge.toNode] ?: continue
                val start = outputPortPosition(from, edge.fromPort, offsetX, offsetY)
                val end = inputPortPosition(to, edge.toPort, offsetX, offsetY)
                val colour = if (edge.fromPort in setOf("then", "true", "false", "body", "done")) {
                    UgseColors.Text.copy(alpha = 0.75f)
                } else Color(0xFF2ECC71)
                val path = Path().apply {
                    moveTo(start.x, start.y)
                    val c = max(40f, kotlin.math.abs(end.x - start.x) * 0.45f)
                    cubicTo(start.x + c, start.y, end.x - c, end.y, end.x, end.y)
                }
                drawPath(path, colour, style = Stroke(width = 2f))
                drawCircle(colour, 3f, end)
            }

            if (pendingOutput != null) {
                val from = byId[pendingOutput.first]
                if (from != null) {
                    val start = outputPortPosition(from, pendingOutput.second, offsetX, offsetY)
                    drawCircle(UgseColors.Accent, 8f, start, style = Stroke(2f))
                }
            }

            for (node in graph.nodes) {
                drawNode(node, offsetX, offsetY, node.id == selectedNode, node.id == pendingOutput?.first)
            }
        }

        val selected = graph.nodes.firstOrNull { it.id == selectedNode }
        if (selected != null) {
            Row(
                Modifier.align(Alignment.TopEnd).padding(8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Badge(NodeCatalog.def(selected.type)?.title ?: selected.type,
                    Color(NodeCatalog.def(selected.type)?.color ?: 0xFF6C63FF))
            }
        }
    }
}

private fun nodeHeight(node: GraphNode): Float {
    val def = NodeCatalog.def(node.type) ?: return NODE_HEADER + 20f
    val low = max(def.inputs.size, def.outputs.size)
    return NODE_HEADER + low * PORT_ROW + 10f
}

private fun portAt(node: GraphNode, local: Offset): Pair<String, Boolean>? {
    val def = NodeCatalog.def(node.type) ?: return null
    val y = local.y - node.y - NODE_HEADER
    if (y >= 0f) {
        val index = (y / PORT_ROW).toInt()
        if (index in def.inputs.indices) return def.inputs[index].name to false
        if (index in def.outputs.indices) return def.outputs[index].name to true
    }
    return null
}

private fun inputPortPosition(node: GraphNode, port: String, offsetX: Float, offsetY: Float): Offset {
    val def = NodeCatalog.def(node.type) ?: return Offset(offsetX + node.x, offsetY + node.y)
    val index = def.inputs.indexOfFirst { it.name == port }.coerceAtLeast(0)
    return Offset(offsetX + node.x, offsetY + node.y + NODE_HEADER + index * PORT_ROW + PORT_ROW / 2f)
}

private fun outputPortPosition(node: GraphNode, port: String, offsetX: Float, offsetY: Float): Offset {
    val def = NodeCatalog.def(node.type) ?: return Offset(offsetX + node.x + NODE_W, offsetY + node.y)
    val index = def.outputs.indexOfFirst { it.name == port }.coerceAtLeast(0)
    return Offset(
        offsetX + node.x + NODE_W,
        offsetY + node.y + NODE_HEADER + index * PORT_ROW + PORT_ROW / 2f
    )
}

private fun DrawScope.drawGraphGrid(offsetX: Float, offsetY: Float) {
    val step = 32f
    val colour = UgseColors.Border.copy(alpha = 0.35f)
    var x = offsetX % step
    while (x < size.width) {
        drawLine(colour, Offset(x, 0f), Offset(x, size.height), 1f)
        x += step
    }
    var y = offsetY % step
    while (y < size.height) {
        drawLine(colour, Offset(0f, y), Offset(size.width, y), 1f)
        y += step
    }
}

private fun DrawScope.drawNode(
    node: GraphNode,
    offsetX: Float,
    offsetY: Float,
    selected: Boolean,
    isSource: Boolean
) {
    val def = NodeCatalog.def(node.type)
    val accent = Color(def?.color ?: 0xFF6C63FF)
    val left = offsetX + node.x
    val top = offsetY + node.y
    val height = nodeHeight(node)
    drawRoundRect(
        Color(0xF21B1D27),
        topLeft = Offset(left, top),
        size = Size(NODE_W, height),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f)
    )
    drawRoundRect(
        accent,
        topLeft = Offset(left, top),
        size = Size(NODE_W, NODE_HEADER),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f)
    )
    drawRoundRect(
        if (selected || isSource) UgseColors.Accent else accent.copy(alpha = 0.5f),
        topLeft = Offset(left, top),
        size = Size(NODE_W, height),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f),
        style = Stroke(if (selected || isSource) 2f else 1f)
    )
    def?.let { definition ->
        // Inputs on the left edge, outputs on the right edge.
        definition.inputs.forEachIndexed { index, port ->
            val cy = top + NODE_HEADER + index * PORT_ROW + PORT_ROW / 2f
            drawCircle(portColour(port.kind), PORT_RADIUS, Offset(left, cy))
        }
        definition.outputs.forEachIndexed { index, port ->
            val cy = top + NODE_HEADER + index * PORT_ROW + PORT_ROW / 2f
            drawCircle(portColour(port.kind), PORT_RADIUS, Offset(left + NODE_W, cy))
        }
        // Values baked into the node are shown as a compact summary line.
        val summary = node.values.entries.joinToString("  ") { "${it.key}=${it.value}" }
        if (summary.isNotBlank()) {
            drawSingleLineText(summary, Offset(left + 6f, top + height - 12f), UgseColors.TextMuted, 8f)
        }
    }
}

private fun portColour(kind: NodeCatalog.PortKind): Color = when (kind) {
    NodeCatalog.PortKind.Flow -> Color(0xFFBFC5D2)
    NodeCatalog.PortKind.Number -> Color(0xFF2ECC71)
    NodeCatalog.PortKind.String -> Color(0xFFF39C12)
    NodeCatalog.PortKind.Bool -> Color(0xFFE74C3C)
    NodeCatalog.PortKind.Object -> Color(0xFF00D9FF)
}

/** Canvas text helper: Android's native canvas, so nodes can carry labels. */
private fun DrawScope.drawSingleLineText(
    text: String,
    at: Offset,
    colour: Color,
    sizePx: Float
) {
    drawContext.canvas.nativeCanvas.drawText(
        text,
        at.x,
        at.y,
        android.graphics.Paint().apply {
            color = colour.toArgb()
            textSize = sizePx
            isAntiAlias = true
        }
    )
}

@Composable
private fun NodeProperties(
    graph: VisualGraph,
    node: GraphNode,
    assets: List<Pair<String, String>>,
    onValue: (String, String) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    val def = NodeCatalog.def(node.type) ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .height(220.dp)
            .background(MaterialTheme.colorScheme.surface)
            .padding(12.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(def.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text("${node.x.toInt()}, ${node.y.toInt()}", style = MaterialTheme.typography.bodySmall)
            IconButton(onClick = onDelete, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Delete, "Delete node", Modifier.size(15.dp),
                    tint = MaterialTheme.colorScheme.error)
            }
            IconButton(onClick = onClose, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Add, "Close", Modifier.size(15.dp))
            }
        }
        for (port in def.inputs) {
            if (port.kind == NodeCatalog.PortKind.Flow) continue
            val current = node.values[port.name] ?: port.default
            if (port.kind == NodeCatalog.PortKind.Bool) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(port.label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    Chip("true", selected = current == "true") { onValue(port.name, "true") }
                    Spacer(Modifier.width(4.dp))
                    Chip("false", selected = current == "false") { onValue(port.name, "false") }
                }
            } else {
                com.ugse.studio.ui.StudioTextField(
                    value = current,
                    onValueChange = { onValue(port.name, it) },
                    label = port.label,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        if (def.type == "playSound" || def.type == "playMusic") {
            DropdownField("Asset", node.values["asset"].orEmpty().ifBlank { "None" }, assets) {
                onValue("asset", it)
            }
        }
    }
}
