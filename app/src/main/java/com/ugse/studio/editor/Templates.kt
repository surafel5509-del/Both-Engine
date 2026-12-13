package com.ugse.studio.editor

import com.ugse.studio.model.AnimationClip
import com.ugse.studio.model.AssetType
import com.ugse.studio.model.GraphEdge
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.GraphVariable
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Material
import com.ugse.studio.model.NodeCatalog
import com.ugse.studio.model.Objects
import com.ugse.studio.model.PostProcessing
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.model.ProjectSettings
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Scene
import com.ugse.studio.model.ScriptFile
import com.ugse.studio.model.ScriptLanguage
import com.ugse.studio.model.Skybox
import com.ugse.studio.model.TileLayer
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph
import com.ugse.studio.model.GameObject

/**
 * Project templates + the code/graph snippets the editors insert.
 *
 * Templates are real, playable starting points: every one builds objects through
 * the same [Objects] factory the editors use, so users can immediately press Play.
 */
object Templates {

    data class TemplateInfo(
        val id: String,
        val name: String,
        val description: String,
        val kind: String,
        val accent: Long,
        val isSample: Boolean = false,
        val emoji: String = "🎮"
    )

    val all: List<TemplateInfo> = listOf(
        TemplateInfo("empty-2d", "Empty 2D", "A camera and nothing else. Start from zero.", ProjectKind.TWO_D, 0xFF6C63FF, emoji = "⬜"),
        TemplateInfo("empty-3d", "Empty 3D", "Sky, sun and a camera looking at the origin.", ProjectKind.THREE_D, 0xFF00D9FF, emoji = "⬛"),
        TemplateInfo("platformer-starter", "Platformer Starter", "Tile ground, player with controller, camera follow.", ProjectKind.TWO_D, 0xFF2ECC71, emoji = "🏃"),
        TemplateInfo("topdown-starter", "Top-Down Starter", "Joystick movement in four directions.", ProjectKind.TWO_D, 0xFFF39C12, emoji = "🧭"),
        TemplateInfo("3d-sandbox", "3D Sandbox", "Terrain, primitives, sun and third-person camera.", ProjectKind.THREE_D, 0xFF9B59B6, emoji = "🧱"),
        TemplateInfo("fps-starter", "First-Person Starter", "Grounded world with a first-person controller.", ProjectKind.THREE_D, 0xFFE74C3C, emoji = "🎯"),

        // --- sample games (shipped, playable, editable) ---
        TemplateInfo("sample-2d-platformer", "Sample: 2D Platformer", "Run, jump and collect coins across a tiled level.", ProjectKind.TWO_D, 0xFF2ECC71, isSample = true, emoji = "🍄"),
        TemplateInfo("sample-2d-racing", "Sample: 2D Racing", "Endless lane racer with speed ramping and score.", ProjectKind.TWO_D, 0xFFE74C3C, isSample = true, emoji = "🏎️"),
        TemplateInfo("sample-2d-shooter", "Sample: 2D Shooter", "Space shooter: move, fire and destroy enemies.", ProjectKind.TWO_D, 0xFF00D9FF, isSample = true, emoji = "🚀"),
        TemplateInfo("sample-3d-fps", "Sample: 3D First Person", "Walk a pillared arena in first person.", ProjectKind.THREE_D, 0xFF9B59B6, isSample = true, emoji = "🕹️"),
        TemplateInfo("sample-3d-racing", "Sample: 3D Racing", "Chase camera over a terrain circuit.", ProjectKind.THREE_D, 0xFFF39C12, isSample = true, emoji = "🏁"),
        TemplateInfo("sample-3d-adventure", "Sample: 3D Adventure", "Explore terrain, collect glowing crystals.", ProjectKind.THREE_D, 0xFF6C63FF, isSample = true, emoji = "💎")
    )

    val samples: List<TemplateInfo> get() = all.filter { it.isSample }
    val starters: List<TemplateInfo> get() = all.filterNot { it.isSample }

    fun info(id: String): TemplateInfo? = all.firstOrNull { it.id == id }

    // ------------------------------------------------------------- project

