package com.ugse.studio.model

/**
 * Reference to a binary asset stored inside the project bundle
 * (`assets/<id>.<ext>`). Binaries live on disk, never inline in project.json.
 */
data class AssetRef(
    val id: String = Ids.next("asset"),
    /** Folder-like grouping shown in the Asset Manager. */
    val name: String = "asset",
    val type: String = AssetType.Sprite,
    /** Path inside the project bundle, e.g. `assets/asset-abc.png`. */
    val path: String = "",
    val sizeBytes: Long = 0,
    val width: Int = 0,
    val height: Int = 0,
    val imported: Long = System.currentTimeMillis(),
    val tags: List<String> = emptyList(),
    /** Optional per-asset import settings (slice size, filter, compression). */
    val meta: Map<String, String> = emptyMap()
) {
    val displayName: String get() = name
    val isImage: Boolean get() = type in AssetType.images
    val isAudio: Boolean get() = type == AssetType.Sound || type == AssetType.Music
    val isModel: Boolean get() = type == AssetType.Model3D
    fun metaInt(key: String, def: Int) = meta[key]?.toIntOrNull() ?: def
    fun metaFloat(key: String, def: Float) = meta[key]?.toFloatOrNull() ?: def
    fun metaBool(key: String, def: Boolean) = meta[key]?.toBooleanStrictOrNull() ?: def
}

object AssetType {
    const val Sprite = "sprite"
    const val Texture = "texture"
    const val SpriteSheet = "spritesheet"
    const val Model3D = "model3d"
    const val Material = "material"
    const val Sound = "sound"
    const val Music = "music"
    const val Animation = "animation"
    const val Font = "font"
    const val Particle = "particle"
    const val Prefab = "prefab"
    const val Scene = "scene-file"
    const val Script = "script"
    const val Other = "other"

    val all = listOf(
        Sprite, Texture, SpriteSheet, Model3D, Material, Sound, Music,
        Animation, Font, Particle, Prefab, Script, Other
    )

    val images = setOf(Sprite, Texture, SpriteSheet)
    val audio = setOf(Sound, Music)

    fun label(type: String) = when (type) {
        Sprite -> "Sprite"
        Texture -> "Texture"
        SpriteSheet -> "Sprite Sheet"
        Model3D -> "3D Model"
        Material -> "Material"
        Sound -> "Sound"
        Music -> "Music"
        Animation -> "Animation"
        Font -> "Font"
        Particle -> "Particles"
        Prefab -> "Prefab"
        Scene -> "Scene"
        Script -> "Script"
        else -> "File"
    }

    /** Safe, explicit extension mapping for imports (never trust the filename). */
    fun forExtension(ext: String): String = when (ext.lowercase()) {
        "png", "jpg", "jpeg", "webp" -> Sprite
        "svg" -> Sprite
        "kt", "kts" -> Script
        "glb", "gltf", "obj" -> Model3D
        "wav", "mp3", "ogg", "m4a", "flac", "aac" -> Sound
        "ttf", "otf" -> Font
        "json" -> Other
        else -> Other
    }
}

/** A material: PBR-ish parameters that both the GL renderer and the editor UI read. */
data class Material(
    val id: String = Ids.next("mat"),
    val name: String = "Material",
    val baseColor: Rgba = Rgba(0.75f, 0.75f, 0.8f, 1f),
    val metallic: Float = 0f,
    val roughness: Float = 0.55f,
    val emissive: Rgba = Rgba(0f, 0f, 0f, 1f),
    val emissiveStrength: Float = 0f,
    val opacity: Float = 1f,
    val textureAssetId: String? = null,
    val normalMapAssetId: String? = null,
    val tiling: Vec2 = Vec2.One,
    val doubleSided: Boolean = false,
    /** "opaque" | "transparent" | "cutout" */
    val alphaMode: String = "opaque",
    /** Rendered as unlit colour - cheap for stylised/low-end devices. */
    val unlit: Boolean = false
)

data class ScriptFile(
    val id: String = Ids.next("script"),
    val name: String = "Behaviour",
    val language: String = ScriptLanguage.KOTLIN,
    val source: String = "",
    val created: Long = System.currentTimeMillis(),
    val modified: Long = System.currentTimeMillis(),
    val enabled: Boolean = true
)

