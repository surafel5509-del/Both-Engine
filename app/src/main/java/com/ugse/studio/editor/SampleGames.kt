package com.ugse.studio.editor

import com.ugse.studio.model.AnimationClip
import com.ugse.studio.model.GraphEdge
import com.ugse.studio.model.GraphNode
import com.ugse.studio.model.GraphVariable
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Material
import com.ugse.studio.model.Objects
import com.ugse.studio.model.PostProcessing
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.model.ProjectSettings
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Scene
import com.ugse.studio.model.ScriptFile
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.model.VisualGraph

/**
 * The six shipped sample games. Each is a complete, playable project: real
 * objects, real scripts, real UI. They are ordinary projects after import - the
 * user can edit every value.
 */
object SampleGames {

    private fun project(
        name: String,
        kind: String,
        scenes: List<Scene>,
        scripts: List<ScriptFile>,
        graphs: List<VisualGraph> = emptyList(),
        clips: List<AnimationClip> = emptyList(),
        settings: ProjectSettings = ProjectSettings(),
        materials: List<Material> = defaultMaterials()
    ) = Project(
        name = name,
        kind = kind,
        scenes = scenes,
        startSceneId = scenes.first().id,
        scripts = scripts,
        graphs = graphs,
        clips = clips,
        settings = settings,
        materials = materials
    )

    private fun defaultMaterials() = listOf(
        Material(id = "material-default", name = "Default"),
        Material(id = "material-player", name = "Player", baseColor = Rgba(0.42f, 0.39f, 1f, 1f), roughness = 0.3f),
        Material(id = "material-ground", name = "Ground", baseColor = Rgba(0.34f, 0.6f, 0.36f, 1f), roughness = 0.95f),
        Material(id = "material-metal", name = "Metal", baseColor = Rgba(0.65f, 0.68f, 0.74f, 1f), metallic = 0.8f, roughness = 0.22f),
        Material(id = "material-glow", name = "Crystal", baseColor = Rgba(0.2f, 0.8f, 1f, 1f), emissive = Rgba(0.1f, 0.8f, 1f, 1f), emissiveStrength = 2f),
        Material(id = "material-enemy", name = "Enemy", baseColor = Rgba(0.85f, 0.25f, 0.3f, 1f), roughness = 0.5f),
        Material(id = "material-car", name = "Car Body", baseColor = Rgba(0.9f, 0.2f, 0.25f, 1f), metallic = 0.5f, roughness = 0.25f)
    )

    private fun attach(objs: List<GameObject>, name: String, scriptId: String): List<GameObject> =
        objs.map { if (it.name == name) Objects.withScript(it, scriptId) else it }

    // =========================================================================
    // 1. 2D platformer
    // =========================================================================

