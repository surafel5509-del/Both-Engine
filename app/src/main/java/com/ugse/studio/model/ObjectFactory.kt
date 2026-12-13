package com.ugse.studio.model

/**
 * Concise, readable object construction helpers.
 *
 * Used by project templates, the six sample games, the primitive-creation menus
 * in both editors, and unit-test fixtures - so a "Player" built by the editor
 * toolbar is byte-identical to the one in a sample.
 */
object Objects {

    // -------------------------------------------------------------- 2D sprites

    fun sprite(
        name: String,
        x: Float = 0f,
        y: Float = 0f,
        width: Float = 64f,
        height: Float = 64f,
        color: Rgba = Rgba.White,
        assetId: String? = null,
        parent: String? = null,
        tag: String = "",
        sortingOrder: Int = 0
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 0f),
        parentId = parent,
        tag = tag,
        components = listOf(
            SpriteRenderer(
                assetId = assetId, color = color, width = width, height = height,
                sortingOrder = sortingOrder
            )
        )
    )

    fun animatedSprite(
        name: String,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        clipId: String?,
        parent: String? = null,
        tag: String = ""
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 0f),
        parentId = parent,
        tag = tag,
        components = listOf(AnimatedSprite(clipId = clipId, width = width, height = height))
    )

    fun withBody(
        obj: GameObject,
        shape: ColliderShape2D = ColliderShape2D.Box,
        width: Float = 64f,
        height: Float = 64f,
        radius: Float = 32f,
        dynamic: Boolean = true,
        trigger: Boolean = false,
        gravityScale: Float = 1f,
        friction: Float = 0.4f
    ): GameObject = obj.copy(
        components = obj.components + Collider2D(
            shape = shape, width = width, height = height, radius = radius, isTrigger = trigger
        ) + Rigidbody2D(
            bodyType = if (dynamic) BodyType.Dynamic else BodyType.Static,
            gravityScale = gravityScale,
            friction = friction
        )
    )

    fun withCharacter(
        obj: GameObject,
        moveSpeed: Float = 260f,
        jumpVelocity: Float = 520f,
        canDoubleJump: Boolean = false
    ): GameObject = obj.copy(
        components = obj.components + CharacterController2D(
            moveSpeed = moveSpeed, jumpVelocity = jumpVelocity, canDoubleJump = canDoubleJump
        )
    )

    fun withCollider(
        obj: GameObject,
        width: Float,
        height: Float,
        trigger: Boolean = false
    ): GameObject = obj.copy(
        components = obj.components + Collider2D(width = width, height = height, isTrigger = trigger)
    )

    fun withScript(obj: GameObject, scriptId: String): GameObject {
        val existing = obj.component<ScriptComponent>()
        return if (existing == null) obj.copy(components = obj.components + ScriptComponent(scriptIds = listOf(scriptId)))
        else obj.replaceComponent(existing, existing.copy(scriptIds = existing.scriptIds + scriptId))
    }

    // ------------------------------------------------------------- 2D camera

    fun camera2d(
        name: String = "Main Camera",
        x: Float = 0f,
        y: Float = 0f,
        orthoSize: Float = 300f,
        followTargetId: String? = null,
        backgroundColor: Rgba = Rgba(0.07f, 0.08f, 0.12f, 1f)
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 10f),
        components = listOf(
            Camera2D(orthoSize = orthoSize, followTargetId = followTargetId, backgroundColor = backgroundColor)
        )
    )

    fun parallax(
        name: String,
        factor: Float,
        color: Rgba,
        tileWidth: Float = 1024f,
        assetId: String? = null,
        sortingOrder: Int = -10
    ): GameObject = GameObject(
        name = name,
        position = Vec3(0f, 0f, 5f + sortingOrder),
        components = listOf(
            ParallaxLayer(assetId = assetId, factor = factor, color = color, tileWidth = tileWidth)
        )
    )

    fun tilemap(
        name: String = "Tilemap",
        x: Float = 0f,
        y: Float = 0f,
        tileWidth: Int = 32,
        tileHeight: Int = 32,
        layerName: String = "Ground",
        cells: Map<String, Int> = emptyMap()
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 1f),
        components = listOf(
            TilemapRenderer(
                tileWidth = tileWidth, tileHeight = tileHeight,
                layers = listOf(TileLayer(layerName, true, cells))
            )
        )
    )

    fun particles2d(
        name: String,
        x: Float,
        y: Float,
        color: Rgba = Rgba(1f, 0.8f, 0.3f, 1f),
        mode: String = "stream",
        rate: Float = 40f
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, -1f),
        components = listOf(ParticleEmitter2D(startColor = color, mode = mode, rate = rate))
    )

    // ------------------------------------------------------------------ 3D

    fun mesh3d(
        name: String,
        mesh: PrimitiveMesh = PrimitiveMesh.Cube,
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        scale: Vec3 = Vec3.One,
        materialId: String? = null,
        parent: String? = null,
        tag: String = ""
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, z),
        scale = scale,
        parentId = parent,
        tag = tag,
        components = listOf(MeshRenderer(mesh = mesh, materialId = materialId))
    )

    /**
     * Adds a 3D collider. Without `dynamic` the object is static level geometry;
     * with `dynamic` it becomes a simulated rigid body.
     */
    fun withCollider3d(
        obj: GameObject,
        size: Vec3 = Vec3.One,
        shape: String = "box",
        radius: Float = 0.5f,
        height: Float = 2f,
        trigger: Boolean = false,
        isStatic: Boolean = true,
        dynamic: Boolean = false,
        useGravity: Boolean = true
    ): GameObject {
        val comps = obj.components.toMutableList()
        comps.add(Collider3D(shape = shape, size = size, radius = radius, height = height,
            isTrigger = trigger, isStatic = if (dynamic) false else isStatic))
        if (comps.none { it is Rigidbody3D }) {
            comps.add(
                Rigidbody3D(
                    bodyType = if (dynamic) BodyType.Dynamic else BodyType.Static,
                    useGravity = useGravity
                )
            )
        }
        return obj.copy(components = comps)
    }

    fun withCharacter3d(
        obj: GameObject,
        mode: String = "thirdPerson",
        walkSpeed: Float = 4.5f,
        jumpVelocity: Float = 6f
    ): GameObject = obj.copy(
        components = obj.components + CharacterController3D(
            mode = mode, walkSpeed = walkSpeed, jumpVelocity = jumpVelocity
        ) + Collider3D(shape = "capsule", size = Vec3(1f, 2f, 1f), radius = 0.45f, height = 1.8f)
    )

    fun camera3d(
        name: String = "Main Camera",
        x: Float = 6f,
        y: Float = 4f,
        z: Float = 8f,
        lookAt: Vec3 = Vec3.Zero,
        fov: Float = 60f,
        followTargetId: String? = null,
        followDistance: Float = 6f,
        followHeight: Float = 3f
    ): GameObject {
        val dir = (lookAt - Vec3(x, y, z)).normalized()
        val yaw = Math.toDegrees(kotlin.math.atan2(-dir.x.toDouble(), -dir.z.toDouble())).toFloat()
        val pitch = Math.toDegrees(kotlin.math.asin(dir.y.toDouble())).toFloat()
        return GameObject(
            name = name,
            position = Vec3(x, y, z),
            rotation = Vec3(pitch, yaw, 0f),
            components = listOf(
                Camera3D(
                    fieldOfView = fov,
                    followTargetId = followTargetId,
                    followDistance = followDistance,
                    followHeight = followHeight
                )
            )
        )
    }

    fun light3d(
        name: String = "Sun",
        type: String = "directional",
        x: Float = 0f,
        y: Float = 8f,
        z: Float = 0f,
        rotation: Vec3 = Vec3(-45f, 35f, 0f),
        color: Rgba = Rgba(1f, 0.96f, 0.90f, 1f),
        intensity: Float = 1.2f,
        range: Float = 14f,
        castShadows: Boolean = true
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, z),
        rotation = rotation,
        components = listOf(Light(type = type, color = color, intensity = intensity, range = range,
            castShadows = castShadows))
    )

    fun skybox(
        top: Rgba = Rgba(0.12f, 0.16f, 0.32f, 1f),
        bottom: Rgba = Rgba(0.42f, 0.38f, 0.50f, 1f)
    ): GameObject = GameObject(
        name = "Skybox",
        components = listOf(Skybox(topColor = top, bottomColor = bottom))
    )

    fun terrain(
        name: String = "Terrain",
        size: Float = 40f,
        resolution: Int = 33,
        maxHeight: Float = 5f,
        seed: Int = 7,
        theme: String = "grass"
    ): GameObject {
        val heights = generateHeights(resolution, seed, maxHeight)
        return GameObject(
            name = name,
            components = listOf(
                Terrain(resolution = resolution, size = size, maxHeight = maxHeight,
                    heights = heights, theme = theme),
                MeshRenderer(mesh = PrimitiveMesh.Terrain)
            )
        )
    }

    /** Deterministic smooth noise (2 octaves of value noise). */
    fun generateHeights(resolution: Int, seed: Int, maxHeight: Float): List<Float> {
        val rnd = kotlin.random.Random(seed)
        val grid = Array(17) { Array(17) { rnd.nextFloat() } }
        val out = ArrayList<Float>(resolution * resolution)
        for (j in 0 until resolution) {
            for (i in 0 until resolution) {
                val u = i.toFloat() / (resolution - 1) * 16f
                val v = j.toFloat() / (resolution - 1) * 16f
                val i0 = u.toInt().coerceIn(0, 15)
                val j0 = v.toInt().coerceIn(0, 15)
                val fu = u - i0
                val fv = v - j0
                val a = grid[i0][j0]
                val b = grid[i0 + 1][j0]
                val c = grid[i0][j0 + 1]
                val d = grid[i0 + 1][j0 + 1]
                val su = fu * fu * (3 - 2 * fu)
                val sv = fv * fv * (3 - 2 * fv)
                val h1 = (a * (1 - su) + b * su) * (1 - sv) + (c * (1 - su) + d * su) * sv
                // Second octave for detail
                val i1 = ((i * 3) % 17)
                val j1 = ((j * 3) % 17)
                val detail = grid[i1][j1] * 0.25f
                out.add(((h1 * 0.85f + detail) * 0.9f).coerceIn(0f, 1f))
            }
        }
        return out
    }

    fun particles3d(
        name: String,
        x: Float,
        y: Float,
        z: Float,
        color: Rgba = Rgba(0.4f, 0.9f, 1f, 1f),
        mode: String = "stream",
        rate: Float = 18f
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, z),
        components = listOf(ParticleEmitter3D(startColor = color, mode = mode, rate = rate))
    )

    fun audio(
        name: String,
        assetId: String?,
        x: Float = 0f,
        y: Float = 0f,
        z: Float = 0f,
        volume: Float = 0.8f,
        loop: Boolean = false,
        playOnAwake: Boolean = false,
        bus: String = "sfx"
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, z),
        components = listOf(
            AudioSource(assetId = assetId, volume = volume, loop = loop,
                playOnAwake = playOnAwake, bus = bus)
        )
    )

    // ------------------------------------------------------------------- UI

    fun uiCanvas(width: Float = 1280f, height: Float = 720f): GameObject = GameObject(
        name = "Canvas",
        components = listOf(UiCanvas(referenceWidth = width, referenceHeight = height))
    )

    fun uiText(
        name: String,
        text: String,
        x: Float,
        y: Float,
        size: Float = 32f,
        color: Rgba = Rgba.White,
        parent: String? = null
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 0f),
        parentId = parent,
        components = listOf(UiText(text = text, fontSize = size, color = color))
    )

    fun uiButton(
        name: String,
        label: String,
        x: Float,
        y: Float,
        action: String = "none",
        sceneId: String? = null,
        parent: String? = null
    ): GameObject = GameObject(
        name = name,
        position = Vec3(x, y, 0f),
        parentId = parent,
        components = listOf(UiButton(label = label, action = action, sceneId = sceneId))
    )

    fun joystick(anchor: String = "bottomLeft", radius: Float = 130f): GameObject = GameObject(
        name = "Joystick",
        components = listOf(UiJoystick(anchor = anchor, radius = radius))
    )

    fun touchButton(label: String, action: String, anchor: String = "bottomRight", radius: Float = 60f): GameObject =
        GameObject(
            name = "Button $label",
            components = listOf(UiTouchButton(label = label, action = action, anchor = anchor, radius = radius))
        )

    // --------------------------------------------------------------- presets

    /** Default object created by the "Add Object" toolbar in the 2D editor. */
    fun default2D(index: Int): GameObject = sprite(
        name = "Sprite ${index + 1}",
        x = 0f,
        y = 0f,
        width = 64f,
        height = 64f,
        color = Rgba(0.42f, 0.39f, 1f, 1f)
    )

    /** Default object created by the "Add Object" toolbar in the 3D editor. */
    fun default3D(kind: PrimitiveMesh, index: Int, materialId: String?): GameObject = mesh3d(
        name = kind.name + " " + (index + 1),
        mesh = kind,
        y = if (kind == PrimitiveMesh.Plane) 0f else 0.5f,
        scale = if (kind == PrimitiveMesh.Plane) Vec3(10f, 1f, 10f) else Vec3.One,
        materialId = materialId
    )
}