object ScriptLanguage {
    /** Runs in the on-device script host (see `script/KotlinScriptHost`). */
    const val KOTLIN = "kotlin"
    /** Same runtime, Graph -> Kotlin translator (see `script/GraphCompiler`). */
    const val GRAPH = "graph"
}

// ---------------------------------------------------------------------------
// Visual scripting
// ---------------------------------------------------------------------------

data class VisualGraph(
    val id: String = Ids.next("graph"),
    val name: String = "New Behaviour",
    val nodes: List<GraphNode> = emptyList(),
    val edges: List<GraphEdge> = emptyList(),
    val variables: List<GraphVariable> = emptyList(),
    val modified: Long = System.currentTimeMillis()
) {
    fun node(id: String?): GraphNode? = id?.let { nid -> nodes.firstOrNull { it.id == nid } }
    fun outEdges(nodeId: String, port: String): List<GraphEdge> =
        edges.filter { it.fromNode == nodeId && it.fromPort == port }
}

data class GraphNode(
    val id: String = Ids.next("node"),
    /** See [NodeCatalog] for the full, executable list. */
    val type: String,
    val x: Float = 0f,
    val y: Float = 0f,
    /** Literal inputs typed by the node (numbers, strings, target ids...). */
    val values: Map<String, String> = emptyMap()
)

data class GraphEdge(
    val id: String = Ids.next("edge"),
    val fromNode: String,
    val fromPort: String,
    val toNode: String,
    val toPort: String
)

data class GraphVariable(
    val name: String = "variable",
    val type: String = "number", // number | string | bool
    val initial: String = "0"
)

/** Node descriptors shared by the palette UI and the compiler. */
object NodeCatalog {
    enum class PortKind { Flow, Number, String, Bool, Object }

    data class Port(val name: String, val kind: PortKind, val label: String = name, val default: String = "")

    data class NodeDef(
        val type: String,
        val title: String,
        val category: String,
        val inputs: List<Port>,
        val outputs: List<Port>,
        /** Events produce a flow at "then"; actions consume "do". */
        val isEvent: Boolean = false,
        val color: Long = 0xFF6C63FF
    )

    const val CAT_EVENTS = "Events"
    const val CAT_ACTIONS = "Actions"
    const val CAT_MATH = "Math"
    const val CAT_LOGIC = "Logic"
    const val CAT_VARIABLES = "Variables"
    const val CAT_GAME = "Game"

    private fun flow(vararg names: String) = names.map { Port(it, PortKind.Flow, it) }
    private fun nums(vararg names: String) = names.map { Port(it, PortKind.Number, it, "0") }