    fun platformer(projectName: String = "2D Platformer"): Project {
        val playerScript = Templates.script("PlatformerPlayer", """
            // Platformer: collect coins, avoid the pit, reach the flag.
            var score = 0
            var coinsTotal = 0
            var startX = 120
            var startY = 300

            fun onStart() {
                coinsTotal = findAll("Coin").length
                setText("Score", "Coins 0/" + coinsTotal)
                setState("won", 0)
            }

            fun onUpdate(dt) {
                var coins = findAll("Coin")
                for (c in coins) {
                    if (distance(self.position, c.position) < 44) {
                        score = score + 1
                        setText("Score", "Coins " + score + "/" + coinsTotal)
                        playSound("coin", 0.9)
                        particles(c)
                        destroy(c)
                        if (score >= coinsTotal) {
                            setState("won", 1)
                            setText("Message", "You collected every coin!")
                        }
                    }
                }
                var flag = find("Flag")
                if (flag != null && distance(self.position, flag.position) < 60) {
                    setText("Message", "Level complete! Score " + score)
                    playSound("win")
                }
                if (self.y > 1200) {
                    setPosition(startX, startY)
                    setVelocity(0, 0)
                    setText("Message", "Watch the pit!")
                }
            }
        """.trimIndent())

        val coinScript = Templates.script("CoinSpin", """
            fun onUpdate(dt) {
                self.rotation = [self.rotation[0] + 120 * dt, self.rotation[1], self.rotation[2]]
            }
        """.trimIndent())

        val objects = ArrayList<GameObject>()
        objects.add(Objects.parallax("Sky Band", 0.12f, Rgba(0.10f, 0.15f, 0.30f, 1f)))
        objects.add(Objects.parallax("Hills Far", 0.38f, Rgba(0.14f, 0.24f, 0.34f, 1f)))
        objects.add(Objects.parallax("Hills Near", 0.62f, Rgba(0.18f, 0.32f, 0.36f, 1f)))

        // Level geometry: ground with a gap, plus platforms.
        val cells = LinkedHashMap<String, Int>()
        for (x in 0 until 60) {
            if (x in 26..30) continue // the pit
            cells["$x,14"] = 1
            cells["$x,15"] = 2
            if (x in 0 until 60) cells["$x,16"] = 2
        }
        for (x in 6..10) cells["$x,11"] = 3
        for (x in 14..18) cells["$x,9"] = 3
        for (x in 21..25) cells["$x,11"] = 3
        for (x in 33..37) cells["$x,10"] = 3
        for (x in 42..48) cells["$x,8"] = 3
        // Blocks to hop on over the pit
        cells["27,12"] = 4
        cells["29,12"] = 4
        val tilemap = Objects.tilemap(cells = cells)

        val player = Objects.withCharacter(
            Objects.withBody(
                Objects.sprite("Player", 120f, 300f, 40f, 56f, Rgba(0.42f, 0.39f, 1f, 1f), tag = "Player"),
                width = 40f, height = 44f
            ),
            moveSpeed = 300f, jumpVelocity = 620f, canDoubleJump = true
        )
        objects.add(Objects.withScript(player, playerScript.id))

        // Coins on platforms
        val coinPositions = listOf(
            6 to 10, 8 to 10, 10 to 10,
            14 to 8, 16 to 8, 18 to 8,
            21 to 10, 23 to 10, 25 to 10,
            33 to 9, 35 to 9, 37 to 9,
            42 to 7, 45 to 7, 48 to 7
        )
        for ((i, pos) in coinPositions.withIndex()) {
            val coin = Objects.particles2d("CoinGlow $i", pos.first * 32f + 16f, pos.second * 32f + 16f,
                Rgba(1f, 0.9f, 0.3f, 1f), mode = "burst", rate = 0f)
            val body = Objects.withBody(
                Objects.sprite("Coin", pos.first * 32f + 16f, pos.second * 32f + 16f,
                    20f, 20f, Rgba(1f, 0.85f, 0.2f, 1f), parent = null, tag = "Coin"),
                shape = com.ugse.studio.model.ColliderShape2D.Circle,
                radius = 10f, dynamic = false, trigger = true
            )
            objects.add(Objects.withScript(body, coinScript.id))
            objects.add(coin)
        }

        // Goal flag (plain sprite; the player script checks the distance to it).
        objects.add(
            Objects.sprite("Flag", 55 * 32f, 14 * 32f - 45f, 24f, 90f, Rgba(0.2f, 0.9f, 0.5f, 1f), tag = "Goal")
        )

        objects.add(Objects.camera2d(x = 400f, y = 220f, orthoSize = 300f))
        objects.add(Objects.joystick())
        objects.add(Objects.touchButton("A", "jump"))
        objects.add(Objects.uiText("Score", "Coins 0/15", 40f, 36f, 34f))
        objects.add(Objects.uiText("Message", "", 40f, 82f, 26f, Rgba(0.0f, 0.85f, 1f, 1f)))

        val scene = Scene(name = "Level 1", dimension = "2d", objects = objects,
            gravity2d = Vec2(0f, 1500f))

        // A simple animated sprite clip for the player to demonstrate the studio.
        val idle = Templates.spriteClip("PlayerIdle", null, 40, 56, 4)

        return project(
            name = projectName,
            kind = ProjectKind.TWO_D,
            scenes = listOf(scene),
            scripts = listOf(playerScript, coinScript),
            clips = listOf(idle),
            settings = ProjectSettings(
                packageName = "com.ugse.game.platformer",
                gravity2d = Vec2(0f, 1500f),
                orientation = "landscape"
            )
        )
    }