    fun createProject(name: String, kind: String, templateId: String): Project {
        val finalName = name.ifBlank { "Untitled Project" }
        return when (templateId) {
            "empty-2d" -> empty2D(finalName)
            "empty-3d" -> empty3D(finalName)
            "platformer-starter" -> platformerStarter(finalName)
            "topdown-starter" -> topDownStarter(finalName)
            "3d-sandbox" -> sandbox3D(finalName)
            "fps-starter" -> fpsStarter(finalName)
            "sample-2d-platformer" -> SampleGames.platformer(finalName)
            "sample-2d-racing" -> SampleGames.racer(finalName)
            "sample-2d-shooter" -> SampleGames.shooter(finalName)
            "sample-3d-fps" -> SampleGames.fps(finalName)
            "sample-3d-racing" -> SampleGames.racing3D(finalName)
            "sample-3d-adventure" -> SampleGames.adventure(finalName)
            else -> if (ProjectKind.is3D(kind)) empty3D(finalName) else empty2D(finalName)
        }
    }

    private fun baseProject(name: String, kind: String, scenes: List<Scene>, settings: ProjectSettings) = Project(
        name = name,
        kind = kind,
        scenes = scenes,
        startSceneId = scenes.first().id,
        settings = settings,
        materials = listOf(
            Material(id = "material-default", name = "Default", baseColor = Rgba(0.78f, 0.78f, 0.84f, 1f)),
            Material(id = "material-player", name = "Player Blue", baseColor = Rgba(0.42f, 0.39f, 1f, 1f), metallic = 0.1f, roughness = 0.35f),
            Material(id = "material-ground", name = "Ground Green", baseColor = Rgba(0.35f, 0.62f, 0.38f, 1f), roughness = 0.9f),
            Material(id = "material-metal", name = "Metal", baseColor = Rgba(0.62f, 0.65f, 0.72f, 1f), metallic = 0.85f, roughness = 0.25f),
            Material(id = "material-glow", name = "Glow Cyan", baseColor = Rgba(0.1f, 0.7f, 0.9f, 1f), emissive = Rgba(0.1f, 0.8f, 1f, 1f), emissiveStrength = 1.6f)
        )
    )

    // ------------------------------------------------------------- templates

    fun empty2D(name: String): Project {
        val camera = Objects.camera2d()
        val scene = Scene(name = "Level 1", dimension = "2d", objects = listOf(camera))
        return baseProject(name, ProjectKind.TWO_D, listOf(scene), ProjectSettings(
            packageName = "com.ugse.game." + name.toPackageSegment(),
            gravity2d = com.ugse.studio.model.Vec2(0f, 980f)
        ))
    }

    fun empty3D(name: String): Project {
        val scene = Scene(
            name = "Level 1",
            dimension = "3d",
            objects = listOf(
                Objects.skybox(),
                Objects.light3d(),
                Objects.camera3d(lookAt = Vec3(0f, 0.5f, 0f))
            )
        )
        return baseProject(name, ProjectKind.THREE_D, listOf(scene), ProjectSettings(
            packageName = "com.ugse.game." + name.toPackageSegment()
        ))
    }

    fun platformerStarter(name: String): Project {
        val player = Objects.withCharacter(
            Objects.withBody(
                Objects.sprite("Player", 120f, 320f, 40f, 56f, Rgba(0.42f, 0.39f, 1f, 1f), tag = "Player"),
                width = 40f, height = 56f
            ),
            moveSpeed = 280f, jumpVelocity = 560f, canDoubleJump = true
        )
        val groundCells = HashMap<String, Int>()
        for (x in 0 until 40) { groundCells["$x,14"] = 1; groundCells["$x,15"] = 2 }
        for (x in 8..12) groundCells["$x,10"] = 3
        for (x in 18..22) groundCells["$x,8"] = 3
        val level = Objects.tilemap(cells = groundCells)
        val camera = Objects.camera2d(x = 200f, y = 200f, orthoSize = 320f)
        val scene = Scene(
            name = "Level 1", dimension = "2d",
            objects = listOf(
                Objects.parallax("Sky", 0.15f, Rgba(0.12f, 0.18f, 0.35f, 1f)),
                level, player, camera, Objects.joystick()
            )
        )
        val scripts = listOf(script("PlayerController", PLAYER_CONTROLLER_2D))
        val withScript = scene.copy(objects = scene.objects.map {
            if (it.name == "Player") Objects.withScript(it, scripts.first().id) else it
        })
        return baseProject(name, ProjectKind.TWO_D, listOf(withScript), ProjectSettings())
            .copy(scripts = scripts)
    }