    val defs: List<NodeDef> = listOf(
        // --- Events -------------------------------------------------------
        NodeDef("onStart", "On Start", CAT_EVENTS, emptyList(), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onUpdate", "On Update", CAT_EVENTS, emptyList(), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onTouch", "On Touch", CAT_EVENTS, emptyList(), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onCollision", "On Collision", CAT_EVENTS,
            listOf(Port("with", PortKind.String, "with tag", "Player")), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onKey", "On Key", CAT_EVENTS,
            listOf(Port("key", PortKind.String, "key", "space")), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onButton", "On Button Click", CAT_EVENTS,
            listOf(Port("action", PortKind.String, "action", "jump")), flow("then"), isEvent = true, color = 0xFF00D9FF),
        NodeDef("onTimer", "Every N Seconds", CAT_EVENTS,
            listOf(Port("interval", PortKind.Number, "seconds", "1")), flow("then"), isEvent = true, color = 0xFF00D9FF),

        // --- Transform actions -------------------------------------------
        NodeDef("move", "Move", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "0"), Port("y", PortKind.Number, "y", "0"),
                Port("z", PortKind.Number, "z", "0"), Port("space", PortKind.String, "space", "world")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("moveAxis", "Move By Input", CAT_ACTIONS,
            listOf(Port("axis", PortKind.String, "axis", "horizontal"), Port("speed", PortKind.Number, "speed", "5")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("jump", "Jump", CAT_ACTIONS,
            listOf(Port("force", PortKind.Number, "force", "6")), flow("then"), color = 0xFF6C63FF),
        NodeDef("rotate", "Rotate", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "0"), Port("y", PortKind.Number, "y", "90"),
                Port("z", PortKind.Number, "z", "0")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("lookAt", "Look At", CAT_ACTIONS,
            listOf(Port("target", PortKind.String, "object", "")), flow("then"), color = 0xFF6C63FF),
        NodeDef("setScale", "Set Scale", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "1"), Port("y", PortKind.Number, "y", "1"),
                Port("z", PortKind.Number, "z", "1")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("setVisible", "Set Visible", CAT_ACTIONS,
            listOf(Port("value", PortKind.Bool, "visible", "true")), flow("then"), color = 0xFF6C63FF),
        NodeDef("setActive", "Set Active", CAT_ACTIONS,
            listOf(Port("value", PortKind.Bool, "active", "true")), flow("then"), color = 0xFF6C63FF),
        NodeDef("destroy", "Destroy Object", CAT_ACTIONS, emptyList(), flow("then"), color = 0xFF6C63FF),
        NodeDef("spawn", "Spawn Prefab", CAT_ACTIONS,
            listOf(Port("prefab", PortKind.String, "prefab", ""), Port("x", PortKind.Number, "x", "0"),
                Port("y", PortKind.Number, "y", "0"), Port("z", PortKind.Number, "z", "0")),
            flow("then"), color = 0xFF6C63FF),

        // --- Velocity / physics ------------------------------------------
        NodeDef("applyForce", "Apply Force", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "0"), Port("y", PortKind.Number, "y", "0"),
                Port("z", PortKind.Number, "z", "0")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("setVelocity", "Set Velocity", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "0"), Port("y", PortKind.Number, "y", "0"),
                Port("z", PortKind.Number, "z", "0")),
            flow("then"), color = 0xFF6C63FF),

        // --- Audio / animation / scenes ----------------------------------
        NodeDef("playSound", "Play Sound", CAT_ACTIONS,
            listOf(Port("asset", PortKind.String, "clip", ""), Port("volume", PortKind.Number, "volume", "1")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("playMusic", "Play Music", CAT_ACTIONS,
            listOf(Port("asset", PortKind.String, "clip", ""), Port("loop", PortKind.Bool, "loop", "true")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("stopAudio", "Stop Audio", CAT_ACTIONS, emptyList(), flow("then"), color = 0xFF6C63FF),
        NodeDef("playAnimation", "Play Animation", CAT_ACTIONS,
            listOf(Port("clip", PortKind.String, "clip", "")), flow("then"), color = 0xFF6C63FF),
        NodeDef("animateTo", "Animate To", CAT_ACTIONS,
            listOf(Port("x", PortKind.Number, "x", "0"), Port("y", PortKind.Number, "y", "0"),
                Port("duration", PortKind.Number, "seconds", "0.5")),
            flow("then"), color = 0xFF6C63FF),
        NodeDef("loadScene", "Load Scene", CAT_ACTIONS,
            listOf(Port("scene", PortKind.String, "scene", "")), flow("then"), color = 0xFF6C63FF),
        NodeDef("restartScene", "Restart Scene", CAT_ACTIONS, emptyList(), flow("then"), color = 0xFF6C63FF),
        NodeDef("haptic", "Haptic Feedback", CAT_ACTIONS,
            listOf(Port("ms", PortKind.Number, "ms", "30")), flow("then"), color = 0xFF6C63FF),
        NodeDef("setUiText", "Set UI Text", CAT_ACTIONS,
            listOf(Port("object", PortKind.String, "ui object", ""), Port("text", PortKind.String, "text", "")),
            flow("then"), color = 0xFF6C63FF),

        // --- Math ---------------------------------------------------------
        NodeDef("add", "Add", CAT_MATH,
            listOf(Port("a", PortKind.Number, "a", "0"), Port("b", PortKind.Number, "b", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("subtract", "Subtract", CAT_MATH,
            listOf(Port("a", PortKind.Number, "a", "0"), Port("b", PortKind.Number, "b", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("multiply", "Multiply", CAT_MATH,
            listOf(Port("a", PortKind.Number, "a", "1"), Port("b", PortKind.Number, "b", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("divide", "Divide", CAT_MATH,
            listOf(Port("a", PortKind.Number, "a", "1"), Port("b", PortKind.Number, "b", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("clamp", "Clamp", CAT_MATH,
            listOf(Port("value", PortKind.Number, "value", "0"), Port("min", PortKind.Number, "min", "0"),
                Port("max", PortKind.Number, "max", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("random", "Random", CAT_MATH,
            listOf(Port("min", PortKind.Number, "min", "0"), Port("max", PortKind.Number, "max", "1")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),
        NodeDef("distance", "Distance", CAT_MATH,
            listOf(Port("object", PortKind.String, "other", "")),
            flow("then") + Port("result", PortKind.Number, "distance"), color = 0xFF2ECC71),
        NodeDef("getPosition", "Object Position", CAT_MATH,
            listOf(Port("object", PortKind.String, "object", "")),
            flow("then") + listOf(Port("x", PortKind.Number, "x"), Port("y", PortKind.Number, "y"),
                Port("z", PortKind.Number, "z")), color = 0xFF2ECC71),
        NodeDef("dot", "Dot Product", CAT_MATH,
            listOf(Port("ax", PortKind.Number, "ax", "0"), Port("ay", PortKind.Number, "ay", "0"),
                Port("bx", PortKind.Number, "bx", "0"), Port("by", PortKind.Number, "by", "0")),
            flow("then") + Port("result", PortKind.Number, "result"), color = 0xFF2ECC71),

        // --- Logic --------------------------------------------------------
        NodeDef("if", "If", CAT_LOGIC,
            listOf(Port("condition", PortKind.Bool, "condition", "true")),
            flow("true", "false"), color = 0xFFF39C12),
        NodeDef("compare", "Compare", CAT_LOGIC,
            listOf(Port("a", PortKind.Number, "a", "0"), Port("op", PortKind.String, "op", ">"),
                Port("b", PortKind.Number, "b", "0")),
            flow("then") + Port("result", PortKind.Bool, "result"), color = 0xFFF39C12),
        NodeDef("gate", "Gate (once)", CAT_LOGIC, emptyList(), flow("then"), color = 0xFFF39C12),
        NodeDef("forEachLoop", "Repeat N Times", CAT_LOGIC,
            listOf(Port("count", PortKind.Number, "count", "3")), flow("body", "done"), color = 0xFFF39C12),
        NodeDef("whileLoop", "While", CAT_LOGIC,
            listOf(Port("condition", PortKind.Bool, "condition", "true"),
                Port("maxIterations", PortKind.Number, "max", "100")),
            flow("body", "done"), color = 0xFFF39C12),
        NodeDef("delay", "Delay", CAT_LOGIC,
            listOf(Port("seconds", PortKind.Number, "seconds", "1")), flow("then"), color = 0xFFF39C12),

        // --- Variables ----------------------------------------------------
        NodeDef("setVar", "Set Variable", CAT_VARIABLES,
            listOf(Port("name", PortKind.String, "name", "score"), Port("value", PortKind.Number, "value", "0")),
            flow("then"), color = 0xFF9B59B6),
        NodeDef("getVar", "Get Variable", CAT_VARIABLES,
            listOf(Port("name", PortKind.String, "name", "score")),
            flow("then") + Port("result", PortKind.Number, "value"), color = 0xFF9B59B6),
        NodeDef("addVar", "Add To Variable", CAT_VARIABLES,
            listOf(Port("name", PortKind.String, "name", "score"), Port("amount", PortKind.Number, "amount", "1")),
            flow("then") + Port("result", PortKind.Number, "value"), color = 0xFF9B59B6),
        NodeDef("setVarString", "Set Text Variable", CAT_VARIABLES,
            listOf(Port("name", PortKind.String, "name", "message"), Port("value", PortKind.String, "value", "")),
            flow("then"), color = 0xFF9B59B6),

        // --- Game ---------------------------------------------------------
        NodeDef("findObject", "Find Object", CAT_GAME,
            listOf(Port("name", PortKind.String, "name", "")),
            flow("then") + Port("object", PortKind.Object, "object"), color = 0xFFE74C3C),
        NodeDef("setTag", "Set Tag", CAT_GAME,
            listOf(Port("tag", PortKind.String, "tag", "")), flow("then"), color = 0xFFE74C3C),
        NodeDef("cameraFollow", "Camera Follow", CAT_GAME,
            listOf(Port("target", PortKind.String, "target", "")), flow("then"), color = 0xFFE74C3C),
        NodeDef("log", "Log Message", CAT_GAME,
            listOf(Port("message", PortKind.String, "message", "hello")), flow("then"), color = 0xFFE74C3C)
    )

    private val byType = defs.associateBy { it.type }

    fun def(type: String): NodeDef? = byType[type]
    fun byCategory(): Map<String, List<NodeDef>> = defs.groupBy { it.category }
    fun require(type: String): NodeDef = byType[type] ?: error("Unknown node type '$type'")
}