    // =========================================================================
    // 2. 2D racing
    // =========================================================================

    fun racer(projectName: String = "2D Racing"): Project {
        val carScript = Templates.script("CarController", """
            // Endless lane racer. Drag left/right to steer, speed ramps up.
            var lane = 1
            var speed = 260
            var distance = 0
            var best = 0

            fun onStart() {
                setText("Hud", "0 m")
                setState("distance", 0)
            }

            fun onUpdate(dt) {
                var a = axis()
                self.x = self.x + a * 520 * dt
                if (self.x < -260) self.x = -260
                if (self.x > 260) self.x = 260

                speed = 260 + min(distance / 12, 700)
                distance = distance + speed * dt
                setState("distance", distance)
                setText("Hud", round(distance) + " m")

                // Obstacles move toward the camera; recycle past the bottom.
                // Obstacles stream toward the player from the top of the screen
                // (authoring space is y-down, so they start at negative y).
                var obstacles = findTag("Obstacle")
                for (o in obstacles) {
                    o.y = o.y + speed * dt
                    if (o.y > 640) {
                        o.y = -600 - randomInt(0, 500)
                        o.x = -240 + randomInt(0, 4) * 120
                    }
                    if (distance(self.position, o.position) < 66) {
                        setText("Hud", "Crash at " + round(distance) + " m")
                        setPosition(0, 420)
                        distance = 0
                        for (q in obstacles) {
                            q.y = -600 - randomInt(0, 700)
                            q.x = -240 + randomInt(0, 4) * 120
                        }
                        haptic(120)
                    }
                }
            }
        """.trimIndent())

        val objects = ArrayList<GameObject>()
        objects.add(Objects.parallax("Sky", 0.1f, Rgba(0.08f, 0.10f, 0.22f, 1f)))
        objects.add(Objects.parallax("City Far", 0.3f, Rgba(0.13f, 0.16f, 0.30f, 1f)))
        objects.add(Objects.parallax("City Near", 0.55f, Rgba(0.18f, 0.20f, 0.36f, 1f)))

        // Road
        val roadCells = LinkedHashMap<String, Int>()
        for (y in -4 until 20) {
            roadCells["0,$y"] = 5
            roadCells["1,$y"] = 6
            roadCells["2,$y"] = 6
            roadCells["3,$y"] = 5
        }
        val road = Objects.tilemap("Road", x = -96f, y = -128f, tileWidth = 96, tileHeight = 96, cells = roadCells)
        objects.add(road)

        val car = Objects.withBody(
            Objects.sprite("Car", 0f, 400f, 76f, 130f, Rgba(0.9f, 0.2f, 0.25f, 1f), tag = "Player"),
            width = 60f, height = 110f, dynamic = false
        )
        objects.add(Objects.withScript(car, carScript.id))

        for (i in 0 until 5) {
            objects.add(
                Objects.sprite("Obstacle $i", -240f + (i % 5) * 120f, -640f - i * 260f,
                    70f, 110f, Rgba(0.25f, 0.28f, 0.35f, 1f), tag = "Obstacle")
            )
        }

        objects.add(Objects.particles2d("Exhaust", 0f, 470f, Rgba(0.5f, 0.7f, 1f, 1f), mode = "stream", rate = 26f))
        objects.add(Objects.touchButton("BRAKE", "brake"))
        objects.add(Objects.camera2d(x = 0f, y = 200f, orthoSize = 340f))
        objects.add(Objects.joystick())
        objects.add(Objects.uiText("Hud", "0 m", 40f, 36f, 40f))

        val scene = Scene(name = "Race", dimension = "2d", objects = objects)
        return project(
            name = projectName,
            kind = ProjectKind.TWO_D,
            scenes = listOf(scene),
            scripts = listOf(carScript),
            settings = ProjectSettings(packageName = "com.ugse.game.racer", orientation = "landscape")
        )
    }

