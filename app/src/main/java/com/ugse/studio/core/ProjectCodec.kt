package com.ugse.studio.core

import com.ugse.studio.model.AnimationClip
import com.ugse.studio.model.AnimationTrack
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.GraphEdge
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.GraphVariable
import com.ugse.studio.model.Keyframe
import com.ugse.studio.model.Material
import com.ugse.studio.model.PostProcessing
import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectSettings
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Scene
import com.ugse.studio.model.ScriptFile
import com.ugse.studio.model.TileLayer
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph

/**
 * Canonical reader/writer for `project.json`.
 *
 * The format is documented in docs/PROJECT_FORMAT.md. Rules that matter:
 *  - unknown top-level fields and unknown component types round-trip verbatim;
 *  - every field has a documented default, so truncated files still load;
 *  - the writer is deterministic (stable ordering), so diffs/version history
 *    and content hashing are meaningful.
 */
object ProjectCodec {

    // ------------------------------------------------------------------ write

    fun toJson(project: Project): JsonObject {
        val o = JsonObject()
        o["formatVersion"] = JsonNumber(project.formatVersion.toDouble())
        o["id"] = JsonString(project.id)
        o["name"] = JsonString(project.name)
        o["kind"] = JsonString(project.kind)
        o["created"] = JsonNumber(project.created.toDouble())
        o["modified"] = JsonNumber(project.modified.toDouble())
        o["startSceneId"] = JsonString(project.startScene?.id ?: "")
        o["settings"] = settingsToJson(project.settings)

        val scenes = JsonArray()
        project.scenes.forEach { scenes.add(sceneToJson(it)) }
        o["scenes"] = scenes

        o["assets"] = JsonArray(project.assets.map { assetToJson(it) as JsonValue }.toMutableList())
        o["scripts"] = JsonArray(project.scripts.map { scriptToJson(it) as JsonValue }.toMutableList())
        o["graphs"] = JsonArray(project.graphs.map { graphToJson(it) as JsonValue }.toMutableList())
        o["clips"] = JsonArray(project.clips.map { clipToJson(it) as JsonValue }.toMutableList())
        o["materials"] = JsonArray(project.materials.map { materialToJson(it) as JsonValue }.toMutableList())

        val meta = JsonObject()
        for ((k, v) in project.meta) meta[k] = JsonString(v)
        o["meta"] = meta

        for ((k, raw) in project.unknownFields) {
            if (o.has(k)) continue
            JsonParser.parseObjectOrNull("{\"v\":$raw}")?.let { o[k] = it["v"] ?: JsonNull.INSTANCE }
        }
        return o
    }

    fun write(project: Project): String = toJson(project).toJson(pretty = true)

    fun settingsToJson(s: ProjectSettings): JsonObject = JsonObject().also { o ->
        o["packageName"] = JsonString(s.packageName)
        o["versionName"] = JsonString(s.versionName)
        o["versionCode"] = JsonNumber(s.versionCode.toDouble())
        o["orientation"] = JsonString(s.orientation)
        o["showFps"] = JsonBool(s.showFps)
        o["targetFps"] = JsonNumber(s.targetFps.toDouble())
        o["gravity2d"] = ComponentCodec.vec2ToJson(s.gravity2d)
        o["gravity3d"] = ComponentCodec.vec3ToJson(s.gravity3d)
        o["shadowQuality"] = JsonString(s.shadowQuality)
        o["renderScale"] = JsonNumber(s.renderScale.toDouble())
        o["vsync"] = JsonBool(s.vsync)
        o["iconAssetId"] = JsonString(s.iconAssetId ?: "")
        o["splashColor"] = ComponentCodec.rgbaToJson(s.splashColor)
        o["audioMasterVolume"] = JsonNumber(s.audioMasterVolume.toDouble())
        o["audioMusicVolume"] = JsonNumber(s.audioMusicVolume.toDouble())
        o["audioSfxVolume"] = JsonNumber(s.audioSfxVolume.toDouble())
        o["debugDraw"] = JsonBool(s.debugDraw)
    }

