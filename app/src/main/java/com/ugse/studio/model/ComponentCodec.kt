package com.ugse.studio.model

import com.ugse.studio.core.JsonArray
import com.ugse.studio.core.JsonNumber
import com.ugse.studio.core.JsonObject
import com.ugse.studio.core.JsonParser
import com.ugse.studio.core.JsonString
import com.ugse.studio.core.JsonValue
import com.ugse.studio.core.JsonWriter
import com.ugse.studio.core.arr
import com.ugse.studio.core.bool
import com.ugse.studio.core.int
import com.ugse.studio.core.intMap
import com.ugse.studio.core.jsonIntMap
import com.ugse.studio.core.jsonListOfStrings
import com.ugse.studio.core.objects
import com.ugse.studio.core.num
import com.ugse.studio.core.obj
import com.ugse.studio.core.str
import com.ugse.studio.core.strList

/**
 * Hand-written (de)serialization for every component type.
 *
 * Each `write` emits a `type` discriminator plus its fields; each `read` looks
 * only at the fields it knows about, so older readers tolerate newer files.
 * Unknown types round-trip verbatim through [UnknownComponent.raw].
 */
object ComponentCodec {

    // ---- small shared helpers ------------------------------------------------

    fun vec2ToJson(v: Vec2) = JsonWriter.obj("x" to JsonNumber(v.x.toDouble()), "y" to JsonNumber(v.y.toDouble()))
    fun vec3ToJson(v: Vec3) = JsonWriter.obj(
        "x" to JsonNumber(v.x.toDouble()),
        "y" to JsonNumber(v.y.toDouble()),
        "z" to JsonNumber(v.z.toDouble())
    )

    fun rgbaToJson(c: Rgba) = JsonWriter.obj(
        "r" to JsonNumber(c.r.toDouble()), "g" to JsonNumber(c.g.toDouble()),
        "b" to JsonNumber(c.b.toDouble()), "a" to JsonNumber(c.a.toDouble())
    )

    fun readVec2(o: JsonObject?): Vec2 = o?.let { Vec2(it.num("x", 0f), it.num("y", 0f)) } ?: Vec2.Zero
    fun readVec3(o: JsonObject?): Vec3 = o?.let { Vec3(it.num("x", 0f), it.num("y", 0f), it.num("z", 0f)) } ?: Vec3.Zero
    fun readRgba(o: JsonObject?, def: Rgba = Rgba.White): Rgba =
        o?.let { Rgba(it.num("r", def.r), it.num("g", def.g), it.num("b", def.b), it.num("a", def.a)) } ?: def

    private fun n(v: Float) = JsonNumber(v.toDouble())
    private fun n(v: Int) = JsonNumber(v.toDouble())
    private fun str(v: String) = JsonString(v) as JsonValue
    private fun nullableStr(v: String?) = if (v == null) JsonString("") else JsonString(v)
    private fun strOrNull(o: JsonObject, key: String): String? =
        (o[key] as? JsonString)?.value?.takeIf { it.isNotEmpty() }

    // ---- type discriminator --------------------------------------------------

    fun typeOf(c: Component): String = when (c) {
        is SpriteRenderer -> "sprite"
        is AnimatedSprite -> "animatedSprite"
        is Camera2D -> "camera2d"
        is ParallaxLayer -> "parallax"
        is ParticleEmitter2D -> "particles2d"
        is Rigidbody2D -> "rigidbody2d"
        is Collider2D -> "collider2d"
        is CharacterController2D -> "character2d"
        is TilemapRenderer -> "tilemap"
        is AudioSource -> "audioSource"
        is ScriptComponent -> "script"
        is MeshRenderer -> "mesh"
        is Light -> "light"
        is Camera3D -> "camera3d"
        is Rigidbody3D -> "rigidbody3d"
        is Collider3D -> "collider3d"
        is CharacterController3D -> "character3d"
        is Terrain -> "terrain"
        is Skybox -> "skybox"
        is ParticleEmitter3D -> "particles3d"
        is UiCanvas -> "uiCanvas"
        is UiText -> "uiText"
        is UiButton -> "uiButton"
        is UiJoystick -> "uiJoystick"
        is UiTouchButton -> "uiTouchButton"
        is UnknownComponent -> c.originalType.ifEmpty { "unknown" }
    }