    // =========================================================================
    // 3. 2D shooter
    // =========================================================================

    fun shooter(projectName: String = "2D Shooter"): Project {
        val shipScript = Templates.script("ShipController", """
            // Space shooter: joystick moves, fire button shoots.
            var fireCooldown = 0
            var score = 0
            var lives = 3

            fun onStart() {
                setText("Score", "Score 0")
                setText("Lives", "Lives 3")
            }

            fun onUpdate(dt) {
                self.x = self.x + axis() * 320 * dt
                self.y = self.y + axis("vertical") * 240 * dt
                if (self.x < -380) self.x = -380
                if (self.x > 380) self.x = 380
                if (self.y < -200) self.y = -200
                if (self.y > 280) self.y = 280

                fireCooldown = fireCooldown - dt
                if (buttonHeld("fire") && fireCooldown <= 0) {
                    fireCooldown = 0.18
                    spawn("PlayerBullet", self.x, self.y - 40)
                    playSound("shoot", 0.6)
                    haptic(12)
                }

                // Score enemy kills reported by bullets.
                var killed = getState("kills")
                if (killed > 0) {
                    score = score + killed * 25
                    setState("kills", 0)
                    setText("Score", "Score " + score)
                }
            }
        """.trimIndent())

        val bulletScript = Templates.script("PlayerBullet", """
            var alive = 1

            fun onStart() {
                setVelocity(0, -900)
            }

            fun onUpdate(dt) {
                if (self.y < -420) { destroy(self) }
                var enemies = findTag("Enemy")
                for (e in enemies) {
                    if (distance(self.position, e.position) < 44) {
                        var ship = find("Ship")
                        if (ship != null) ship.setState("kills", ship.getState("kills") + 1)
                        particles(e)
                        playSound("explode", 0.7)
                        destroy(e)
                        destroy(self)
                        return
                    }
                }
            }
        """.trimIndent())

        val enemyScript = Templates.script("EnemyDrift", """
            fun onStart() {
                if (random(0, 1) > 0.5) setState("dir", 1) else setState("dir", -1)
            }

            fun onUpdate(dt) {
                self.y = self.y + 120 * dt
                var dir = getState("dir")
                if (self.x < -420) dir = 1
                if (self.x > 420) dir = -1
                setState("dir", dir)
                self.x = self.x + dir * 90 * dt
                if (self.y > 460) {
                    self.y = -460
                    self.x = random(-380, 380)
                }
            }
        """.trimIndent())

        val objects = ArrayList<GameObject>()
        objects.add(Objects.parallax("Starfield", 0.05f, Rgba(0.04f, 0.05f, 0.12f, 1f)))
        for (i in 0 until 26) {
            objects.add(
                Objects.sprite("Star $i", ((i * 97) % 900) - 450f, ((i * 173) % 900) - 450f,
                    3f, 3f, Rgba(1f, 1f, 1f, 0.7f + (i % 3) * 0.1f), sortingOrder = -5)
            )
        }

        val ship = Objects.withBody(
            Objects.sprite("Ship", 0f, 140f, 64f, 72f, Rgba(0.3f, 0.85f, 1f, 1f), tag = "Player"),
            width = 54f, height = 54f
        )
        objects.add(Objects.withScript(ship, shipScript.id))

        objects.add(
            Objects.withBody(
                Objects.sprite("PlayerBullet", 0f, 100f, 8f, 22f, Rgba(0.9f, 1f, 0.4f, 1f), tag = "Bullet"),
                width = 8f, height = 22f, dynamic = true, gravityScale = 0f
            ).let { bullet ->
                bullet.copy(visible = false)
            }
        )

        for (i in 0 until 5) {
            val enemy = Objects.withBody(
                Objects.sprite("Enemy $i", -400f + i * 200f, -300f - (i % 3) * 120f,
                    56f, 56f, Rgba(0.9f, 0.3f, 0.4f, 1f), tag = "Enemy"),
                width = 48f, height = 48f, dynamic = false, trigger = true
            )
            objects.add(Objects.withScript(enemy, enemyScript.id))
        }

        objects.add(Objects.camera2d(x = 0f, y = 0f, orthoSize = 340f))
        objects.add(Objects.joystick())
        objects.add(Objects.touchButton("FIRE", "fire", radius = 70f))
        objects.add(Objects.uiText("Score", "Score 0", 40f, 36f, 34f))
        objects.add(Objects.uiText("Lives", "Lives 3", 40f, 86f, 34f))
        objects.add(Objects.particles2d("Thruster", 0f, 180f, Rgba(0.4f, 0.8f, 1f, 1f), mode = "stream", rate = 40f))

        val scene = Scene(name = "Space", dimension = "2d", objects = objects)
        return project(
            name = projectName,
            kind = ProjectKind.TWO_D,
            scenes = listOf(scene),
            scripts = listOf(shipScript, bulletScript, enemyScript),
            settings = ProjectSettings(packageName = "com.ugse.game.shooter", orientation = "landscape")
        )
    }