    fun sceneToJson(scene: Scene): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(scene.id)
        o["name"] = JsonString(scene.name)
        o["dimension"] = JsonString(scene.dimension)
        scene.gravity2d?.let { o["gravity2d"] = ComponentCodec.vec2ToJson(it) }
        o["ambientColor"] = ComponentCodec.rgbaToJson(scene.ambientColor)
        o["ambientIntensity"] = JsonNumber(scene.ambientIntensity.toDouble())
        o["postProcessing"] = postToJson(scene.postProcessing)
        val arr = JsonArray()
        scene.rootEntities().forEach { arr.add(objectToJson(it)) }
        o["objects"] = arr
    }

    fun objectToJson(obj: GameObject): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(obj.id)
        o["name"] = JsonString(obj.name)
        o["parentId"] = JsonString(obj.parentId ?: "")
        o["position"] = ComponentCodec.vec3ToJson(obj.position)
        o["rotation"] = ComponentCodec.vec3ToJson(obj.rotation)
        o["scale"] = ComponentCodec.vec3ToJson(obj.scale)
        o["visible"] = JsonBool(obj.visible)
        o["active"] = JsonBool(obj.active)
        o["layer"] = JsonString(obj.layer)
        o["tag"] = JsonString(obj.tag)
        o["order"] = JsonNumber(obj.order.toDouble())
        o["locked"] = JsonBool(obj.locked)
        val comps = JsonArray()
        obj.components.forEach { comps.add(ComponentCodec.write(it)) }
        o["components"] = comps
        val props = JsonObject()
        for ((k, v) in obj.properties) props[k] = JsonString(v)
        o["properties"] = props
    }

    fun assetToJson(a: AssetRef): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(a.id)
        o["name"] = JsonString(a.name)
        o["type"] = JsonString(a.type)
        o["path"] = JsonString(a.path)
        o["sizeBytes"] = JsonNumber(a.sizeBytes.toDouble())
        o["width"] = JsonNumber(a.width.toDouble())
        o["height"] = JsonNumber(a.height.toDouble())
        o["imported"] = JsonNumber(a.imported.toDouble())
        o["tags"] = jsonListOfStrings(a.tags)
        val meta = JsonObject()
        for ((k, v) in a.meta) meta[k] = JsonString(v)
        o["meta"] = meta
    }

    fun scriptToJson(s: ScriptFile): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(s.id)
        o["name"] = JsonString(s.name)
        o["language"] = JsonString(s.language)
        o["source"] = JsonString(s.source)
        o["created"] = JsonNumber(s.created.toDouble())
        o["modified"] = JsonNumber(s.modified.toDouble())
        o["enabled"] = JsonBool(s.enabled)
    }

    fun graphToJson(g: VisualGraph): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(g.id)
        o["name"] = JsonString(g.name)
        o["modified"] = JsonNumber(g.modified.toDouble())
        val nodes = JsonArray()
        for (n in g.nodes) {
            val no = JsonObject()
            no["id"] = JsonString(n.id)
            no["type"] = JsonString(n.type)
            no["x"] = JsonNumber(n.x.toDouble())
            no["y"] = JsonNumber(n.y.toDouble())
            val vals = JsonObject()
            for ((k, v) in n.values) vals[k] = JsonString(v)
            no["values"] = vals
            nodes.add(no)
        }
        o["nodes"] = nodes
        val edges = JsonArray()
        for (e in g.edges) {
            edges.add(JsonWriter.obj(
                "id" to JsonString(e.id),
                "fromNode" to JsonString(e.fromNode),
                "fromPort" to JsonString(e.fromPort),
                "toNode" to JsonString(e.toNode),
                "toPort" to JsonString(e.toPort)
            ))
        }
        o["edges"] = edges
        val vars = JsonArray()
        for (v in g.variables) {
            vars.add(JsonWriter.obj(
                "name" to JsonString(v.name),
                "type" to JsonString(v.type),
                "initial" to JsonString(v.initial)
            ))
        }
        o["variables"] = vars
    }

    fun clipToJson(c: AnimationClip): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(c.id)
        o["name"] = JsonString(c.name)
        o["kind"] = JsonString(c.kind)
        o["fps"] = JsonNumber(c.fps.toDouble())
        o["loop"] = JsonBool(c.loop)
        o["speed"] = JsonNumber(c.speed.toDouble())
        o["spriteAssetId"] = JsonString(c.spriteAssetId ?: "")
        o["frameWidth"] = JsonNumber(c.frameWidth.toDouble())
        o["frameHeight"] = JsonNumber(c.frameHeight.toDouble())
        o["frames"] = JsonArray(c.frames.map { JsonNumber(it.toDouble()) as JsonValue }.toMutableList())
        val tracks = JsonArray()
        for (t in c.tracks) {
            val to = JsonObject()
            to["path"] = JsonString(t.path)
            val keys = JsonArray()
            for (k in t.keys) {
                keys.add(JsonWriter.obj(
                    "time" to JsonNumber(k.time.toDouble()),
                    "value" to ComponentCodec.vec3ToJson(k.value),
                    "easing" to JsonString(k.easing)
                ))
            }
            to["keys"] = keys
            tracks.add(to)
        }
        o["tracks"] = tracks
    }

    fun materialToJson(m: Material): JsonObject = JsonObject().also { o ->
        o["id"] = JsonString(m.id)
        o["name"] = JsonString(m.name)
        o["baseColor"] = ComponentCodec.rgbaToJson(m.baseColor)
        o["metallic"] = JsonNumber(m.metallic.toDouble())
        o["roughness"] = JsonNumber(m.roughness.toDouble())
        o["emissive"] = ComponentCodec.rgbaToJson(m.emissive)
        o["emissiveStrength"] = JsonNumber(m.emissiveStrength.toDouble())
        o["opacity"] = JsonNumber(m.opacity.toDouble())
        o["textureAssetId"] = JsonString(m.textureAssetId ?: "")
        o["normalMapAssetId"] = JsonString(m.normalMapAssetId ?: "")
        o["tiling"] = ComponentCodec.vec2ToJson(m.tiling)
        o["doubleSided"] = JsonBool(m.doubleSided)
        o["alphaMode"] = JsonString(m.alphaMode)
        o["unlit"] = JsonBool(m.unlit)
    }

    private fun postToJson(p: PostProcessing): JsonObject = JsonObject().also { o ->
        o["bloom"] = JsonBool(p.bloom)
        o["bloomIntensity"] = JsonNumber(p.bloomIntensity.toDouble())
        o["vignette"] = JsonBool(p.vignette)
        o["vignetteIntensity"] = JsonNumber(p.vignetteIntensity.toDouble())
        o["colorGrading"] = JsonBool(p.colorGrading)
        o["exposure"] = JsonNumber(p.exposure.toDouble())
        o["saturation"] = JsonNumber(p.saturation.toDouble())
        o["fog"] = JsonBool(p.fog)
        o["fogColor"] = ComponentCodec.rgbaToJson(p.fogColor)
        o["fogDensity"] = JsonNumber(p.fogDensity.toDouble())
        o["ssao"] = JsonBool(p.ssao)
    }

    // ------------------------------------------------------------------- read

    fun fromJson(o: JsonObject): Project {
        val known = setOf(
            "formatVersion", "id", "name", "kind", "created", "modified", "startSceneId",
            "settings", "scenes", "assets", "scripts", "graphs", "clips", "materials", "meta"
        )
        val unknown = LinkedHashMap<String, String>()
        for ((k, v) in o.entries) if (k !in known) unknown[k] = v.toJson(false)

        val scenes = o.arr("scenes")?.objects()?.map { sceneFromJson(it) }?.toMutableList()
            ?: mutableListOf(Scene(name = "Scene"))
        if (scenes.isEmpty()) scenes.add(Scene(name = "Scene"))

        val startId = o.str("startSceneId")?.takeIf { it.isNotEmpty() }
            ?.takeIf { id -> scenes.any { it.id == id } }
            ?: scenes.first().id

        return Project(
            id = o.str("id") ?: "project-imported",
            name = o.str("name") ?: "Untitled",
            kind = o.str("kind") ?: "2d",
            created = o.long("created", System.currentTimeMillis()),
            modified = o.long("modified", System.currentTimeMillis()),
            scenes = scenes,
            startSceneId = startId,
            assets = o.arr("assets")?.objects()?.map { assetFromJson(it) } ?: emptyList(),
            scripts = o.arr("scripts")?.objects()?.map { scriptFromJson(it) } ?: emptyList(),
            graphs = o.arr("graphs")?.objects()?.map { graphFromJson(it) } ?: emptyList(),
            clips = o.arr("clips")?.objects()?.map { clipFromJson(it) } ?: emptyList(),
            materials = o.arr("materials")?.objects()?.map { materialFromJson(it) }
                ?: listOf(Material(id = "material-default", name = "Default")),
            settings = o.obj("settings")?.let { settingsFromJson(it) } ?: ProjectSettings(),
            meta = o.obj("meta")?.entries?.mapNotNull { (k, v) -> (v as? JsonString)?.let { k to it.value } }?.toMap()
                ?: emptyMap(),
            unknownFields = unknown,
            formatVersion = o.int("formatVersion", Project.FORMAT_VERSION)
        )
    }

    fun parse(text: String): Project = fromJson(JsonParser.parseObject(text))

    fun parseBytes(bytes: ByteArray): Project = fromJson(JsonParser.parseBytes(bytes) as JsonObject)

    private fun settingsFromJson(o: JsonObject): ProjectSettings {
        val d = ProjectSettings()
        return ProjectSettings(
            packageName = o.str("packageName") ?: d.packageName,
            versionName = o.str("versionName") ?: d.versionName,
            versionCode = o.int("versionCode", d.versionCode),
            orientation = o.str("orientation") ?: d.orientation,
            showFps = o.bool("showFps", d.showFps),
            targetFps = o.int("targetFps", d.targetFps),
            gravity2d = o.obj("gravity2d")?.let { ComponentCodec.readVec2(it) } ?: d.gravity2d,
            gravity3d = o.obj("gravity3d")?.let { ComponentCodec.readVec3(it) } ?: d.gravity3d,
            shadowQuality = o.str("shadowQuality") ?: d.shadowQuality,
            renderScale = o.num("renderScale", d.renderScale).coerceIn(0.5f, 2f),
            vsync = o.bool("vsync", d.vsync),
            iconAssetId = o.str("iconAssetId")?.takeIf { it.isNotEmpty() },
            splashColor = o.obj("splashColor")?.let { ComponentCodec.readRgba(it, d.splashColor) } ?: d.splashColor,
            audioMasterVolume = o.num("audioMasterVolume", d.audioMasterVolume),
            audioMusicVolume = o.num("audioMusicVolume", d.audioMusicVolume),
            audioSfxVolume = o.num("audioSfxVolume", d.audioSfxVolume),
            debugDraw = o.bool("debugDraw", d.debugDraw)
        )
    }

    fun sceneFromJson(o: JsonObject): Scene = Scene(
        id = o.str("id") ?: "scene-imported",
        name = o.str("name") ?: "Scene",
        dimension = o.str("dimension") ?: "2d",
        gravity2d = o.obj("gravity2d")?.let { ComponentCodec.readVec2(it) },
        ambientColor = o.obj("ambientColor")?.let { ComponentCodec.readRgba(it) } ?: Rgba(0.45f, 0.47f, 0.55f, 1f),
        ambientIntensity = o.num("ambientIntensity", 0.55f),
        postProcessing = o.obj("postProcessing")?.let { postFromJson(it) } ?: PostProcessing(),
        objects = o.arr("objects")?.objects()?.map { objectFromJson(it) } ?: emptyList()
    )

    private fun postFromJson(o: JsonObject) = PostProcessing(
        bloom = o.bool("bloom", false),
        bloomIntensity = o.num("bloomIntensity", 0.6f),
        vignette = o.bool("vignette", false),
        vignetteIntensity = o.num("vignetteIntensity", 0.35f),
        colorGrading = o.bool("colorGrading", false),
        exposure = o.num("exposure", 1f),
        saturation = o.num("saturation", 1f),
        fog = o.bool("fog", false),
        fogColor = o.obj("fogColor")?.let { ComponentCodec.readRgba(it, Rgba(0.5f, 0.55f, 0.65f, 1f)) }
            ?: Rgba(0.5f, 0.55f, 0.65f, 1f),
        fogDensity = o.num("fogDensity", 0.02f),
        ssao = o.bool("ssao", false)
    )

    fun objectFromJson(o: JsonObject): GameObject = GameObject(
        id = o.str("id") ?: "obj-imported",
        name = o.str("name") ?: "Object",
        parentId = o.str("parentId")?.takeIf { it.isNotEmpty() },
        position = o.obj("position")?.let { ComponentCodec.readVec3(it) } ?: Vec3.Zero,
        rotation = o.obj("rotation")?.let { ComponentCodec.readVec3(it) } ?: Vec3.Zero,
        scale = o.obj("scale")?.let { ComponentCodec.readVec3(it) }?.let {
            if (it == Vec3.Zero) Vec3.One else it
        } ?: Vec3.One,
        visible = o.bool("visible", true),
        active = o.bool("active", true),
        layer = o.str("layer") ?: "Default",
        tag = o.str("tag") ?: "",
        order = o.int("order", 0),
        locked = o.bool("locked", false),
        components = o.arr("components")?.objects()?.map { ComponentCodec.read(it) } ?: emptyList(),
        properties = o.obj("properties")?.entries
            ?.mapNotNull { (k, v) -> (v as? JsonString)?.let { k to it.value } }?.toMap() ?: emptyMap()
    )

    fun assetFromJson(o: JsonObject): AssetRef = AssetRef(
        id = o.str("id") ?: "asset-imported",
        name = o.str("name") ?: "asset",
        type = o.str("type") ?: "other",
        path = o.str("path") ?: "",
        sizeBytes = o.long("sizeBytes", 0),
        width = o.int("width", 0),
        height = o.int("height", 0),
        imported = o.long("imported", System.currentTimeMillis()),
        tags = o.strList("tags"),
        meta = o.obj("meta")?.entries
            ?.mapNotNull { (k, v) -> (v as? JsonString)?.let { k to it.value } }?.toMap() ?: emptyMap()
    )

    fun scriptFromJson(o: JsonObject): ScriptFile = ScriptFile(
        id = o.str("id") ?: "script-imported",
        name = o.str("name") ?: "Behaviour",
        language = o.str("language") ?: "kotlin",
        source = o.str("source") ?: "",
        created = o.long("created", System.currentTimeMillis()),
        modified = o.long("modified", System.currentTimeMillis()),
        enabled = o.bool("enabled", true)
    )

    fun graphFromJson(o: JsonObject): VisualGraph = VisualGraph(
        id = o.str("id") ?: "graph-imported",
        name = o.str("name") ?: "Behaviour",
        modified = o.long("modified", System.currentTimeMillis()),
        nodes = o.arr("nodes")?.objects()?.map { n ->
            GraphNode(
                id = n.str("id") ?: "node-imported",
                type = n.str("type") ?: "onStart",
                x = n.num("x", 0f),
                y = n.num("y", 0f),
                values = n.obj("values")?.entries
                    ?.mapNotNull { (k, v) -> (v as? JsonString)?.let { k to it.value } }?.toMap() ?: emptyMap()
            )
        } ?: emptyList(),
        edges = o.arr("edges")?.objects()?.map { e ->
            GraphEdge(
                id = e.str("id") ?: "edge-imported",
                fromNode = e.str("fromNode") ?: "",
                fromPort = e.str("fromPort") ?: "",
                toNode = e.str("toNode") ?: "",
                toPort = e.str("toPort") ?: ""
            )
        } ?: emptyList(),
        variables = o.arr("variables")?.objects()?.map { v ->
            GraphVariable(
                name = v.str("name") ?: "variable",
                type = v.str("type") ?: "number",
                initial = v.str("initial") ?: "0"
            )
        } ?: emptyList()
    )

    fun clipFromJson(o: JsonObject): AnimationClip = AnimationClip(
        id = o.str("id") ?: "clip-imported",
        name = o.str("name") ?: "Clip",
        kind = o.str("kind") ?: "sprite",
        fps = o.num("fps", 12f),
        loop = o.bool("loop", true),
        speed = o.num("speed", 1f),
        spriteAssetId = o.str("spriteAssetId")?.takeIf { it.isNotEmpty() },
        frameWidth = o.int("frameWidth", 64),
        frameHeight = o.int("frameHeight", 64),
        frames = o.arr("frames")?.ints() ?: emptyList(),
        tracks = o.arr("tracks")?.objects()?.map { t ->
            AnimationTrack(
                path = t.str("path") ?: "position",
                keys = t.arr("keys")?.objects()?.map { k ->
                    Keyframe(
                        time = k.num("time", 0f),
                        value = k.obj("value")?.let { ComponentCodec.readVec3(it) } ?: Vec3.Zero,
                        easing = k.str("easing") ?: "linear"
                    )
                } ?: emptyList()
            )
        } ?: emptyList()
    )

    fun materialFromJson(o: JsonObject): Material = Material(
        id = o.str("id") ?: "material-imported",
        name = o.str("name") ?: "Material",
        baseColor = o.obj("baseColor")?.let { ComponentCodec.readRgba(it) } ?: Rgba(0.75f, 0.75f, 0.8f, 1f),
        metallic = o.num("metallic", 0f),
        roughness = o.num("roughness", 0.55f),
        emissive = o.obj("emissive")?.let { ComponentCodec.readRgba(it, Rgba.Black) } ?: Rgba.Black,
        emissiveStrength = o.num("emissiveStrength", 0f),
        opacity = o.num("opacity", 1f),
        textureAssetId = o.str("textureAssetId")?.takeIf { it.isNotEmpty() },
        normalMapAssetId = o.str("normalMapAssetId")?.takeIf { it.isNotEmpty() },
        tiling = o.obj("tiling")?.let { ComponentCodec.readVec2(it) } ?: Vec2.One,
        doubleSided = o.bool("doubleSided", false),
        alphaMode = o.str("alphaMode") ?: "opaque",
        unlit = o.bool("unlit", false)
    )

    // ------------------------------------------------------- tile helper codec

    fun tileLayersToJson(layers: List<TileLayer>): JsonArray = JsonArray(
        layers.map { l ->
            JsonWriter.obj(
                "name" to JsonString(l.name),
                "visible" to JsonBool(l.visible),
                "cells" to jsonIntMap(l.cells)
            ) as JsonValue
        }.toMutableList()
    )
}