    /** Groups used by the inspector/Add-Component menu. */
    fun categoryOf(type: String): String = when (type) {
        "sprite", "animatedSprite", "camera2d", "parallax", "particles2d", "tilemap" -> "Rendering 2D"
        "rigidbody2d", "collider2d", "character2d" -> "Physics 2D"
        "mesh", "light", "camera3d", "terrain", "skybox", "particles3d" -> "Rendering 3D"
        "rigidbody3d", "collider3d", "character3d" -> "Physics 3D"
        "uiCanvas", "uiText", "uiButton", "uiJoystick", "uiTouchButton" -> "UI & Controls"
        "audioSource" -> "Audio"
        "script" -> "Scripts"
        else -> "Other"
    }

    val allTypes: List<String> = listOf(
        "sprite", "animatedSprite", "camera2d", "parallax", "particles2d", "tilemap",
        "rigidbody2d", "collider2d", "character2d",
        "mesh", "light", "camera3d", "terrain", "skybox", "particles3d",
        "rigidbody3d", "collider3d", "character3d",
        "uiCanvas", "uiText", "uiButton", "uiJoystick", "uiTouchButton",
        "audioSource", "script"
    )

    // ---- write ---------------------------------------------------------------

    fun write(c: Component): JsonObject {
        val o = JsonObject()
        o["type"] = JsonString(typeOf(c))
        when (c) {
            is SpriteRenderer -> {
                o["assetId"] = nullableStr(c.assetId)
                o["color"] = rgbaToJson(c.color)
                o["width"] = n(c.width); o["height"] = n(c.height)
                o["sortingOrder"] = n(c.sortingOrder)
                o["flipX"] = JsonWriter.bool(c.flipX); o["flipY"] = JsonWriter.bool(c.flipY)
                o["opacity"] = n(c.opacity)
                c.frameIndex?.let { o["frameIndex"] = n(it) }
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is AnimatedSprite -> {
                o["clipId"] = nullableStr(c.clipId)
                o["color"] = rgbaToJson(c.color)
                o["width"] = n(c.width); o["height"] = n(c.height)
                o["autoPlay"] = JsonWriter.bool(c.autoPlay); o["loop"] = JsonWriter.bool(c.loop)
                o["speed"] = n(c.speed); o["sortingOrder"] = n(c.sortingOrder)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Camera2D -> {
                o["orthoSize"] = n(c.orthoSize)
                o["backgroundColor"] = rgbaToJson(c.backgroundColor)
                o["followTargetId"] = nullableStr(c.followTargetId)
                o["followSmoothing"] = n(c.followSmoothing)
                o["zoom"] = n(c.zoom); o["parallaxEnabled"] = JsonWriter.bool(c.parallaxEnabled)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is ParallaxLayer -> {
                o["assetId"] = nullableStr(c.assetId)
                o["factor"] = n(c.factor); o["repeatX"] = JsonWriter.bool(c.repeatX)
                o["tileWidth"] = n(c.tileWidth); o["yOffset"] = n(c.yOffset)
                o["color"] = rgbaToJson(c.color)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is ParticleEmitter2D -> {
                o["mode"] = str(c.mode); o["rate"] = n(c.rate); o["burstCount"] = n(c.burstCount)
                o["lifetime"] = n(c.lifetime); o["lifetimeVariance"] = n(c.lifetimeVariance)
                o["speed"] = n(c.speed); o["speedVariance"] = n(c.speedVariance)
                o["directionDeg"] = n(c.directionDeg); o["spreadDeg"] = n(c.spreadDeg)
                o["gravity"] = vec2ToJson(c.gravity)
                o["startSize"] = n(c.startSize); o["endSize"] = n(c.endSize)
                o["startColor"] = rgbaToJson(c.startColor); o["endColor"] = rgbaToJson(c.endColor)
                o["emitting"] = JsonWriter.bool(c.emitting)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Rigidbody2D -> {
                o["bodyType"] = str(c.bodyType.name); o["mass"] = n(c.mass)
                o["gravityScale"] = n(c.gravityScale); o["friction"] = n(c.friction)
                o["restitution"] = n(c.restitution); o["linearDamping"] = n(c.linearDamping)
                o["fixedRotation"] = JsonWriter.bool(c.fixedRotation)
                o["initialVelocity"] = vec2ToJson(c.initialVelocity)
                o["layer"] = n(c.layer); o["mask"] = n(c.mask)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Collider2D -> {
                o["shape"] = str(c.shape.name); o["width"] = n(c.width); o["height"] = n(c.height)
                o["radius"] = n(c.radius); o["offset"] = vec2ToJson(c.offset)
                o["isTrigger"] = JsonWriter.bool(c.isTrigger)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is CharacterController2D -> {
                o["moveSpeed"] = n(c.moveSpeed); o["jumpVelocity"] = n(c.jumpVelocity)
                o["maxFallSpeed"] = n(c.maxFallSpeed); o["grounded"] = JsonWriter.bool(c.grounded)
                o["canDoubleJump"] = JsonWriter.bool(c.canDoubleJump); o["airControl"] = n(c.airControl)
                o["coyoteTime"] = n(c.coyoteTime); o["inputAxis"] = str(c.inputAxis)
                o["autoJump"] = JsonWriter.bool(c.autoJump)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is TilemapRenderer -> {
                o["tileSetId"] = nullableStr(c.tileSetId)
                o["tileWidth"] = n(c.tileWidth); o["tileHeight"] = n(c.tileHeight)
                o["showGrid"] = JsonWriter.bool(c.showGrid)
                val arr = JsonArray()
                for (layer in c.layers) {
                    arr.add(JsonWriter.obj(
                        "name" to str(layer.name),
                        "visible" to JsonWriter.bool(layer.visible),
                        "cells" to jsonIntMap(layer.cells)
                    ))
                }
                o["layers"] = arr
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is AudioSource -> {
                o["assetId"] = nullableStr(c.assetId); o["volume"] = n(c.volume)
                o["pitch"] = n(c.pitch); o["loop"] = JsonWriter.bool(c.loop)
                o["playOnAwake"] = JsonWriter.bool(c.playOnAwake); o["spatial"] = JsonWriter.bool(c.spatial)
                o["maxDistance"] = n(c.maxDistance); o["bus"] = str(c.bus)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is ScriptComponent -> {
                o["scriptIds"] = jsonListOfStrings(c.scriptIds)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is MeshRenderer -> {
                o["mesh"] = str(c.mesh.name); o["meshAssetId"] = nullableStr(c.meshAssetId)
                o["materialId"] = nullableStr(c.materialId)
                o["castShadow"] = JsonWriter.bool(c.castShadow)
                o["receiveShadow"] = JsonWriter.bool(c.receiveShadow)
                o["wireframe"] = JsonWriter.bool(c.wireframe)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Light -> {
                o["lightType"] = str(c.type); o["color"] = rgbaToJson(c.color)
                o["intensity"] = n(c.intensity); o["range"] = n(c.range)
                o["spotAngle"] = n(c.spotAngle); o["castShadows"] = JsonWriter.bool(c.castShadows)
                o["shadowStrength"] = n(c.shadowStrength)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Camera3D -> {
                o["fieldOfView"] = n(c.fieldOfView); o["near"] = n(c.near); o["far"] = n(c.far)
                o["orthographic"] = JsonWriter.bool(c.orthographic); o["orthoSize"] = n(c.orthoSize)
                o["clearColor"] = rgbaToJson(c.clearColor)
                o["followTargetId"] = nullableStr(c.followTargetId)
                o["followDistance"] = n(c.followDistance); o["followHeight"] = n(c.followHeight)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Rigidbody3D -> {
                o["bodyType"] = str(c.bodyType.name); o["mass"] = n(c.mass)
                o["useGravity"] = JsonWriter.bool(c.useGravity); o["friction"] = n(c.friction)
                o["restitution"] = n(c.restitution); o["linearDamping"] = n(c.linearDamping)
                o["freezeRotation"] = JsonWriter.bool(c.freezeRotation)
                o["initialVelocity"] = vec3ToJson(c.initialVelocity)
                o["layer"] = n(c.layer); o["mask"] = n(c.mask)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Collider3D -> {
                o["shape"] = str(c.shape); o["size"] = vec3ToJson(c.size)
                o["radius"] = n(c.radius); o["height"] = n(c.height)
                o["center"] = vec3ToJson(c.center); o["isTrigger"] = JsonWriter.bool(c.isTrigger)
                o["isStatic"] = JsonWriter.bool(c.isStatic)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is CharacterController3D -> {
                o["walkSpeed"] = n(c.walkSpeed); o["runMultiplier"] = n(c.runMultiplier)
                o["jumpVelocity"] = n(c.jumpVelocity); o["grounded"] = JsonWriter.bool(c.grounded)
                o["gravity"] = n(c.gravity); o["mode"] = str(c.mode)
                o["mouseSensitivity"] = n(c.mouseSensitivity)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Terrain -> {
                o["resolution"] = n(c.resolution); o["size"] = n(c.size)
                o["maxHeight"] = n(c.maxHeight); o["theme"] = str(c.theme)
                o["materialId"] = nullableStr(c.materialId)
                val arr = JsonArray()
                c.heights.forEach { arr.add(n(it)) }
                o["heights"] = arr
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is Skybox -> {
                o["mode"] = str(c.mode); o["topColor"] = rgbaToJson(c.topColor)
                o["bottomColor"] = rgbaToJson(c.bottomColor)
                o["cubemapAssetId"] = nullableStr(c.cubemapAssetId)
                o["intensity"] = n(c.intensity)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is ParticleEmitter3D -> {
                o["rate"] = n(c.rate); o["burstCount"] = n(c.burstCount); o["mode"] = str(c.mode)
                o["lifetime"] = n(c.lifetime); o["speed"] = n(c.speed)
                o["startSize"] = n(c.startSize); o["endSize"] = n(c.endSize)
                o["startColor"] = rgbaToJson(c.startColor); o["endColor"] = rgbaToJson(c.endColor)
                o["gravity"] = vec3ToJson(c.gravity)
                o["emitting"] = JsonWriter.bool(c.emitting)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UiCanvas -> {
                o["referenceWidth"] = n(c.referenceWidth); o["referenceHeight"] = n(c.referenceHeight)
                o["scaleMode"] = str(c.scaleMode)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UiText -> {
                o["text"] = str(c.text); o["fontSize"] = n(c.fontSize)
                o["color"] = rgbaToJson(c.color); o["align"] = str(c.align)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UiButton -> {
                o["label"] = str(c.label); o["fontSize"] = n(c.fontSize)
                o["background"] = rgbaToJson(c.background); o["textColor"] = rgbaToJson(c.textColor)
                o["onPressedScriptId"] = nullableStr(c.onPressedScriptId)
                o["action"] = str(c.action); o["sceneId"] = nullableStr(c.sceneId)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UiJoystick -> {
                o["radius"] = n(c.radius); o["knobRadius"] = n(c.knobRadius)
                o["anchor"] = str(c.anchor); o["tint"] = rgbaToJson(c.tint)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UiTouchButton -> {
                o["label"] = str(c.label); o["radius"] = n(c.radius)
                o["anchor"] = str(c.anchor); o["action"] = str(c.action)
                o["onDownScriptId"] = nullableStr(c.onDownScriptId)
                o["onUpScriptId"] = nullableStr(c.onUpScriptId)
                o["tint"] = rgbaToJson(c.tint)
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
            is UnknownComponent -> {
                // type already written; keep the original payload untouched.
                JsonParser.parseObjectOrNull(c.raw)?.entries?.forEach { (k, v) ->
                    if (k != "type") o[k] = v
                }
                o["enabled"] = JsonWriter.bool(c.enabled)
            }
        }
        return o
    }

    // ---- read ----------------------------------------------------------------

    fun read(o: JsonObject): Component {
        val type = o.str("type") ?: "unknown"
        val enabled = o.bool("enabled", true)
        return when (type) {
            "sprite" -> SpriteRenderer(
                assetId = strOrNull(o, "assetId"),
                color = readRgba(o.obj("color")),
                width = o.num("width", 64f), height = o.num("height", 64f),
                sortingOrder = o.int("sortingOrder", 0),
                flipX = o.bool("flipX", false), flipY = o.bool("flipY", false),
                opacity = o.num("opacity", 1f),
                frameIndex = (o["frameIndex"] as? JsonNumber)?.value?.toInt(),
                enabled = enabled
            )
            "animatedSprite" -> AnimatedSprite(
                clipId = strOrNull(o, "clipId"),
                color = readRgba(o.obj("color")),
                width = o.num("width", 64f), height = o.num("height", 64f),
                autoPlay = o.bool("autoPlay", true), loop = o.bool("loop", true),
                speed = o.num("speed", 1f), sortingOrder = o.int("sortingOrder", 0),
                enabled = enabled
            )
            "camera2d" -> Camera2D(
                orthoSize = o.num("orthoSize", 360f),
                backgroundColor = readRgba(o.obj("backgroundColor"), Rgba(0.06f, 0.07f, 0.09f, 1f)),
                followTargetId = strOrNull(o, "followTargetId"),
                followSmoothing = o.num("followSmoothing", 6f),
                zoom = o.num("zoom", 1f),
                parallaxEnabled = o.bool("parallaxEnabled", true),
                enabled = enabled
            )
            "parallax" -> ParallaxLayer(
                assetId = strOrNull(o, "assetId"),
                factor = o.num("factor", 0.5f), repeatX = o.bool("repeatX", true),
                tileWidth = o.num("tileWidth", 1024f), yOffset = o.num("yOffset", 0f),
                color = readRgba(o.obj("color")), enabled = enabled
            )
            "particles2d" -> ParticleEmitter2D(
                mode = o.str("mode", "stream") ?: "stream",
                rate = o.num("rate", 40f), burstCount = o.int("burstCount", 24),
                lifetime = o.num("lifetime", 0.8f), lifetimeVariance = o.num("lifetimeVariance", 0.2f),
                speed = o.num("speed", 120f), speedVariance = o.num("speedVariance", 40f),
                directionDeg = o.num("directionDeg", -90f), spreadDeg = o.num("spreadDeg", 45f),
                gravity = readVec2(o.obj("gravity")),
                startSize = o.num("startSize", 8f), endSize = o.num("endSize", 0f),
                startColor = readRgba(o.obj("startColor"), Rgba(1f, 0.85f, 0.3f, 1f)),
                endColor = readRgba(o.obj("endColor"), Rgba(1f, 0.2f, 0.1f, 0f)),
                emitting = o.bool("emitting", true), enabled = enabled
            )
            "rigidbody2d" -> Rigidbody2D(
                bodyType = enumOrDefault(o.str("bodyType", "Dynamic"), BodyType.Dynamic),
                mass = o.num("mass", 1f), gravityScale = o.num("gravityScale", 1f),
                friction = o.num("friction", 0.4f), restitution = o.num("restitution", 0f),
                linearDamping = o.num("linearDamping", 0.02f),
                fixedRotation = o.bool("fixedRotation", false),
                initialVelocity = readVec2(o.obj("initialVelocity")),
                layer = o.int("layer", 1), mask = o.int("mask", 0xFF), enabled = enabled
            )
            "collider2d" -> Collider2D(
                shape = enumOrDefault(o.str("shape", "Box"), ColliderShape2D.Box),
                width = o.num("width", 64f), height = o.num("height", 64f),
                radius = o.num("radius", 32f), offset = readVec2(o.obj("offset")),
                isTrigger = o.bool("isTrigger", false), enabled = enabled
            )
            "character2d" -> CharacterController2D(
                moveSpeed = o.num("moveSpeed", 260f), jumpVelocity = o.num("jumpVelocity", 520f),
                maxFallSpeed = o.num("maxFallSpeed", 900f), grounded = o.bool("grounded", false),
                canDoubleJump = o.bool("canDoubleJump", false), airControl = o.num("airControl", 0.65f),
                coyoteTime = o.num("coyoteTime", 0.09f),
                inputAxis = o.str("inputAxis", "horizontal") ?: "horizontal",
                autoJump = o.bool("autoJump", false), enabled = enabled
            )
            "tilemap" -> TilemapRenderer(
                tileSetId = strOrNull(o, "tileSetId"),
                tileWidth = o.int("tileWidth", 32), tileHeight = o.int("tileHeight", 32),
                layers = o.arr("layers")?.objects()?.map { l ->
                    TileLayer(
                        name = l.str("name", "Layer") ?: "Layer",
                        visible = l.bool("visible", true),
                        cells = l.intMap("cells")
                    )
                } ?: listOf(TileLayer("Ground")),
                showGrid = o.bool("showGrid", true), enabled = enabled
            )
            "audioSource" -> AudioSource(
                assetId = strOrNull(o, "assetId"), volume = o.num("volume", 0.8f),
                pitch = o.num("pitch", 1f), loop = o.bool("loop", false),
                playOnAwake = o.bool("playOnAwake", false), spatial = o.bool("spatial", false),
                maxDistance = o.num("maxDistance", 25f), bus = o.str("bus", "sfx") ?: "sfx",
                enabled = enabled
            )
            "script" -> ScriptComponent(scriptIds = o.strList("scriptIds"), enabled = enabled)
            "mesh" -> MeshRenderer(
                mesh = enumOrDefault(o.str("mesh", "Cube"), PrimitiveMesh.Cube),
                meshAssetId = strOrNull(o, "meshAssetId"),
                materialId = strOrNull(o, "materialId"),
                castShadow = o.bool("castShadow", true),
                receiveShadow = o.bool("receiveShadow", true),
                wireframe = o.bool("wireframe", false), enabled = enabled
            )
            "light" -> Light(
                type = o.str("lightType", o.str("type", "directional") ?: "directional") ?: "directional",
                color = readRgba(o.obj("color")), intensity = o.num("intensity", 1.2f),
                range = o.num("range", 12f), spotAngle = o.num("spotAngle", 45f),
                castShadows = o.bool("castShadows", true),
                shadowStrength = o.num("shadowStrength", 0.65f), enabled = enabled
            )
            "camera3d" -> Camera3D(
                fieldOfView = o.num("fieldOfView", 60f), near = o.num("near", 0.1f),
                far = o.num("far", 400f), orthographic = o.bool("orthographic", false),
                orthoSize = o.num("orthoSize", 10f),
                clearColor = readRgba(o.obj("clearColor"), Rgba(0.06f, 0.07f, 0.09f, 1f)),
                followTargetId = strOrNull(o, "followTargetId"),
                followDistance = o.num("followDistance", 6f),
                followHeight = o.num("followHeight", 3f), enabled = enabled
            )
            "rigidbody3d" -> Rigidbody3D(
                bodyType = enumOrDefault(o.str("bodyType", "Dynamic"), BodyType.Dynamic),
                mass = o.num("mass", 1f), useGravity = o.bool("useGravity", true),
                friction = o.num("friction", 0.5f), restitution = o.num("restitution", 0.1f),
                linearDamping = o.num("linearDamping", 0.05f),
                freezeRotation = o.bool("freezeRotation", false),
                initialVelocity = readVec3(o.obj("initialVelocity")),
                layer = o.int("layer", 1), mask = o.int("mask", 0xFF), enabled = enabled
            )
            "collider3d" -> Collider3D(
                shape = o.str("shape", "box") ?: "box",
                size = readVec3(o.obj("size")).let { if (it == Vec3.Zero) Vec3.One else it },
                radius = o.num("radius", 0.5f), height = o.num("height", 2f),
                center = readVec3(o.obj("center")), isTrigger = o.bool("isTrigger", false),
                isStatic = o.bool("isStatic", false), enabled = enabled
            )
            "character3d" -> CharacterController3D(
                walkSpeed = o.num("walkSpeed", 4.5f),
                runMultiplier = o.num("runMultiplier", 1.8f),
                jumpVelocity = o.num("jumpVelocity", 6f), grounded = o.bool("grounded", false),
                gravity = o.num("gravity", -18f), mode = o.str("mode", "thirdPerson") ?: "thirdPerson",
                mouseSensitivity = o.num("mouseSensitivity", 2.2f), enabled = enabled
            )
            "terrain" -> Terrain(
                resolution = o.int("resolution", 33), size = o.num("size", 40f),
                maxHeight = o.num("maxHeight", 6f),
                heights = o.arr("heights")?.floatsSafe() ?: emptyList(),
                materialId = strOrNull(o, "materialId"),
                theme = o.str("theme", "grass") ?: "grass", enabled = enabled
            )
            "skybox" -> Skybox(
                mode = o.str("mode", "gradient") ?: "gradient",
                topColor = readRgba(o.obj("topColor"), Rgba(0.12f, 0.16f, 0.32f, 1f)),
                bottomColor = readRgba(o.obj("bottomColor"), Rgba(0.35f, 0.32f, 0.45f, 1f)),
                cubemapAssetId = strOrNull(o, "cubemapAssetId"),
                intensity = o.num("intensity", 1f), enabled = enabled
            )
            "particles3d" -> ParticleEmitter3D(
                rate = o.num("rate", 18f), burstCount = o.int("burstCount", 30),
                mode = o.str("mode", "stream") ?: "stream",
                lifetime = o.num("lifetime", 1.4f), speed = o.num("speed", 3f),
                startSize = o.num("startSize", 0.35f), endSize = o.num("endSize", 0.02f),
                startColor = readRgba(o.obj("startColor"), Rgba(0.4f, 0.9f, 1f, 1f)),
                endColor = readRgba(o.obj("endColor"), Rgba(0.2f, 0.3f, 1f, 0f)),
                gravity = readVec3(o.obj("gravity")).let { if (it == Vec3.Zero) Vec3(0f, -2f, 0f) else it },
                emitting = o.bool("emitting", true), enabled = enabled
            )
            "uiCanvas" -> UiCanvas(
                referenceWidth = o.num("referenceWidth", 1280f),
                referenceHeight = o.num("referenceHeight", 720f),
                scaleMode = o.str("scaleMode", "scaleWithScreen") ?: "scaleWithScreen",
                enabled = enabled
            )
            "uiText" -> UiText(
                text = o.str("text", "Score: 0") ?: "Score: 0",
                fontSize = o.num("fontSize", 32f), color = readRgba(o.obj("color")),
                align = o.str("align", "left") ?: "left", enabled = enabled
            )
            "uiButton" -> UiButton(
                label = o.str("label", "Play") ?: "Play", fontSize = o.num("fontSize", 28f),
                background = readRgba(o.obj("background"), Rgba(0.42f, 0.39f, 1f, 1f)),
                textColor = readRgba(o.obj("textColor")),
                onPressedScriptId = strOrNull(o, "onPressedScriptId"),
                action = o.str("action", "none") ?: "none",
                sceneId = strOrNull(o, "sceneId"), enabled = enabled
            )
            "uiJoystick" -> UiJoystick(
                radius = o.num("radius", 130f), knobRadius = o.num("knobRadius", 54f),
                anchor = o.str("anchor", "bottomLeft") ?: "bottomLeft",
                tint = readRgba(o.obj("tint"), Rgba(1f, 1f, 1f, 0.35f)), enabled = enabled
            )
            "uiTouchButton" -> UiTouchButton(
                label = o.str("label", "A") ?: "A", radius = o.num("radius", 60f),
                anchor = o.str("anchor", "bottomRight") ?: "bottomRight",
                action = o.str("action", "jump") ?: "jump",
                onDownScriptId = strOrNull(o, "onDownScriptId"),
                onUpScriptId = strOrNull(o, "onUpScriptId"),
                tint = readRgba(o.obj("tint"), Rgba(0.42f, 0.39f, 1f, 0.8f)), enabled = enabled
            )
            else -> UnknownComponent(originalType = type, raw = o.toJson(false), enabled = enabled)
        }
    }

    private fun JsonArray.floatsSafe(): List<Float> =
        items.mapNotNull { (it as? JsonNumber)?.value?.toFloat() }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, def: T): T =
        enumValues<T>().firstOrNull { it.name.equals(name, ignoreCase = true) } ?: def

    /** Human label for the inspector header / add-component menu. */
    fun label(type: String): String = when (type) {
        "sprite" -> "Sprite Renderer"
        "animatedSprite" -> "Animated Sprite"
        "camera2d" -> "Camera 2D"
        "parallax" -> "Parallax Layer"
        "particles2d" -> "Particle Emitter 2D"
        "tilemap" -> "Tilemap"
        "rigidbody2d" -> "Rigidbody 2D"
        "collider2d" -> "Collider 2D"
        "character2d" -> "Character Controller 2D"
        "mesh" -> "Mesh Renderer"
        "light" -> "Light"
        "camera3d" -> "Camera 3D"
        "rigidbody3d" -> "Rigidbody 3D"
        "collider3d" -> "Collider 3D"
        "character3d" -> "Character Controller 3D"
        "terrain" -> "Terrain"
        "skybox" -> "Skybox"
        "particles3d" -> "Particle System 3D"
        "uiCanvas" -> "Canvas"
        "uiText" -> "Text"
        "uiButton" -> "Button"
        "uiJoystick" -> "Virtual Joystick"
        "uiTouchButton" -> "Touch Button"
        "audioSource" -> "Audio Source"
        "script" -> "Script"
        "unknown" -> "Unknown Component"
        else -> type
    }

    /** Default instance for the Add-Component menu. */
    fun createDefault(type: String): Component = read(JsonObject().also { it["type"] = JsonString(type) })
}
