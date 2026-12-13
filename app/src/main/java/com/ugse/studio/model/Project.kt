package com.ugse.studio.model

/**
 * Everything that makes up a project. The class is immutable-by-convention
 * (data classes + `copy()`); the editor builds new instances and pushes them
 * through [com.ugse.studio.editor.EditorViewModel] so undo/redo is a plain
 * stack of snapshots.
 */
data class Project(
    val id: String = Ids.next("project"),
    val name: String = "Untitled",
    /** [ProjectKind.TWO_D], [ProjectKind.THREE_D] or [ProjectKind.MIXED]. */
    val kind: String = ProjectKind.TWO_D,
    val created: Long = System.currentTimeMillis(),
    val modified: Long = System.currentTimeMillis(),
    val scenes: List<Scene> = listOf(Scene(name = "Scene")),
    val startSceneId: String? = null,
    val assets: List<AssetRef> = emptyList(),
    val scripts: List<ScriptFile> = emptyList(),
    val graphs: List<VisualGraph> = emptyList(),
    val clips: List<AnimationClip> = emptyList(),
    val materials: List<Material> = emptyList(),
    val settings: ProjectSettings = ProjectSettings(),
    /** Free-form studio metadata: template origin, notes, etc. */
    val meta: Map<String, String> = emptyMap(),
    /**
     * Raw JSON of top-level fields this build does not understand. They are
     * written back on save, so opening a project in an older build never
     * destroys data authored by a newer one.
     */
    val unknownFields: Map<String, String> = emptyMap(),
    val formatVersion: Int = FORMAT_VERSION
) {
    val startScene: Scene? get() = scenes.firstOrNull { it.id == startSceneId } ?: scenes.firstOrNull()

    fun scene(id: String): Scene? = scenes.firstOrNull { it.id == id }

    fun asset(id: String?): AssetRef? = assets.firstOrNull { it.id == id }

    fun script(id: String?): ScriptFile? = scripts.firstOrNull { it.id == id }

    fun graph(id: String?): VisualGraph? = graphs.firstOrNull { it.id == id }

    fun clip(id: String?): AnimationClip? = clips.firstOrNull { it.id == id }

    fun material(id: String?): Material? = materials.firstOrNull { it.id == id }

    fun defaultMaterial(): Material = materials.firstOrNull() ?: Material(name = "Default", id = "material-default")

    /** Material referenced by a mesh, falling back to the first/default one. */
    fun materialOrDefault(id: String?): Material = material(id) ?: defaultMaterial()

    fun allObjects(): List<GameObject> = scenes.flatMap { it.rootEntities() }

    fun touch(now: Long = System.currentTimeMillis()): Project =
        copy(modified = now, formatVersion = FORMAT_VERSION)

    companion object {
        /** Bump when the on-disk format changes in a way readers must know about. */
        const val FORMAT_VERSION = 1
        const val FILE_EXTENSION = "ugsproj"
        const val MANIFEST_NAME = "project.json"
    }
}

object ProjectKind {
    const val TWO_D = "2d"
    const val THREE_D = "3d"
    const val MIXED = "mixed"

    fun label(kind: String) = when (kind) {
        THREE_D -> "3D Project"
        MIXED -> "2D + 3D Project"
        else -> "2D Project"
    }

    fun is3D(kind: String) = kind == THREE_D || kind == MIXED
    fun is2D(kind: String) = kind == TWO_D || kind == MIXED
}

data class ProjectSettings(
    val packageName: String = "com.ugse.game.mygame",
    val versionName: String = "1.0",
    val versionCode: Int = 1,
    val orientation: String = "landscape", // landscape | portrait | sensor
    val showFps: Boolean = true,
    val targetFps: Int = 60,
    val gravity2d: Vec2 = Vec2(0f, 980f),
    val gravity3d: Vec3 = Vec3(0f, -20f, 0f),
    val shadowQuality: String = "medium", // off | low | medium | high
    val renderScale: Float = 1f,
    val vsync: Boolean = true,
    val iconAssetId: String? = null,
    val splashColor: Rgba = Rgba(0.06f, 0.07f, 0.09f, 1f),
    val audioMasterVolume: Float = 1f,
    val audioMusicVolume: Float = 0.8f,
    val audioSfxVolume: Float = 1f,
    val debugDraw: Boolean = false
)

// ---------------------------------------------------------------------------
// Scenes + objects
// ---------------------------------------------------------------------------