    fun topDownStarter(name: String): Project {
        val player = Objects.withBody(
            Objects.withBody(
                Objects.sprite("Player", 0f, 0f, 48f, 48f, Rgba(0.3f, 0.8f, 0.5f, 1f), tag = "Player"),
                width = 48f, height = 48f
            ),
            dynamic = true
        )
        val scene = Scene(
            name = "Level 1", dimension = "2d",
            objects = listOf(
                Objects.tilemap(cells = buildGrid(24, 16)),
                player,
                Objects.camera2d(followTargetId = player.id, orthoSize = 300f),
                Objects.joystick()
            )
        )
        val script = script("TopDownMove", TOPDOWN_MOVE)
        val withScript = scene.copy(objects = scene.objects.map {
            if (it.name == "Player") Objects.withScript(it, script.id) else it
        })
        return baseProject(name, ProjectKind.TWO_D, listOf(withScript), ProjectSettings())
            .copy(scripts = listOf(script))
    }

    fun sandbox3D(name: String): Project {
        val scene = Scene(
            name = "Level 1",
            dimension = "3d",
            objects = listOf(
                Objects.skybox(Rgba(0.10f, 0.14f, 0.30f, 1f), Rgba(0.45f, 0.40f, 0.52f, 1f)),
                Objects.light3d(),
                Objects.light3d("Fill Light", "point", 4f, 6f, 3f, Vec3.Zero, Rgba(0.4f, 0.7f, 1f, 1f), 2.4f, 16f, false),
                Objects.terrain(),
                Objects.withCollider3d(
                    Objects.mesh3d("Crate", PrimitiveMesh.Cube, 0f, 0.5f, 0f, materialId = "material-metal"),
                    size = Vec3.One, dynamic = true
                ),
                Objects.mesh3d("Sphere", PrimitiveMesh.Sphere, 2.5f, 0.5f, 0f, materialId = "material-player"),
                Objects.mesh3d("Cylinder", PrimitiveMesh.Cylinder, -2.5f, 0.5f, 0f),
                Objects.mesh3d("Torus", PrimitiveMesh.Torus, 0f, 0.8f, 2.5f, materialId = "material-glow"),
                Objects.camera3d(x = 7f, y = 5f, z = 9f, lookAt = Vec3(0f, 0.5f, 0f))
            ),
            postProcessing = PostProcessing(bloom = true, bloomIntensity = 0.5f, vignette = true)
        )
        return baseProject(name, ProjectKind.THREE_D, listOf(scene), ProjectSettings())
    }

    fun fpsStarter(name: String): Project {
        val player = Objects.withCharacter3d(
            Objects.mesh3d("Player", PrimitiveMesh.Capsule, 0f, 1f, 6f, materialId = "material-player", tag = "Player"),
            mode = "firstPerson"
        )
        val camera = Objects.camera3d(x = 0f, y = 1.6f, z = 6f, fov = 70f).let { cam ->
            cam.copy(parentId = player.id, position = Vec3(0f, 0.6f, 0f),
                components = listOf(com.ugse.studio.model.Camera3D(fieldOfView = 70f)))
        }
        val objects = mutableListOf(
            Objects.skybox(),
            Objects.light3d(),
            Objects.withCollider3d(
                Objects.mesh3d("Floor", PrimitiveMesh.Plane, 0f, 0f, 0f,
                    scale = Vec3(20f, 1f, 20f), materialId = "material-ground"),
                size = Vec3(20f, 1f, 20f), isStatic = true
            ),
            player, camera
        )
        for (i in 0 until 6) {
            val x = -8f + i * 3f
            objects.add(
                Objects.withCollider3d(
                    Objects.mesh3d("Pillar $i", PrimitiveMesh.Cube, x, 1.5f, -6f,
                        scale = Vec3(1f, 3f, 1f), materialId = "material-metal"),
                    size = Vec3(1f, 3f, 1f), isStatic = true
                )
            )
        }
        val scene = Scene(name = "Arena", dimension = "3d", objects = objects)
        val script = script("FirstPersonController", FIRST_PERSON)
        val withScript = scene.copy(objects = scene.objects.map {
            if (it.name == "Player") Objects.withScript(it, script.id) else it
        })
        return baseProject(name, ProjectKind.THREE_D, listOf(withScript), ProjectSettings())
            .copy(scripts = listOf(script))
    }

    private fun buildGrid(width: Int, height: Int): Map<String, Int> {
        val cells = HashMap<String, Int>()
        for (x in 0 until width) {
            cells["$x,${height - 1}"] = 1
            cells["$x,${height - 2}"] = 2
        }
        for (x in 0 until width) {
            if (x == 0 || x == width - 1) for (y in 0 until height) cells["$x,$y"] = 3
        }
        return cells
    }

    // ---------------------------------------------------------------- scripts

    fun script(name: String, source: String): ScriptFile =
        ScriptFile(name = name, source = source, language = ScriptLanguage.KOTLIN)