    // =========================================================================
    // 4. 3D first person
    // =========================================================================

    fun fps(projectName: String = "3D First Person"): Project {
        val controller = Templates.script("FPSController", """
            // The character controller moves the body; this script drives the camera.
            var sensitivity = 2.2
            var bob = 0

            fun onUpdate(dt) {
                bob = bob + dt * 6
                var cam = find("Main Camera")
                if (cam != null) {
                    cam.setPosition(self.x, self.y + 0.7 + sin(bob) * 0.02, self.z)
                    cam.setRotation(self.rotation[0], self.rotation[1])
                }
                if (keyPressed("r")) {
                    setPosition(0, 1, 6)
                    setText("Hud", "Respawned")
                }
            }
        """.trimIndent())

        val objects = ArrayList<GameObject>()
        objects.add(Objects.skybox(Rgba(0.06f, 0.10f, 0.26f, 1f), Rgba(0.5f, 0.42f, 0.55f, 1f)))
        objects.add(Objects.light3d("Sun", "directional", 0f, 14f, 0f, Vec3(-52f, 128f, 0f), Rgba(1f, 0.95f, 0.86f, 1f), 1.35f))
        objects.add(
            Objects.light3d("Torch", "point", 0f, 4f, -8f, Vec3.Zero,
                Rgba(1f, 0.55f, 0.25f, 1f), 3.2f, 14f, false)
        )
        objects.add(
            Objects.withCollider3d(
                Objects.mesh3d("Floor", PrimitiveMesh.Plane, 0f, 0f, 0f, Vec3(30f, 1f, 30f), "material-ground"),
                size = Vec3(30f, 1f, 30f)
            )
        )
        // Pillared arena
        for (i in 0 until 8) {
            val angle = i * 45.0
            val r = 9.0
            val x = (Math.cos(Math.toRadians(angle)) * r).toFloat()
            val z = (Math.sin(Math.toRadians(angle)) * r).toFloat()
            objects.add(
                Objects.withCollider3d(
                    Objects.mesh3d("Pillar $i", PrimitiveMesh.Cube, x, 2f, z, Vec3(1.2f, 4f, 1.2f), "material-metal"),
                    size = Vec3(1.2f, 4f, 1.2f)
                )
            )
        }
        for (i in 0 until 4) {
            objects.add(
                Objects.withCollider3d(
                    Objects.mesh3d("Crate $i", PrimitiveMesh.Cube, -3f + i * 2f, 0.5f, 3f, Vec3.One, "material-metal"),
                    size = Vec3.One, dynamic = true
                )
            )
        }
        objects.add(Objects.particles3d("Dust", 0f, 0.4f, 0f, Rgba(0.7f, 0.8f, 1f, 1f), "stream", 14f))

        val player = Objects.withCharacter3d(
            Objects.mesh3d("Player", PrimitiveMesh.Capsule, 0f, 1f, 6f, Vec3.One, "material-player", tag = "Player"),
            mode = "firstPerson", walkSpeed = 5.5f, jumpVelocity = 6.5f
        )
        objects.add(Objects.withScript(player, controller.id))

        val camera = GameObject(
            name = "Main Camera",
            position = Vec3(0f, 1.7f, 6f),
            components = listOf(com.ugse.studio.model.Camera3D(fieldOfView = 72f, far = 300f))
        )
        objects.add(camera)

        objects.add(Objects.uiText("Hud", "Drag to move - tap to jump", 40f, 36f, 28f))
        objects.add(Objects.uiCanvas())

        val scene = Scene(
            name = "Arena",
            dimension = "3d",
            objects = objects,
            ambientColor = Rgba(0.35f, 0.40f, 0.55f, 1f),
            ambientIntensity = 0.5f,
            postProcessing = PostProcessing(bloom = true, bloomIntensity = 0.45f, fog = true,
                fogColor = Rgba(0.18f, 0.20f, 0.34f, 1f), fogDensity = 0.012f)
        )
        return project(
            name = projectName,
            kind = ProjectKind.THREE_D,
            scenes = listOf(scene),
            scripts = listOf(controller),
            settings = ProjectSettings(packageName = "com.ugse.game.fps", orientation = "landscape")
        )
    }