data class Scene(
    val id: String = Ids.next("scene"),
    val name: String = "Scene",
    val objects: List<GameObject> = emptyList(),
    /** "2d" or "3d" - scenes can be mixed inside one project. */
    val dimension: String = "2d",
    val gravity2d: Vec2? = null,
    val ambientColor: Rgba = Rgba(0.45f, 0.47f, 0.55f, 1f),
    val ambientIntensity: Float = 0.55f,
    val postProcessing: PostProcessing = PostProcessing()
) {
    /** Objects in tree order, so parents always precede their children. */
    fun rootEntities(): List<GameObject> {
        val byParent = objects.groupBy { it.parentId }
        val out = ArrayList<GameObject>(objects.size)
        val visited = HashSet<String>()
        fun walk(parentId: String?) {
            for (obj in byParent[parentId] ?: emptyList()) {
                if (!visited.add(obj.id)) continue
                out.add(obj)
                walk(obj.id)
            }
        }
        walk(null)
        // Orphans (parent deleted / corrupted file) are still reachable.
        for (obj in objects) if (visited.add(obj.id)) out.add(obj)
        return out
    }

    fun objectById(id: String?): GameObject? = id?.let { oid -> objects.firstOrNull { it.id == oid } }

    fun childrenOf(id: String): List<GameObject> = objects.filter { it.parentId == id }

    /** Depth-first list of [id] and all descendants - used for delete/duplicate. */
    fun subtreeOf(id: String): List<GameObject> {
        val out = mutableListOf<GameObject>()
        fun walk(oid: String) {
            val o = objectById(oid) ?: return
            out.add(o)
            for (c in childrenOf(oid)) walk(c.id)
        }
        walk(id)
        return out
    }

    fun findByName(name: String): GameObject? = objects.firstOrNull { it.name == name }

    fun withObject(obj: GameObject): Scene {
        val idx = objects.indexOfFirst { it.id == obj.id }
        return if (idx >= 0) copy(objects = objects.toMutableList().also { it[idx] = obj })
        else copy(objects = objects + obj)
    }

    fun withoutObject(id: String): Scene {
        val doomed = subtreeOf(id).map { it.id }.toSet()
        return copy(objects = objects.filterNot { it.id in doomed })
    }
}

data class GameObject(
    val id: String = Ids.next("obj"),
    val name: String = "Object",
    val parentId: String? = null,
    val position: Vec3 = Vec3.Zero,
    val rotation: Vec3 = Vec3.Zero,
    val scale: Vec3 = Vec3.One,
    val visible: Boolean = true,
    val active: Boolean = true,
    val layer: String = "Default",
    val tag: String = "",
    val components: List<Component> = emptyList(),
    val properties: Map<String, String> = emptyMap(),
    /** Stable insertion order for the hierarchy panel. */
    val order: Int = 0,
    val locked: Boolean = false
) {
    val position2d: Vec2 get() = position.xy
    val rotationZ: Float get() = rotation.z

    inline fun <reified T : Component> component(): T? = components.firstOrNull { it is T } as? T
    inline fun <reified T : Component> componentsOf(): List<T> = components.filterIsInstance<T>()

    fun hasComponent(typeName: String): Boolean =
        components.any { com.ugse.studio.model.ComponentCodec.typeOf(it) == typeName }

    fun addComponent(c: Component): GameObject = copy(components = components + c)
    fun removeComponent(c: Component): GameObject = copy(components = components - c)

    fun replaceComponent(old: Component, new: Component): GameObject =
        copy(components = components.map { if (it === old) new else it })

    fun property(key: String, def: String = ""): String = properties[key] ?: def
    fun withProperty(key: String, value: String): GameObject =
        copy(properties = properties + (key to value))

    fun childOf(scene: Scene): List<GameObject> = scene.objects.filter { it.parentId == id }

    /** World-space position accumulated through the parent chain. */
    fun worldPosition(scene: Scene): Vec3 {
        var p = position
        var cur = parentId?.let { scene.objectById(it) }
        var guard = 0
        while (cur != null && guard++ < 64) {
            p = cur.position + p
            cur = cur.parentId?.let { scene.objectById(it) }
        }
        return p
    }

    fun worldScale(scene: Scene): Vec3 {
        var s = scale
        var cur = parentId?.let { scene.objectById(it) }
        var guard = 0
        while (cur != null && guard++ < 64) {
            s = Vec3(s.x * cur.scale.x, s.y * cur.scale.y, s.z * cur.scale.z)
            cur = cur.parentId?.let { scene.objectById(it) }
        }
        return s
    }

    /** True when this object or any ancestor is inactive/hidden. */
    fun effectivelyActive(scene: Scene): Boolean {
        if (!active) return false
        var cur = parentId?.let { scene.objectById(it) }
        var guard = 0
        while (cur != null && guard++ < 64) {
            if (!cur.active) return false
            cur = cur.parentId?.let { scene.objectById(it) }
        }
        return true
    }

    /** Cycle-safe re-parenting check (an object can never parent its own ancestor). */
    fun canParentTo(newParentId: String?, scene: Scene): Boolean {
        if (newParentId == null) return true
        if (newParentId == id) return false
        var cur = scene.objectById(newParentId)
        var guard = 0
        while (cur != null && guard++ < 64) {
            if (cur.id == id) return false
            cur = cur.parentId?.let { scene.objectById(it) }
        }
        return true
    }
}

data class PostProcessing(
    val bloom: Boolean = false,
    val bloomIntensity: Float = 0.6f,
    val vignette: Boolean = false,
    val vignetteIntensity: Float = 0.35f,
    val colorGrading: Boolean = false,
    val exposure: Float = 1f,
    val saturation: Float = 1f,
    val fog: Boolean = false,
    val fogColor: Rgba = Rgba(0.5f, 0.55f, 0.65f, 1f),
    val fogDensity: Float = 0.02f,
    val ssao: Boolean = false
)