    fun scriptTemplate(name: String): String = """
        // $name - UGSE Script
        // Events: onStart(), onUpdate(dt), onCollision(other, tag), onTouch(x, y)
        // Press the API button in the toolbar for the full function list.

        var speed = 120

        fun onStart() {
            print("$name started on", self.name)
        }

        fun onUpdate(dt) {
            // Move horizontally with the on-screen joystick / keyboard.
            self.x = self.x + axis() * speed * dt
        }
    """.trimIndent()

    val PLAYER_CONTROLLER_2D = """
        // Platformer controller: run + jump, coin collection and score.
        var score = 0
        var facing = 1

        fun onStart() {
            print("Player ready")
            setText("Score", "Coins: 0")
        }

        fun onUpdate(dt) {
            var a = axis()
            if (a > 0.1) facing = 1
            if (a < -0.1) facing = -1
            setState("facing", facing)

            // Coin pickup: simple distance check against every coin.
            var coins = findAll("Coin")
            for (coin in coins) {
                if (distance(self.position, coin.position) < 42) {
                    score = score + 10
                    setText("Score", "Coins: " + score)
                    destroy(coin)
                    playSound("coin")
                    particles(self)
                }
            }
            if (self.y > 900) {
                setPosition(120, 320)
                score = 0
                setText("Score", "Coins: 0")
            }
        }
    """.trimIndent()

    val TOPDOWN_MOVE = """
        // Top-down movement: joystick controls both axes.
        var speed = 160

        fun onUpdate(dt) {
            self.x = self.x + axis("horizontal") * speed * dt
            self.y = self.y + axis("vertical") * speed * dt
        }
    """.trimIndent()

    val FIRST_PERSON = """
        // First-person walker: the CharacterController3D handles gravity and jump.
        // This script adds head-bob and an interaction ray for doors.
        var bob = 0

        fun onUpdate(dt) {
            bob = bob + dt
            var hit = raycast(self.x, self.y + 1.6, 0, 0, 5)
            if (hit != null && keyPressed("e")) {
                print("Interacting with", hit.name)
            }
        }
    """.trimIndent()

    // ----------------------------------------------------------------- graphs

    /** A minimal, working graph: On Update -> Move By Input. */
    fun starterGraph(name: String): VisualGraph {
        val start = GraphNode(type = "onStart", x = 80f, y = 120f)
        val message = GraphNode(type = "log", x = 380f, y = 120f,
            values = mapOf("message" to (name + " started")))
        val update = GraphNode(type = "onUpdate", x = 80f, y = 320f)
        val move = GraphNode(type = "moveAxis", x = 380f, y = 320f,
            values = mapOf("axis" to "horizontal", "speed" to "5"))
        return VisualGraph(
            name = name,
            nodes = listOf(start, message, update, move),
            edges = listOf(
                GraphEdge(fromNode = start.id, fromPort = "then", toNode = message.id, toPort = "do"),
                GraphEdge(fromNode = update.id, fromPort = "then", toNode = move.id, toPort = "do")
            ),
            variables = listOf(GraphVariable("score", "number", "0"))
        )
    }

    /** Blank graph with just a Start node. */
    fun blankGraph(name: String): VisualGraph = VisualGraph(
        name = name,
        nodes = listOf(GraphNode(type = "onStart", x = 100f, y = 100f))
    )

    /** Node palette grouped for the graph editor's add-node sheet. */
    fun nodePalette(): Map<String, List<NodeCatalog.NodeDef>> = NodeCatalog.byCategory()

    // --------------------------------------------------------------- clips

    fun spriteClip(name: String, assetId: String?, frameWidth: Int, frameHeight: Int, frameCount: Int): AnimationClip =
        AnimationClip(
            id = Ids.next("clip"),
            name = name,
            kind = "sprite",
            spriteAssetId = assetId,
            frameWidth = frameWidth,
            frameHeight = frameHeight,
            frames = (0 until frameCount).toList()
        )

    fun transformClip(name: String): AnimationClip = AnimationClip(
        id = Ids.next("clip"),
        name = name,
        kind = "transform",
        tracks = listOf(
            com.ugse.studio.model.AnimationTrack(
                path = "position",
                keys = listOf(
                    com.ugse.studio.model.Keyframe(0f, Vec3(0f, 0f, 0f)),
                    com.ugse.studio.model.Keyframe(1f, Vec3(0f, 2f, 0f)),
                    com.ugse.studio.model.Keyframe(2f, Vec3(0f, 0f, 0f))
                )
            )
        )
    )

    fun assetTypeFor(extension: String): String = AssetType.forExtension(extension)
}

internal fun String.toPackageSegment(): String =
    lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "game" }.take(24)