    // =========================================================================
    // 5. 3D racing
    // =========================================================================

    fun racing3D(projectName: String = "3D Racing"): Project {
        val carScript = Templates.script("RaceCar", """
            // Chase-camera racer. Speed ramps with distance travelled.
            var speed = 0
            var distance = 0
            var maxSpeed = 34

            fun onStart() {
                setText("Hud", "0 m  0 km/h")
            }

            fun onUpdate(dt) {
                var throttle = axis("vertical")
                if (throttle > 0) speed = speed - throttle * 26 * dt
                else speed = speed + 8 * dt
                speed = clamp(speed, -40, maxSpeed)
                setVelocity(0, 0, speed)

                var steer = axis()
                self.rotation = [self.rotation[0], self.rotation[1] + steer * 95 * dt, self.rotation[2]]

                distance = distance + abs(speed) * dt
                setText("Hud", round(distance) + " m   " + round(abs(speed) * 3.6) + " km/h")

                var cam = find("Chase Camera")
                if (cam != null) {
                    cam.setState("target", 1)
                }
            }
        """.trimIndent())

        val objects = ArrayList<GameObject>()
        objects.add(Objects.skybox(Rgba(0.09f, 0.16f, 0.36f, 1f), Rgba(0.75f, 0.62f, 0.48f, 1f)))
        objects.add(Objects.light3d("Sun", "directional", 0f, 20f, 0f, Vec3(-40f, 60f, 0f), Rgba(1f, 0.97f, 0.9f, 1f), 1.4f))
        objects.add(Objects.terrain("Circuit Ground", size = 120f, resolution = 65, maxHeight = 3.2f, seed = 21,
            theme = "grass"))

        // Road strip
        val road = Objects.withCollider3d(
            Objects.mesh3d("Road", PrimitiveMesh.Plane, 0f, 0.02f, 0f, Vec3(10f, 1f, 90f), "material-metal"),
            size = Vec3(10f, 1f, 90f)
        )
        objects.add(road)

        // Track markers every 12 units
        for (i in 0 until 8) {
            for (side in listOf(-1f, 1f)) {
                val z = 40f - i * 12f
                objects.add(
                    Objects.mesh3d("Marker $i ${if (side < 0) "L" else "R"}", PrimitiveMesh.Cylinder,
                        side * 5.6f, 0.4f, z, Vec3(0.35f, 0.8f, 0.35f), "material-glow")
                )
            }
        }

        val car = Objects.withCollider3d(
            Objects.mesh3d("Car", PrimitiveMesh.Cube, 0f, 0.8f, 30f, Vec3(1.8f, 0.9f, 3.6f), "material-car", tag = "Player"),
            size = Vec3(1.8f, 1.8f, 3.6f), dynamic = true, useGravity = false
        )
        objects.add(Objects.withScript(car, carScript.id))

        val camera = Objects.camera3d(
            name = "Chase Camera",
            x = 0f, y = 4.2f, z = 38f,
            lookAt = Vec3(0f, 1f, 30f),
            fov = 65f,
            followTargetId = car.id,
            followDistance = 9f,
            followHeight = 4f
        )
        objects.add(camera)

        objects.add(Objects.uiText("Hud", "0 m  0 km/h", 40f, 36f, 32f))
        objects.add(Objects.joystick())
        objects.add(Objects.uiCanvas())

        val scene = Scene(
            name = "Circuit",
            dimension = "3d",
            objects = objects,
            ambientColor = Rgba(0.4f, 0.45f, 0.6f, 1f),
            ambientIntensity = 0.6f,
            postProcessing = PostProcessing(bloom = true, bloomIntensity = 0.35f,
                fog = true, fogDensity = 0.006f)
        )
        return project(
            name = projectName,
            kind = ProjectKind.THREE_D,
            scenes = listOf(scene),
            scripts = listOf(carScript),
            settings = ProjectSettings(packageName = "com.ugse.game.racing3d", orientation = "landscape")
        )
    }

    // =========================================================================
    // 6. 3D adventure (visual scripting driven)
    // =========================================================================

    fun adventure(projectName: String = "3D Adventure"): Project {
        val explorer = Templates.script("Explorer", """
            // Third-person explorer: counts crystals picked up.
            var crystals = 0
            var total = 0

            fun onStart() {
                total = findAll("Crystal").length
                setText("Hud", "Crystals 0/" + total)
            }

            fun onUpdate(dt) {
                var list = findAll("Crystal")
                for (c in list) {
                    if (distance(self.position, c.position) < 2.6) {
                        crystals = crystals + 1
                        setText("Hud", "Crystals " + crystals + "/" + total)
                        playSound("pickup")
                        particles(c, 40)
                        destroy(c)
                        if (crystals >= total) {
                            setText("Message", "All crystals collected!")
                            playSound("win")
                        }
                    }
                }
            }
        """.trimIndent())

        // A visual graph on the floating gate: rotate once on start, count ticks,
        // and log a message after ~10 seconds of play.
        val gateStart = GraphNode(type = "onStart", x = 60f, y = 80f)
        val gateRotate = GraphNode(type = "rotate", x = 330f, y = 80f,
            values = mapOf("x" to "0", "y" to "30", "z" to "0"))
        val gateUpdate = GraphNode(type = "onUpdate", x = 60f, y = 300f)
        val gateTick = GraphNode(type = "addVar", x = 330f, y = 300f,
            values = mapOf("name" to "ticks", "amount" to "1"))
        val gateLog = GraphNode(type = "log", x = 620f, y = 300f,
            values = mapOf("message" to "Gate is spinning"))
        val gateSpin = GraphNode(type = "rotate", x = 620f, y = 120f,
            values = mapOf("x" to "0", "y" to "2", "z" to "0"))
        val gateGraph = VisualGraph(
            name = "GateSpin",
            nodes = listOf(gateStart, gateRotate, gateUpdate, gateTick, gateLog, gateSpin),
            edges = listOf(
                GraphEdge(fromNode = gateStart.id, fromPort = "then", toNode = gateRotate.id, toPort = "do"),
                GraphEdge(fromNode = gateUpdate.id, fromPort = "then", toNode = gateSpin.id, toPort = "do"),
                GraphEdge(fromNode = gateSpin.id, fromPort = "then", toNode = gateTick.id, toPort = "do"),
                GraphEdge(fromNode = gateTick.id, fromPort = "then", toNode = gateLog.id, toPort = "do")
            ),
            variables = listOf(GraphVariable("ticks", "number", "0"))
        )

        val objects = ArrayList<GameObject>()
        objects.add(Objects.skybox(Rgba(0.2f, 0.16f, 0.42f, 1f), Rgba(0.85f, 0.55f, 0.45f, 1f)))
        objects.add(Objects.light3d("Sunset Sun", "directional", 0f, 18f, 0f, Vec3(-25f, 145f, 0f),
            Rgba(1f, 0.82f, 0.6f, 1f), 1.5f))
        objects.add(Objects.light3d("Crystal Light", "point", 0f, 3f, 0f,
            Vec3.Zero, Rgba(0.4f, 0.7f, 1f, 1f), 4f, 20f, false))
        objects.add(Objects.terrain("Valley", size = 90f, resolution = 65, maxHeight = 8f, seed = 33, theme = "snow"))

        // Floating gate driven by a visual graph.
        val gate = Objects.withScript(
            Objects.mesh3d("Gate", PrimitiveMesh.Torus, 0f, 5f, -18f, Vec3(3f, 3f, 0.6f), "material-glow"),
            gateGraph.id
        )
        objects.add(gate)

        // Crystals scattered on the terrain.
        // Crystals sit at capsule-centre height (~1.4) so the pickup radius
        // triggers when the player walks into them.
        val positions = listOf(
            Vec3(-6f, 1.4f, 4f), Vec3(7f, 1.4f, -2f), Vec3(-11f, 1.4f, -8f),
            Vec3(4f, 1.4f, 12f), Vec3(13f, 1.4f, 6f), Vec3(-3f, 1.4f, -14f)
        )
        for ((i, p) in positions.withIndex()) {
            objects.add(
                Objects.mesh3d("Crystal $i", PrimitiveMesh.Cone, p.x, p.y, p.z,
                    Vec3(0.5f, 1.1f, 0.5f), "material-glow", tag = "Crystal")
            )
        }

        val hero = Objects.withCharacter3d(
            Objects.mesh3d("Explorer", PrimitiveMesh.Capsule, 0f, 1.4f, 10f, Vec3.One, "material-player",
                tag = "Player"),
            mode = "thirdPerson", walkSpeed = 5f, jumpVelocity = 6.5f
        )
        objects.add(Objects.withScript(hero, explorer.id))

        objects.add(
            Objects.camera3d(
                name = "Follow Camera",
                x = 0f, y = 4f, z = 17f,
                lookAt = Vec3(0f, 1.2f, 10f),
                followTargetId = hero.id,
                followDistance = 7f,
                followHeight = 3.4f
            )
        )

        objects.add(Objects.particles3d("Fireflies", 0f, 2f, 0f, Rgba(1f, 0.9f, 0.4f, 1f), "stream", 8f))
        objects.add(Objects.uiText("Hud", "Crystals 0/6", 40f, 36f, 30f))
        objects.add(Objects.uiText("Message", "", 40f, 82f, 26f, Rgba(0.4f, 1f, 0.8f, 1f)))
        objects.add(Objects.joystick())
        objects.add(Objects.uiCanvas())

        val scene = Scene(
            name = "Valley",
            dimension = "3d",
            objects = objects,
            ambientColor = Rgba(0.5f, 0.45f, 0.65f, 1f),
            ambientIntensity = 0.5f,
            postProcessing = PostProcessing(bloom = true, bloomIntensity = 0.7f, vignette = true,
                fog = true, fogColor = Rgba(0.55f, 0.45f, 0.55f, 1f), fogDensity = 0.014f)
        )

        // The graph is stored in `graphs` (not `scripts`) so it opens in the
        // visual scripting editor; the Gate's ScriptComponent references its id.
        return project(
            name = projectName,
            kind = ProjectKind.THREE_D,
            scenes = listOf(scene),
            scripts = listOf(explorer),
            graphs = listOf(gateGraph),
            settings = ProjectSettings(packageName = "com.ugse.game.adventure", orientation = "landscape")
        )
    }
}
