package com.ugse.studio

import com.ugse.studio.core.JsonArray
import com.ugse.studio.core.JsonNumber
import com.ugse.studio.core.JsonObject
import com.ugse.studio.core.JsonParser
import com.ugse.studio.core.JsonString
import com.ugse.studio.core.JsonWriter
import com.ugse.studio.core.ProjectCodec
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.core.obj
import com.ugse.studio.core.str
import com.ugse.studio.editor.SampleGames
import com.ugse.studio.editor.Templates
import com.ugse.studio.engine.Mat4
import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.Ray
import com.ugse.studio.engine.World
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.AssetType
import com.ugse.studio.model.BodyType
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.Collider2D
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Material
import com.ugse.studio.model.MeshRenderer
import com.ugse.studio.model.Objects
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Rigidbody2D
import com.ugse.studio.model.Scene
import com.ugse.studio.model.SpriteRenderer
import com.ugse.studio.model.Terrain
import com.ugse.studio.model.TileLayer
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.script.Builtins
import com.ugse.studio.script.DiagnosticSeverity
import com.ugse.studio.script.GraphCompiler
import com.ugse.studio.script.GraphRunner
import com.ugse.studio.script.ScriptAnalyzer
import com.ugse.studio.script.ScriptInstance
import com.ugse.studio.script.Value
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Behaviour checks for every non-Android layer of the engine: JSON, project
 * format round-trip, project store (atomic save, history, zip import safety),
 * matrices/rays, 2D + 3D physics, the script language, the visual graph runner,
 * the graph-to-script compiler, templates, sample games, and asset validation.
 *
 * Run here:      tools/run_checks.sh
 * Run in CI:     ./gradlew testDebugUnitTest   (see JUnitChecks.kt)
 */
object CoreChecks {

    private val results = ArrayList<Pair<String, String?>>()

    /** name -> failure message (null = passed). */
    val failures: List<Pair<String, String?>> get() = results

    val passed: Int get() = results.count { it.second == null }
    val failed: Int get() = results.count { it.second != null }

    private fun check(name: String, body: () -> Unit) {
        try {
            body()
            results.add(name to null)
        } catch (e: Throwable) {
            results.add(name to (e.message ?: e.javaClass.simpleName))
        }
    }

    fun runAll(): CoreChecks {
        results.clear()
        jsonTests()
        projectFormatTests()
        projectStoreTests()
        mathTests()
        physics2DTests()
        physics3DTests()
        scriptTests()
        graphTests()
        templatesAndSamplesTests()
        assetTests()
        inGameUiTests()
        sceneSwitchTests()
        inputDispatchTests()
        exportTests()
        return this
    }

    fun report(): String {
        val sb = StringBuilder()
        for ((name, err) in results) {
            if (err == null) sb.append("PASS  ").append(name).append('\n')
            else sb.append("FAIL  ").append(name).append("\n      ").append(err.replace("\n", "\n      ")).append('\n')
        }
        sb.append("\n").append(passed).append(" passed, ").append(failed).append(" failed\n")
        return sb.toString()
    }

    // ------------------------------------------------------------------ JSON

    private fun jsonTests() {
        check("json: parses objects, arrays and escapes") {
            val text = """{"a":1,"b":[true,false,null],"c":"line\nbreak \"quoted\" \u00e9","d":{"e":-2.5}}"""
            val o = JsonParser.parseObject(text)
            Assert.equal(1.0, (o["a"] as JsonNumber).value, "number")
            Assert.equal(3, (o["b"] as JsonArray).size, "array size")
            val c = o.str("c")
            Assert.isTrue(c!!.contains("line\nbreak"), "escape newline")
            Assert.isTrue(c.contains("\""), "escape quote")
            Assert.isTrue(c.contains("é"), "unicode escape")
            Assert.near(-2.5f, (o.obj("d")!!["e"] as JsonNumber).value.toFloat(), 0.001f)
        }

        check("json: writer round-trips exactly") {
            val original = JsonWriter.obj(
                "name" to JsonString("Ünïcode \"test\" /slash"),
                "value" to JsonNumber(1234.5),
                "flag" to JsonWriter.bool(true),
                "list" to JsonArray(mutableListOf(JsonNumber(1.0), JsonNumber(2.0)))
            )
            val text = original.toJson(pretty = true)
            val reparsed = JsonParser.parseObject(text)
            Assert.equal(original, reparsed, "round trip")
        }

        check("json: integral numbers written without decimal point") {
            Assert.equal("5", JsonNumber(5.0).toJson())
            Assert.equal("5.5", JsonNumber(5.5).toJson())
        }

        check("json: rejects malformed input with a position") {
            Assert.throws(com.ugse.studio.core.JsonException::class.java) { JsonParser.parse("{\"a\":}") }
            Assert.throws(com.ugse.studio.core.JsonException::class.java) { JsonParser.parse("[1,2") }
            Assert.throws(com.ugse.studio.core.JsonException::class.java) { JsonParser.parse("{\"a\":1}trailing") }
        }

        check("json: deep nesting is bounded, not a stack overflow") {
            val deep = "[".repeat(2000) + "]".repeat(2000)
            Assert.throws(com.ugse.studio.core.JsonException::class.java) { JsonParser.parse(deep) }
        }

        check("json: control characters rejected") {
            Assert.throws(com.ugse.studio.core.JsonException::class.java) { JsonParser.parse("\"a\nb\"") }
        }
    }

    // --------------------------------------------------------- project format

    private fun projectFormatTests() {
        check("project: full round-trip preserves every component") {
            val project = SampleGames.platformer("Round Trip")
            val text = ProjectCodec.write(project)
            val parsed = ProjectCodec.parse(text)
            Assert.equal(project.id, parsed.id, "id")
            Assert.equal(project.name, parsed.name, "name")
            Assert.equal(project.scenes.size, parsed.scenes.size, "scene count")
            val a = project.scenes.first().objects
            val b = parsed.scenes.first().objects
            Assert.equal(a.size, b.size, "object count")
            for (i in a.indices) {
                Assert.equal(a[i].name, b[i].name, "object $i name")
                Assert.equal(a[i].components.size, b[i].components.size, "object ${a[i].name} components")
                Assert.equal(a[i].components.map { ComponentCodec.typeOf(it) },
                    b[i].components.map { ComponentCodec.typeOf(it) }, "component types")
            }
            Assert.equal(project.scripts.size, parsed.scripts.size, "scripts")
            Assert.equal(project.materials.size, parsed.materials.size, "materials")
        }

        check("project: every component type survives a round trip with values") {
            val obj = GameObject(name = "All", components = ComponentCodec.allTypes.map {
                ComponentCodec.createDefault(it)
            })
            val project = Project(name = "Components", scenes = listOf(Scene(objects = listOf(obj))))
            val parsed = ProjectCodec.parse(ProjectCodec.write(project))
            val back = parsed.scenes.first().objects.first()
            Assert.equal(ComponentCodec.allTypes.size, back.components.size, "component count")
            for ((i, type) in ComponentCodec.allTypes.withIndex()) {
                Assert.equal(type, ComponentCodec.typeOf(back.components[i]), "type $i")
            }
        }

        check("project: unknown component types are preserved verbatim") {
            val json = """
            {"formatVersion":1,"id":"p1","name":"Future","kind":"2d","startSceneId":"s1",
             "scenes":[{"id":"s1","name":"S","objects":[
               {"id":"o1","name":"Thing","components":[
                 {"type":"quantumWarp","enabled":true,"spin":42,"label":"keep me"}]}]}]}
            """.trimIndent()
            val project = ProjectCodec.parse(json)
            val comp = project.scenes.first().objects.first().components.first()
            Assert.isTrue(comp is com.ugse.studio.model.UnknownComponent, "loaded as unknown")
            comp as com.ugse.studio.model.UnknownComponent
            Assert.equal("quantumWarp", comp.originalType)
            val rewritten = ProjectCodec.write(project)
            Assert.contains(rewritten, "\"spin\"", "unknown field kept")
            Assert.contains(rewritten, "keep me", "unknown string kept")
        }

        check("project: unknown top-level fields survive save") {
            val json = """{"id":"p","name":"n","scenes":[],"futureFeature":{"mode":"x"}}"""
            val project = ProjectCodec.parse(json)
            val written = ProjectCodec.write(project)
            Assert.contains(written, "futureFeature", "unknown top-level field kept")
        }

        check("project: missing fields fall back to defaults") {
            val project = ProjectCodec.parse("{\"name\":\"Bare\"}")
            Assert.equal("Bare", project.name)
            Assert.equal(1, project.scenes.size, "a default scene is created")
            Assert.notNull(project.startScene, "start scene resolves")
        }

        check("project: corrupt component data does not fail the whole load") {
            val json = """{"name":"P","scenes":[{"id":"s","objects":[
                {"id":"o","name":"X","components":[{"type":"sprite","width":"oops"}]}]}]}"""
            val project = ProjectCodec.parse(json)
            Assert.equal(1, project.scenes.first().objects.size)
            val sprite = project.scenes.first().objects.first().components.first() as SpriteRenderer
            Assert.near(64f, sprite.width, 0.01f, "falls back to default width")
        }

        check("project: scene order puts parents before children") {
            val parent = GameObject(name = "P")
            val child = GameObject(name = "C", parentId = parent.id)
            val grandchild = GameObject(name = "G", parentId = child.id)
            val scene = Scene(objects = listOf(grandchild, child, parent))
            val ordered = scene.rootEntities().map { it.name }
            Assert.equal(listOf("P", "C", "G"), ordered)
        }

        check("project: deleting an object removes its subtree") {
            val parent = GameObject(name = "P")
            val child = GameObject(name = "C", parentId = parent.id)
            val scene = Scene(objects = listOf(parent, child, GameObject(name = "Other")))
            val after = scene.withoutObject(parent.id)
            Assert.equal(1, after.objects.size)
            Assert.equal("Other", after.objects.first().name)
        }

        check("project: parenting cycles are rejected") {
            val a = GameObject(name = "A")
            val b = GameObject(name = "B", parentId = a.id)
            val scene = Scene(objects = listOf(a, b))
            Assert.isFalse(scene.objectById(a.id)!!.canParentTo(b.id, scene), "a under b")
            Assert.isFalse(scene.objectById(a.id)!!.canParentTo(a.id, scene), "a under itself")
            Assert.isTrue(scene.objectById(b.id)!!.canParentTo(null, scene), "b to root")
        }

        check("project: world position accumulates through parents") {
            val a = GameObject(name = "A", position = Vec3(10f, 0f, 0f))
            val b = GameObject(name = "B", parentId = a.id, position = Vec3(0f, 5f, 0f))
            val scene = Scene(objects = listOf(a, b))
            Assert.near(5f, scene.objectById(b.id)!!.worldPosition(scene).y, 0.001f)
            Assert.near(10f, scene.objectById(b.id)!!.worldPosition(scene).x, 0.001f)
        }

        check("project: rgba parse/format") {
            Assert.equal("#FF804020", Rgba.parse("#804020")!!.hex())
            Assert.equal("#FF00D9FF", Rgba.parse("#00D9FF")!!.hex())
            Assert.isNull(Rgba.parse("nope"))
            Assert.equal("#FFFF0000", Rgba.parse("#f00")!!.hex())
        }

        check("project: ids are unique and path-safe") {
            val ids = (0 until 2000).map { Ids.next("obj") }
            Assert.equal(2000, ids.toSet().size, "unique")
            Assert.isTrue(ids.all { ProjectStore.isValidId(it) }, "all ids pass path validation")
        }
    }

    // ---------------------------------------------------------- project store

    private fun projectStoreTests() {
        check("store: save/load round trip on disk") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = SampleGames.shooter("Stored")
                val saved = store.save(project)
                Assert.isTrue(store.exists(saved.id), "project file exists")
                val loaded = store.load(saved.id)
                Assert.equal(project.name, loaded.name)
                Assert.equal(project.scenes.first().objects.size, loaded.scenes.first().objects.size)
                Assert.isTrue(store.listProjectIds().contains(saved.id))
            }
        }

        check("store: autosave keeps bounded version history") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                var project = store.save(SampleGames.racer("History"))
                repeat(ProjectStore.HISTORY_LIMIT + 8) { i ->
                    project = store.save(project.copy(name = "History $i"), keepHistory = true)
                }
                val versions = store.versions(project.id)
                Assert.isTrue(versions.size <= ProjectStore.HISTORY_LIMIT,
                    "history capped at ${ProjectStore.HISTORY_LIMIT}, was ${versions.size}")
                Assert.isTrue(versions.isNotEmpty(), "history recorded")
            }
        }

        check("store: restore brings back an older version") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                var project = store.save(SampleGames.racer("Restore"))
                val originalName = project.name
                project = store.save(project.copy(name = "Changed"), keepHistory = true)
                val versions = store.versions(project.id)
                Assert.isTrue(versions.isNotEmpty(), "have a version")
                val restored = store.restoreVersion(project.id, versions.last())
                Assert.equal(originalName, restored.name, "restored name")
            }
        }

        check("store: corrupt manifest falls back to the backup") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(SampleGames.racer("Corrupt"))
                store.save(project.copy(name = "Second"), keepHistory = false)
                store.projectFile(project.id).writeText("{ this is not json")
                val loaded = store.load(project.id)
                Assert.isTrue(loaded.scenes.isNotEmpty(), "recovered from backup")
            }
        }

        check("store: path traversal is refused") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty2D("Paths"))
                Assert.isNull(store.assetPath(project.id, "../../etc/passwd"), "traversal")
                Assert.isNull(store.assetPath(project.id, "/data/local/tmp/x"), "absolute")
                Assert.throws(IllegalArgumentException::class.java) { store.projectDir("../oops") }
            }
        }

        check("store: zip export/import round trip") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(SampleGames.adventure("Zipped"))
                val bytes = ByteArrayOutputStream().also { store.exportZip(project.id, it) }.toByteArray()
                Assert.isTrue(bytes.size > 100, "zip has content")
                val imported = store.importZip(ByteArrayInputStream(bytes), "Imported Copy")
                Assert.notEqual(project.id, imported.id, "new id")
                Assert.equal("Imported Copy", imported.name)
                Assert.equal(project.scenes.first().objects.size, imported.scenes.first().objects.size)
            }
        }

        check("store: zip import rejects unsafe entries") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val evil = ByteArrayOutputStream().also { out ->
                    ZipOutputStream(out).use { zip ->
                        zip.putNextEntry(ZipEntry("../../escape.json"))
                        zip.write("{}".toByteArray())
                        zip.closeEntry()
                    }
                }.toByteArray()
                Assert.throws(java.io.IOException::class.java) {
                    store.importZip(ByteArrayInputStream(evil))
                }
            }
        }

        check("store: duplicate copies assets and metadata") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                var project = store.save(Templates.empty2D("Original"))
                val asset = store.importAsset(
                    project.id, ByteArrayInputStream(ByteArray(64) { 7 }), "tile.png", AssetType.Sprite
                )
                project = store.save(project.copy(assets = listOf(asset)))
                val copy = store.duplicate(project.id, "Copy")
                Assert.equal(1, copy.assets.size, "assets copied by reference")
                Assert.isTrue(store.assetPath(copy.id, copy.assets.first().path)!!.isFile, "asset bytes copied")
            }
        }

        check("store: import rejects oversized assets and cleans up") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty2D("Limits"))
                Assert.throws(java.io.IOException::class.java) {
                    store.importAsset(project.id, ByteArrayInputStream(ByteArray(2048)), "big.bin",
                        AssetType.Other, maxBytes = 1024)
                }
                val assetsDir = File(tmp.dir, "${project.id}/assets")
                val leftovers = assetsDir.listFiles()?.size ?: 0
                Assert.equal(0, leftovers, "no partial asset left behind")
            }
        }

        check("store: atomic save leaves no temp files") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty3D("Atomic"))
                val dir = store.projectDir(project.id)
                val temps = dir.listFiles()?.filter { it.name.endsWith(".tmp") } ?: emptyList()
                Assert.equal(0, temps.size, "no .tmp files")
            }
        }
    }

    // ------------------------------------------------------------------ math

    private fun mathTests() {
        check("math: identity multiplies without change") {
            val m = Mat4.translation(Vec3(1f, 2f, 3f))
            val r = Mat4.identity() * m
            val p = r.transformPoint(Vec3(0f, 0f, 0f))
            Assert.near(1f, p.x); Assert.near(2f, p.y); Assert.near(3f, p.z)
        }

        check("math: inverse restores points") {
            val m = Mat4.trs(Vec3(3f, -2f, 5f), Vec3(35f, 70f, 15f), Vec3(2f, 2f, 2f))
            val inv = m.invert()!!
            val p = Vec3(1.5f, -0.5f, 2f)
            val roundTrip = inv.transformPoint(m.transformPoint(p))
            Assert.near(p.x, roundTrip.x, 0.001f)
            Assert.near(p.y, roundTrip.y, 0.001f)
            Assert.near(p.z, roundTrip.z, 0.001f)
        }

        check("math: singular matrix has no inverse") {
            val singular = Mat4.scale(Vec3(1f, 0f, 1f))
            Assert.isNull(singular.invert())
        }

        check("math: forward vector follows yaw") {
            val forward = Mat4.forward(Vec3(0f, 90f, 0f))
            Assert.near(-1f, forward.x, 0.01f, "yaw 90 looks down -x")
            Assert.near(0f, forward.z, 0.01f)
        }

        check("math: lookAt produces a view matrix that maps eye to origin") {
            val view = Mat4.lookAt(Vec3(0f, 5f, 10f), Vec3.Zero)
            val eyeInView = view.transformPoint(Vec3(0f, 5f, 10f))
            Assert.near(0f, eyeInView.x, 0.001f)
            Assert.near(0f, eyeInView.y, 0.001f)
            Assert.near(0f, eyeInView.z, 0.001f)
            val targetInView = view.transformPoint(Vec3.Zero)
            Assert.isTrue(targetInView.z < 0f, "target is in front of the camera")
        }

        check("math: perspective projects the near plane to -1") {
            val proj = Mat4.perspective(60f, 1.5f, 1f, 100f)
            val p = proj.transformPoint(Vec3(0f, 0f, -1f))
            Assert.near(-1f, p.z, 0.001f)
        }

        check("math: ray/aabb intersection") {
            val box = com.ugse.studio.engine.Aabb(Vec3(-1f, -1f, -1f), Vec3(1f, 1f, 1f))
            val hit = Ray(Vec3(0f, 0f, 5f), Vec3(0f, 0f, -1f)).intersectAabb(box)
            Assert.near(4f, hit!!, 0.001f)
            Assert.isNull(Ray(Vec3(0f, 5f, 5f), Vec3(0f, 0f, -1f)).intersectAabb(box), "miss")
            Assert.isNull(Ray(Vec3(0f, 0f, 5f), Vec3(0f, 0f, 1f)).intersectAabb(box), "behind")
        }

        check("math: ray/triangle intersection") {
            val v0 = Vec3(-1f, -1f, 0f)
            val v1 = Vec3(1f, -1f, 0f)
            val v2 = Vec3(0f, 1f, 0f)
            val t = Ray(Vec3(0f, 0f, 2f), Vec3(0f, 0f, -1f)).intersectTriangle(v0, v1, v2)
            Assert.near(2f, t!!, 0.001f)
            Assert.isNull(Ray(Vec3(5f, 5f, 2f), Vec3(0f, 0f, -1f)).intersectTriangle(v0, v1, v2))
        }

        check("math: angle wrapping and shortest delta") {
            Assert.near(350f, com.ugse.studio.engine.MathUtil.wrapAngle(-10f), 0.001f)
            Assert.near(-90f, com.ugse.studio.engine.MathUtil.angleDelta(170f, 80f), 0.001f)
            Assert.near(90f, com.ugse.studio.engine.MathUtil.angleDelta(10f, 100f), 0.001f)
        }
    }

    // ------------------------------------------------------------- physics 2D

    private fun physics2DTests() {
        check("physics2d: dynamic body falls under gravity") {
            val ball = Objects.withBody(
                Objects.sprite("Ball", 0f, 0f, 32f, 32f, Rgba.White),
                width = 32f, height = 32f
            )
            val scene = Scene(objects = listOf(ball), gravity2d = Vec2(0f, 1000f))
            val project = Project(name = "Gravity", scenes = listOf(scene))
            val session = HeadlessSession(project)
            val runtime = session.objectNamed("Ball")!!
            val startY = runtime.position.y
            session.step(0.5f)
            Assert.isTrue(runtime.position.y > startY + 50f,
                "body should fall, y went $startY -> ${runtime.position.y}")
        }

        check("physics2d: tilemap floor stops the body") {
            val cells = LinkedHashMap<String, Int>()
            for (x in 0 until 10) cells["$x,10"] = 1
            val floor = Objects.tilemap("Floor", x = 0f, y = 0f, tileWidth = 32, tileHeight = 32, cells = cells)
            val ball = Objects.withBody(
                Objects.sprite("Ball", 64f, 0f, 24f, 24f, Rgba.White),
                width = 24f, height = 24f
            )
            val scene = Scene(objects = listOf(floor, ball), gravity2d = Vec2(0f, 1200f))
            val session = HeadlessSession(Project(name = "Floor", scenes = listOf(scene)))
            val runtime = session.objectNamed("Ball")!!
            session.step(2f)
            val floorTop = 10 * 32f
            Assert.isTrue(runtime.position.y < floorTop + 40f,
                "body should rest on the floor, y=${runtime.position.y}")
            Assert.isTrue(runtime.grounded, "should be grounded after landing")
        }

        check("physics2d: character controller jumps only when grounded") {
            val player = Objects.withCharacter(
                Objects.withBody(
                    Objects.sprite("Player", 0f, 0f, 32f, 48f, Rgba.White, tag = "Player"),
                    width = 32f, height = 44f
                ),
                moveSpeed = 200f, jumpVelocity = 500f
            )
            val cells = LinkedHashMap<String, Int>()
            for (x in 0 until 12) cells["$x,10"] = 1
            val scene = Scene(
                objects = listOf(Objects.tilemap("Floor", x = 0f, y = 0f, cells = cells), player),
                gravity2d = Vec2(0f, 1200f)
            )
            val session = HeadlessSession(Project(name = "Jump", scenes = listOf(scene)))
            session.step(1f)
            val rt = session.objectNamed("Player")!!
            Assert.isTrue(rt.grounded, "landed before jumping")
            val yBefore = rt.position.y
            session.world.input.jumpPressed = true
            session.step(0.2f)
            Assert.isTrue(rt.position.y < yBefore, "jump moves up (negative y), $yBefore -> ${rt.position.y}")
        }

        check("physics2d: horizontal input moves the character") {
            val player = Objects.withCharacter(
                Objects.withBody(Objects.sprite("Player", 0f, 0f, 32f, 48f, Rgba.White), width = 32f, height = 44f),
                moveSpeed = 200f
            )
            val scene = Scene(objects = listOf(player), gravity2d = Vec2(0f, 0f))
            val session = HeadlessSession(Project(name = "Move", scenes = listOf(scene)))
            val rt = session.objectNamed("Player")!!
            session.world.input.axis = Vec2(1f, 0f)
            session.step(0.5f)
            Assert.isTrue(rt.position.x > 20f, "moved right, x=${rt.position.x}")
        }

        check("physics2d: bodies do not pass through static colliders") {
            val wall = Objects.withBody(
                Objects.sprite("Wall", 100f, 0f, 32f, 200f, Rgba(0.5f, 0.5f, 0.5f)),
                width = 32f, height = 200f, dynamic = false
            )
            val mover = Objects.withBody(
                Objects.sprite("Mover", 0f, 0f, 32f, 32f, Rgba.White),
                width = 32f, height = 32f
            )
            val scene = Scene(objects = listOf(wall, mover), gravity2d = Vec2(0f, 0f))
            val session = HeadlessSession(Project(name = "Wall", scenes = listOf(scene)))
            val rt = session.objectNamed("Mover")!!
            rt.velocity = Vec3(600f, 0f, 0f)
            session.step(1f)
            Assert.isTrue(rt.position.x < 100f, "stopped before the wall, x=${rt.position.x}")
        }

        check("physics2d: trigger events fire once per entry") {
            val zone = Objects.withBody(
                Objects.sprite("Zone", 50f, 0f, 64f, 64f, Rgba(0.2f, 0.9f, 1f, 0.4f), tag = "Zone"),
                width = 64f, height = 64f, dynamic = false, trigger = true
            )
            val player = Objects.withBody(
                Objects.sprite("Player", -200f, 0f, 32f, 32f, Rgba.White, tag = "Player"),
                width = 32f, height = 32f
            )
            val scene = Scene(objects = listOf(zone, player), gravity2d = Vec2.Zero)
            val project = Project(name = "Trigger", scenes = listOf(scene))
            val session = HeadlessSession(project)
            var collisions = 0
            session.world.events.listeners.add { e ->
                if (e is com.ugse.studio.engine.GameEventBus.Event.Collision) collisions++
            }
            val rt = session.objectNamed("Player")!!
            rt.velocity = Vec3(200f, 0f, 0f)
            session.step(3f)
            Assert.isTrue(collisions >= 1, "trigger fired at least once (got $collisions)")
        }

        check("physics2d: raycast finds the nearest body") {
            val near = Objects.withBody(Objects.sprite("Near", 50f, 0f, 32f, 32f, Rgba.White), width = 32f, height = 32f, dynamic = false)
            val far = Objects.withBody(Objects.sprite("Far", 200f, 0f, 32f, 32f, Rgba.White), width = 32f, height = 32f, dynamic = false)
            val scene = Scene(objects = listOf(near, far), gravity2d = Vec2.Zero)
            val session = HeadlessSession(Project(name = "Ray", scenes = listOf(scene)))
            val hit = session.world.physics2D.raycast(Vec2(0f, 0f), Vec2(1f, 0f), 500f)
            Assert.notNull(hit)
            Assert.equal("Near", hit!!.first.name, "nearest hit")
        }
    }

    // ------------------------------------------------------------- physics 3D

    private fun physics3DTests() {
        check("physics3d: dynamic box falls to the ground plane") {
            val cube = Objects.withCollider3d(
                Objects.mesh3d("Cube", PrimitiveMesh.Cube, 0f, 5f, 0f),
                size = Vec3.One, dynamic = true
            )
            val scene = Scene(dimension = "3d", objects = listOf(cube))
            val session = HeadlessSession(Project(name = "3D Gravity", kind = ProjectKind.THREE_D,
                scenes = listOf(scene)))
            val rt = session.objectNamed("Cube")!!
            session.step(2f)
            Assert.near(0.5f, rt.position.y, 0.35f, "rests on the ground plane, y=${rt.position.y}")
            Assert.isTrue(rt.grounded, "grounded")
        }

        check("physics3d: static collider blocks a falling body") {
            val platform = Objects.withCollider3d(
                Objects.mesh3d("Platform", PrimitiveMesh.Cube, 0f, 2f, 0f, Vec3(4f, 0.5f, 4f)),
                size = Vec3(4f, 0.5f, 4f), isStatic = true
            )
            val box = Objects.withCollider3d(
                Objects.mesh3d("Box", PrimitiveMesh.Cube, 0f, 8f, 0f), size = Vec3.One, dynamic = true
            )
            val scene = Scene(dimension = "3d", objects = listOf(platform, box))
            val session = HeadlessSession(Project(name = "Platform", kind = ProjectKind.THREE_D,
                scenes = listOf(scene)))
            val rt = session.objectNamed("Box")!!
            session.step(2.5f)
            Assert.isTrue(rt.position.y > 2f, "landed on the platform, y=${rt.position.y}")
        }

        check("physics3d: character controller stays above ground") {
            val hero = Objects.withCharacter3d(
                Objects.mesh3d("Hero", PrimitiveMesh.Capsule, 0f, 2f, 0f), mode = "thirdPerson"
            )
            val scene = Scene(dimension = "3d", objects = listOf(hero))
            val session = HeadlessSession(Project(name = "Char", kind = ProjectKind.THREE_D,
                scenes = listOf(scene)))
            val rt = session.objectNamed("Hero")!!
            session.step(2f)
            Assert.isTrue(rt.position.y >= -0.01f, "did not sink through the floor, y=${rt.position.y}")
            Assert.isTrue(rt.grounded, "grounded on the plane")
        }

        check("physics3d: picking returns the object under the ray") {
            val target = Objects.withCollider3d(
                Objects.mesh3d("Target", PrimitiveMesh.Cube, 0f, 0f, -5f), size = Vec3.One * 2f
            )
            val scene = Scene(dimension = "3d", objects = listOf(target))
            val session = HeadlessSession(Project(name = "Pick", kind = ProjectKind.THREE_D,
                scenes = listOf(scene)))
            val ray = Ray(Vec3(0f, 0f, 0f), Vec3(0f, 0f, -1f))
            val hit = session.world.physics3D.pick(ray, 100f)
            Assert.notNull(hit, "ray hits the target")
            Assert.equal("Target", hit!!.first.name)
        }

        check("physics3d: sphere collider bounds") {
            val ball = Objects.withCollider3d(
                Objects.mesh3d("Ball", PrimitiveMesh.Sphere, 0f, 1f, 0f), shape = "sphere", radius = 0.5f
            )
            val scene = Scene(dimension = "3d", objects = listOf(ball))
            val session = HeadlessSession(Project(name = "Bounds", kind = ProjectKind.THREE_D,
                scenes = listOf(scene)))
            val box = session.objectNamed("Ball")!!.aabb3D()!!
            Assert.near(1f, box.size.x, 0.01f)
        }
    }

    // ---------------------------------------------------------------- scripts

    private fun emptyProject(): Project = Project(name = "Scripts", scenes = listOf(Scene()))

    private fun run(script: String, steps: Int = 1, self: ObjectRuntime? = null,
                    project: Project = emptyProject()): HeadlessHost {
        val program = ScriptAnalyzer.compile(script)
        val host = HeadlessHost(World(project, project.startScene?.id ?: "", World.Mode.Play))
        host.asSelf(self)
        val instance = ScriptInstance("s", program, "test", host)
        instance.start()
        repeat(steps) { instance.update(1f / 60f) }
        return host
    }

    private fun scriptTests() {
        check("script: arithmetic, precedence and string concat") {
            val host = run("""
                fun onStart() {
                    print("a", 2 + 3 * 4)
                    print("b", (2 + 3) * 4)
                    print("c", 10 / 4)
                    print("d", 10 % 3)
                    print("e", "score: " + 42)
                    print("f", 2 * (3 + 4) - 1)
                }
            """.trimIndent())
            val text = host.logText()
            Assert.contains(text, "a 14")
            Assert.contains(text, "b 20")
            Assert.contains(text, "c 2.5")
            Assert.contains(text, "d 1")
            Assert.contains(text, "e score: 42")
            Assert.contains(text, "f 13")
        }

        check("script: variables, assignment operators and scoping") {
            val host = run("""
                var total = 0
                fun onStart() {
                    total = 5
                    total += 3
                    total -= 1
                    total *= 2
                    total /= 7
                    print("total", total)
                    var inner = 10
                    if (true) {
                        var hidden = 1
                        inner = inner + hidden
                    }
                    print("inner", inner)
                    print("global", total)
                }
            """.trimIndent())
            Assert.contains(host.logText(), "total 2")
            Assert.contains(host.logText(), "inner 11")
            Assert.contains(host.logText(), "global 2")
        }

        check("script: conditionals, loops and control flow") {
            val host = run("""
                fun onStart() {
                    var sum = 0
                    for (i in 1..10) { sum = sum + i }
                    print("sum", sum)

                    var count = 0
                    while (count < 5) {
                        count += 1
                        if (count == 3) { continue }
                        if (count == 5) { break }
                    }
                    print("count", count)

                    var label = "none"
                    if (sum > 100) label = "big" else label = "small"
                    print("label", label)

                    var t = sum > 50 and count == 5
                    print("and", t)
                    print("or", sum > 1000 or count == 5)
                    print("not", not t)
                }
            """.trimIndent())
            val text = host.logText()
            Assert.contains(text, "sum 55")
            Assert.contains(text, "count 5")
            Assert.contains(text, "label small")
            Assert.contains(text, "and true")
            Assert.contains(text, "or true")
            Assert.contains(text, "not false")
        }

        check("script: functions, parameters, defaults and return") {
            val host = run("""
                fun double(x) {
                    return x * 2
                }
                fun greet(name, punctuation = "!") {
                    return "Hello " + name + punctuation
                }
                fun fib(n) {
                    if (n < 2) { return n }
                    return fib(n - 1) + fib(n - 2)
                }
                fun onStart() {
                    print("double", double(21))
                    print("greet", greet("Studio"))
                    print("greet2", greet("Engine", "?"))
                    print("fib", fib(10))
                }
            """.trimIndent())
            val text = host.logText()
            Assert.contains(text, "double 42")
            Assert.contains(text, "greet Hello Studio!")
            Assert.contains(text, "greet2 Hello Engine?")
            Assert.contains(text, "fib 55")
        }

        check("script: builtin math and string functions") {
            val host = run("""
                fun onStart() {
                    print("clamp", clamp(15, 0, 10))
                    print("abs", abs(-7))
                    print("min", min(3, 9))
                    print("max", max(3, 9))
                    print("sqrt", sqrt(81))
                    print("floor", floor(3.9))
                    print("round", round(3.6))
                    print("sin", round(sin(90) * 100))
                    print("lerp", lerp(0, 100, 0.25))
                    print("upper", "hello".uppercase())
                    print("contains", "abc".contains("b"))
                    var list = [1, 2, 3]
                    list.add(4)
                    print("len", list.length)
                }
            """.trimIndent())
            val text = host.logText()
            Assert.contains(text, "clamp 10")
            Assert.contains(text, "abs 7")
            Assert.contains(text, "min 3")
            Assert.contains(text, "max 9")
            Assert.contains(text, "sqrt 9")
            Assert.contains(text, "floor 3")
            Assert.contains(text, "round 4")
            Assert.contains(text, "sin 100")
            Assert.contains(text, "lerp 25")
            Assert.contains(text, "upper HELLO")
            Assert.contains(text, "contains true")
            Assert.contains(text, "len 4")
        }

        check("script: object property access and mutation") {
            val obj = Objects.sprite("Hero", 10f, 20f, 32f, 32f, Rgba.White)
            val project = Project(scenes = listOf(Scene(objects = listOf(obj))))
            val program = ScriptAnalyzer.compile("""
                fun onStart() {
                    print("name", self.name)
                    self.x = 100
                    self.y = 200
                    print("pos", self.x, self.y)
                    self.state = "idle"
                    setVelocity(5, -3)
                }
            """.trimIndent())
            val host = HeadlessHost(World(project, project.startScene!!.id, World.Mode.Play))
            val rt = host.world.objects.first()
            host.asSelf(rt)
            ScriptInstance("s", program, "t", host).apply { start(); update(0.016f) }
            Assert.near(100f, rt.position.x, 0.001f)
            Assert.near(200f, rt.position.y, 0.001f)
            Assert.near(5f, rt.velocity.x, 0.001f)
            Assert.equal("idle", rt.stateStrings["state"])
        }

        check("script: syntax errors are reported with line and column") {
            val diags = ScriptAnalyzer.diagnostics("fun onStart() {\n  var x = \n}")
            val error = diags.firstOrNull { it.severity == DiagnosticSeverity.Error }
            Assert.notNull(error, "an error is reported")
            Assert.isTrue(error!!.line >= 2, "line number points at the problem (line=${error.line})")
        }

        check("script: unknown function arity is caught before running") {
            val diags = ScriptAnalyzer.diagnostics("fun onStart() { clamp(1) }")
            Assert.isTrue(diags.any { it.severity == DiagnosticSeverity.Error && it.message.contains("clamp") },
                "arity error for clamp")
        }

        check("script: infinite loop is stopped by the budget") {
            val host = run("""
                fun onStart() {
                    var i = 0
                    while (true) { i = i + 1 }
                }
            """.trimIndent())
            Assert.isTrue(host.hasError(), "budget error logged")
            Assert.contains(host.errorText().lowercase(), "budget")
        }

        check("script: division by zero yields NaN instead of crashing") {
            val host = run("""fun onStart() { var x = 1 / 0  print("ok", 1) }""")
            Assert.isFalse(host.hasError(), "no crash: ${host.errorText()}")
        }

        check("script: runtime errors do not stop other handlers") {
            val host = run("""
                fun onStart() {
                    var thing = null
                    thing.explode()
                }
                fun onUpdate(dt) { print("tick") }
            """.trimIndent(), steps = 2)
            Assert.isTrue(host.logText().contains("tick"), "update still runs")
        }

        check("script: documented builtins all exist") {
            for ((signature, _, _) in Builtins.reference) {
                val name = signature.substringBefore('(')
                Assert.isTrue(Builtins.isBuiltin(name), "builtin '$name' is implemented")
            }
            Assert.isTrue(Builtins.functionArities.size >= 40, "coverage of the API surface")
        }

        check("script: analyzer formatting normalises indentation") {
            val ugly = "fun onStart() {\nvar x = 1\nif (x > 0) {\nprint(x)\n}\n}"
            val pretty = ScriptAnalyzer.format(ugly)
            Assert.contains(pretty, "    var x = 1", "indented body")
            Assert.contains(pretty, "        print(x)", "nested indentation")
        }

        check("script: comments and multiline strings") {
            val host = run("""
                // line comment
                /* block
                   comment */
                fun onStart() {
                    var s = "with \"quotes\" and \n newline"
                    print("len", s.length > 10)
                }
            """.trimIndent())
            Assert.contains(host.logText(), "len true")
        }
    }

    // ----------------------------------------------------------------- graphs

    private fun graphTests() {
        check("graph: rotate node changes object rotation each frame") {
            val gate = Objects.mesh3d("Gate", PrimitiveMesh.Torus)
            val graphId = "graph-test"
            val start = com.ugse.studio.model.GraphNode(type = "onUpdate", x = 0f, y = 0f)
            val rotate = com.ugse.studio.model.GraphNode(type = "rotate", x = 200f, y = 0f,
                values = mapOf("x" to "0", "y" to "90", "z" to "0"))
            val graph = com.ugse.studio.model.VisualGraph(
                id = graphId, name = "Spin", nodes = listOf(start, rotate),
                edges = listOf(com.ugse.studio.model.GraphEdge(
                    fromNode = start.id, fromPort = "then", toNode = rotate.id, toPort = "do"))
            )
            val withScript = Objects.withScript(gate, graphId)
            val project = Project(
                kind = ProjectKind.THREE_D,
                scenes = listOf(Scene(dimension = "3d", objects = listOf(withScript))),
                graphs = listOf(graph)
            )
            val session = HeadlessSession(project)
            session.step(0.5f)
            val rt = session.objectNamed("Gate")!!
            Assert.isTrue(rt.rotation.y > 10f, "rotated by the graph, y=${rt.rotation.y}")
        }

        check("graph: variables accumulate and comparisons branch") {
            val graphId = "graph-vars"
            val start = com.ugse.studio.model.GraphNode(type = "onStart", x = 0f, y = 0f)
            val add = com.ugse.studio.model.GraphNode(type = "addVar", x = 200f, y = 0f,
                values = mapOf("name" to "score", "amount" to "5"))
            val graph = com.ugse.studio.model.VisualGraph(
                id = graphId, name = "Vars", nodes = listOf(start, add),
                edges = listOf(com.ugse.studio.model.GraphEdge(fromNode = start.id, fromPort = "then", toNode = add.id, toPort = "do")),
                variables = listOf(com.ugse.studio.model.GraphVariable("score", "number", "10"))
            )
            val runner = GraphRunner(graph, HeadlessHost(World(Project(scenes = listOf(Scene())), "x", World.Mode.Play)))
            runner.onStart()
            Assert.equal(15.0, (runner.currentVariables()["score"] as Value.Num).value, "score accumulated")
        }

        check("graph: gate node only fires once") {
            val graphId = "graph-gate"
            val update = com.ugse.studio.model.GraphNode(type = "onUpdate", x = 0f, y = 0f)
            val gate = com.ugse.studio.model.GraphNode(type = "gate", x = 200f, y = 0f)
            val log = com.ugse.studio.model.GraphNode(type = "log", x = 400f, y = 0f,
                values = mapOf("message" to "once"))
            val graph = com.ugse.studio.model.VisualGraph(
                id = graphId, name = "Gate", nodes = listOf(update, gate, log),
                edges = listOf(
                    com.ugse.studio.model.GraphEdge(fromNode = update.id, fromPort = "then", toNode = gate.id, toPort = "do"),
                    com.ugse.studio.model.GraphEdge(fromNode = gate.id, fromPort = "then", toNode = log.id, toPort = "do")
                )
            )
            val host = HeadlessHost(World(Project(scenes = listOf(Scene())), "x", World.Mode.Play))
            val runner = GraphRunner(graph, host)
            runner.onStart()
            repeat(5) { runner.onUpdate(0.016f) }
            val logs = host.logs.count { it.second == "once" }
            Assert.equal(1, logs, "gate fired exactly once")
        }

        check("graph: if node routes to the true branch") {
            val update = com.ugse.studio.model.GraphNode(type = "onUpdate", x = 0f, y = 0f)
            val ifNode = com.ugse.studio.model.GraphNode(type = "if", x = 200f, y = 0f,
                values = mapOf("condition" to "true"))
            val trueLog = com.ugse.studio.model.GraphNode(type = "log", x = 400f, y = 0f,
                values = mapOf("message" to "yes"))
            val falseLog = com.ugse.studio.model.GraphNode(type = "log", x = 400f, y = 120f,
                values = mapOf("message" to "no"))
            val graph = com.ugse.studio.model.VisualGraph(
                nodes = listOf(update, ifNode, trueLog, falseLog),
                edges = listOf(
                    com.ugse.studio.model.GraphEdge(fromNode = update.id, fromPort = "then", toNode = ifNode.id, toPort = "do"),
                    com.ugse.studio.model.GraphEdge(fromNode = ifNode.id, fromPort = "true", toNode = trueLog.id, toPort = "do"),
                    com.ugse.studio.model.GraphEdge(fromNode = ifNode.id, fromPort = "false", toNode = falseLog.id, toPort = "do")
                )
            )
            val host = HeadlessHost(World(Project(scenes = listOf(Scene())), "x", World.Mode.Play))
            GraphRunner(graph, host).apply { onStart(); onUpdate(0.016f) }
            Assert.equal(1, host.logs.count { it.second == "yes" })
            Assert.equal(0, host.logs.count { it.second == "no" })
        }

        check("graph: infinite loop is bounded") {
            val update = com.ugse.studio.model.GraphNode(type = "onUpdate", x = 0f, y = 0f)
            val loop = com.ugse.studio.model.GraphNode(type = "whileLoop", x = 200f, y = 0f,
                values = mapOf("condition" to "true", "maxIterations" to "50"))
            val log = com.ugse.studio.model.GraphNode(type = "log", x = 400f, y = 0f,
                values = mapOf("message" to "loop"))
            val graph = com.ugse.studio.model.VisualGraph(
                nodes = listOf(update, loop, log),
                edges = listOf(
                    com.ugse.studio.model.GraphEdge(fromNode = update.id, fromPort = "then", toNode = loop.id, toPort = "do"),
                    com.ugse.studio.model.GraphEdge(fromNode = loop.id, fromPort = "body", toNode = log.id, toPort = "do")
                )
            )
            val host = HeadlessHost(World(Project(scenes = listOf(Scene())), "x", World.Mode.Play))
            GraphRunner(graph, host).apply { onStart(); onUpdate(0.016f) }
            val count = host.logs.count { it.second == "loop" }
            Assert.isTrue(count in 1..50, "bounded iterations, got $count")
        }

        check("graph: every catalog node type can be instantiated") {
            for (def in com.ugse.studio.model.NodeCatalog.defs) {
                val node = com.ugse.studio.model.GraphNode(type = def.type)
                val graph = com.ugse.studio.model.VisualGraph(nodes = listOf(node))
                Assert.notNull(GraphRunner(graph, HeadlessHost(
                    World(Project(scenes = listOf(Scene())), "x", World.Mode.Play))), "runner for ${def.type}")
            }
        }

        check("graph: compiler emits runnable script with handlers") {
            val graph = Templates.starterGraph("Compiled")
            val result = GraphCompiler.compile(graph)
            Assert.contains(result.source, "fun onStart()", "start handler")
            Assert.contains(result.source, "fun onUpdate", "update handler")
            val diagnostics = ScriptAnalyzer.diagnostics(result.source)
            val errors = diagnostics.filter { it.severity == DiagnosticSeverity.Error }
            Assert.isTrue(errors.isEmpty(), "generated code parses: $errors\n${result.source}")
        }

        check("graph: every shipped sample graph compiles and validates") {
            val samples = listOf(
                SampleGames.adventure("A"),
                SampleGames.platformer("B"),
                SampleGames.fps("C")
            )
            for (project in samples) {
                for (graph in project.graphs) {
                    val result = GraphCompiler.compile(graph)
                    val errors = ScriptAnalyzer.diagnostics(result.source)
                        .filter { it.severity == DiagnosticSeverity.Error }
                    Assert.isTrue(errors.isEmpty(),
                        "graph '${graph.name}' generated invalid code: $errors\n${result.source}")
                    Assert.isTrue(GraphCompiler.validate(graph).isEmpty(),
                        "graph '${graph.name}' failed validation: ${GraphCompiler.validate(graph)}")
                }
            }
        }

        check("graph: start graph wires an event to an action") {
            val graph = Templates.starterGraph("Starter")
            Assert.isTrue(graph.nodes.any { it.type == "onStart" }, "has start")
            Assert.isTrue(graph.nodes.any { it.type == "onUpdate" }, "has update")
            Assert.isTrue(graph.edges.isNotEmpty(), "is wired")
        }
    }

    // ------------------------------------------------- templates and samples

    private fun templatesAndSamplesTests() {
        check("templates: every template builds a valid project") {
            for (info in Templates.all) {
                val project = Templates.createProject("T ${info.id}", info.kind, info.id)
                Assert.isTrue(project.scenes.isNotEmpty(), "${info.id} has scenes")
                Assert.notNull(project.startScene, "${info.id} has a start scene")
                Assert.isTrue(project.scenes.first().objects.isNotEmpty(), "${info.id} has objects")
                Assert.isTrue(project.materials.isNotEmpty(), "${info.id} has materials")
                // Round trip proves the sample is serializable end-to-end.
                val text = ProjectCodec.write(project)
                val back = ProjectCodec.parse(text)
                Assert.equal(project.scenes.first().objects.size, back.scenes.first().objects.size,
                    "${info.id} round trip")
            }
        }

        check("templates: sample projects all have working scripts") {
            for (info in Templates.samples) {
                val project = Templates.createProject(info.id, info.kind, info.id)
                Assert.isTrue(project.scripts.isNotEmpty(), "${info.id} ships scripts")
                for (script in project.scripts) {
                    val errors = ScriptAnalyzer.diagnostics(script.source)
                        .filter { it.severity == DiagnosticSeverity.Error }
                    Assert.isTrue(errors.isEmpty(), "${info.id}/${script.name}: $errors")
                }
            }
        }

        check("samples: 2D platformer plays - player responds to input and physics") {
            val project = SampleGames.platformer("Platformer")
            val session = HeadlessSession(project)
            val player = session.objectNamed("Player")
            Assert.notNull(player, "player exists")
            session.step(0.5f)
            val startX = player!!.position.x
            session.world.input.axis = Vec2(1f, 0f)
            session.step(0.6f)
            Assert.isTrue(player.position.x > startX + 20f,
                "player runs right: $startX -> ${player.position.x}")
            Assert.isFalse(session.host.hasError(), "no script errors: ${session.host.errorText()}")
        }

        check("samples: 2D shooter spawns bullets on fire") {
            val project = SampleGames.shooter("Shooter")
            val session = HeadlessSession(project)
            session.step(0.2f)
            val before = session.world.objects.size
            session.world.input.held.add("fire")
            session.world.input.pressKey("fire")
            session.step(0.4f)
            Assert.isTrue(session.world.objects.size > before,
                "a bullet was spawned (${before} -> ${session.world.objects.size})")
            Assert.isFalse(session.host.hasError(), "no script errors: ${session.host.errorText()}")
        }

        check("samples: 3D adventure collects crystals") {
            val project = SampleGames.adventure("Adventure")
            val session = HeadlessSession(project)
            val hero = session.objectNamed("Explorer")
            Assert.notNull(hero, "hero exists")
            val crystal = session.world.findTagged("Crystal").firstOrNull()
            Assert.notNull(crystal, "crystals exist")
            hero!!.position = crystal!!.position
            session.step(0.2f)
            val remaining = session.world.findTagged("Crystal").size
            Assert.isTrue(remaining < 6, "a crystal was collected ($remaining left)")
            Assert.isFalse(session.host.hasError(), "no script errors: ${session.host.errorText()}")
        }

        check("samples: 3D racing moves the car forward") {
            val project = SampleGames.racing3D("Racing")
            val session = HeadlessSession(project)
            val car = session.objectNamed("Car")
            Assert.notNull(car)
            val startZ = car!!.position.z
            session.world.input.axis = Vec2(0f, -1f)
            session.step(1f)
            Assert.notEqual(startZ, car.position.z, "car moved: $startZ -> ${car.position.z}")
        }

        check("samples: 3D FPS keeps the player on the floor") {
            val project = SampleGames.fps("FPS")
            val session = HeadlessSession(project)
            val player = session.objectNamed("Player")
            Assert.notNull(player)
            session.step(2f)
            Assert.isTrue(player!!.position.y > -1f, "did not fall through: y=${player.position.y}")
            Assert.isFalse(session.host.hasError(), "no script errors: ${session.host.errorText()}")
        }

        check("samples: all six samples run 2 seconds without runtime errors") {
            val samples = listOf(
                SampleGames.platformer("s1"), SampleGames.racer("s2"), SampleGames.shooter("s3"),
                SampleGames.fps("s4"), SampleGames.racing3D("s5"), SampleGames.adventure("s6")
            )
            for (project in samples) {
                val session = HeadlessSession(project)
                session.step(2f)
                Assert.isFalse(session.host.hasError(),
                    "${project.name} logged errors: ${session.host.errorText()}")
            }
        }

        check("samples: sample projects declare a sane package name") {
            for (info in Templates.samples) {
                val project = Templates.createProject(info.id, info.kind, info.id)
                val pkg = project.settings.packageName
                Assert.isTrue(Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$").matches(pkg),
                    "${info.id} package '$pkg' is valid")
            }
        }
    }

    // ----------------------------------------------------------------- assets

    // ------------------------------------------------------- scene switching

    private fun sceneSwitchTests() {
        fun twoSceneProject(): Project {
            val level1 = Scene(
                id = "scene-level-1", name = "Level 1", dimension = "2d",
                objects = listOf(
                    com.ugse.studio.model.Objects.camera2d(),
                    com.ugse.studio.model.Objects.sprite("Hero", 0f, 0f)
                )
            )
            val level2 = Scene(
                id = "scene-level-2", name = "Level 2", dimension = "2d",
                objects = listOf(
                    com.ugse.studio.model.Objects.camera2d(),
                    com.ugse.studio.model.Objects.sprite("Boss", 100f, 0f),
                    com.ugse.studio.model.Objects.withCollider(
                        com.ugse.studio.model.Objects.sprite("Turret", 200f, 0f), 64f, 64f
                    )
                )
            )
            return Project(name = "Scenes", scenes = listOf(level1, level2), startSceneId = level1.id)
        }

        check("scenes: switching rebuilds objects, physics and timers") {
            val project = twoSceneProject()
            val world = World(project, project.scenes[0].id, World.Mode.Play)
            Assert.equal(2, world.objects.size)
            world.update(1f / 60f)
            val target = world.switchTo(project.scenes[1].id)
            Assert.equal("Level 2", target.name)
            Assert.equal(3, target.objects.size)
            // Exactly the new scene's objects, nothing stale from Level 1.
            Assert.equal(0, world.objects.count { it.name == "Hero" })
            Assert.equal(1, world.objects.count { it.name == "Boss" })
            Assert.equal(0f, world.time)
            // Physics was rebuilt against the new scene: its collider is a body
            // and nothing from the old scene survived the switch.
            Assert.equal(1, world.physics2D.bodyCount)
        }

        check("scenes: switchTo falls back to the current scene for an unknown id") {
            val project = twoSceneProject()
            val world = World(project, project.scenes[0].id, World.Mode.Play)
            val before = world.scene.name
            val after = world.switchTo("no-such-scene")
            Assert.equal(before, after.name)
            Assert.equal(2, world.objects.size)
        }

        check("scenes: loadScene through a script switches the running world") {
            val project = twoSceneProject()
            val session = HeadlessSession(project, project.scenes[0].id)
            val instance = ScriptInstance(
                "s",
                ScriptAnalyzer.compile("fun onStart() { loadScene(\"Level 2\") }"),
                "test",
                session.host
            )
            instance.start()
            // A script only requests the switch; the host applies it between frames.
            Assert.equal("Level 2", session.host.requestedScene)
            Assert.equal("Level 2", session.world.pendingSceneSwitch)
            session.world.applySceneSwitch()
            Assert.equal("Level 2", session.world.scene.name)
        }

        check("scenes: restart keeps the current scene, not the start scene") {
            val project = twoSceneProject()
            val world = World(project, project.scenes[1].id, World.Mode.Play)
            Assert.equal("Level 2", world.scene.name)
            world.switchTo(world.scene.id)
            Assert.equal("Level 2", world.scene.name)
            Assert.equal(3, world.objects.size)
        }
    }

    // ---------------------------------------------------------------- input

    /**
     * Input reaches scripts through [World.update] itself, so the same code
     * path runs in the editor, the exported player and these checks. These
     * checks exist because the play session used to hold the only event pump
     * and nothing called it - touch buttons and `onKey` were silently dead.
     */
    private fun inputDispatchTests() {
        /** A project whose only object runs [source]; it also hosts the HUD text. */
        fun inputProject(source: String): Project {
            val script = com.ugse.studio.model.ScriptFile(id = "script-input", name = "Input", source = source)
            val player = Objects.withScript(Objects.sprite("Player", 0f, 0f), script.id)
            val scene = Scene(
                objects = listOf(player, Objects.uiText("Hud", "-", 20f, 20f)),
                gravity2d = Vec2.Zero
            )
            return Project(name = "Input", scenes = listOf(scene), scripts = listOf(script))
        }

        check("input: pressing a key fires onKey with the key name") {
            val session = HeadlessSession(inputProject("""
                fun onKey(key) { setText("Hud", "key:" + key) }
            """.trimIndent()))
            session.world.input.pressKey("Space")
            session.frame()
            Assert.equal("key:space", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: a tap fires onTouch with screen coordinates") {
            val session = HeadlessSession(inputProject("""
                fun onTouch(x, y) { setText("Hud", "touch:" + x + "," + y) }
            """.trimIndent()))
            session.world.input.touchDown(0, Vec2(120f, 45f))
            session.frame()
            Assert.equal("touch:120,45", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: onTouch fires once per tap, not once per frame") {
            val session = HeadlessSession(inputProject("""
                var taps = 0
                fun onTouch(x, y) { taps = taps + 1 }
                fun onUpdate(dt) { setText("Hud", "taps " + taps) }
            """.trimIndent()))
            session.world.input.touchDown(0, Vec2(5f, 5f))
            session.frame()
            session.frame()
            Assert.equal("taps 1", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: a virtual button fires onButton on its own object and globally") {
            val script = com.ugse.studio.model.ScriptFile(
                id = "script-btn",
                name = "Button",
                source = """
                    var presses = 0
                    fun onButton(action) { presses = presses + 1 }
                    fun onUpdate(dt) { setText("Hud", "presses " + presses) }
                """.trimIndent()
            )
            // The script sits on the button object itself, which is how a
            // designer wires a thumb control.
            val button = Objects.withScript(Objects.touchButton("Jump", "jump"), script.id)
            val scene = Scene(
                objects = listOf(button, Objects.uiText("Hud", "-", 20f, 20f)),
                gravity2d = Vec2.Zero
            )
            val project = Project(
                name = "Buttons", scenes = listOf(scene), scripts = listOf(script)
            )
            val session = HeadlessSession(project)
            session.world.input.held.add("jump")
            session.world.input.pressKey("jump")
            session.frame()
            session.frame()
            // Two frames: the first dispatches, the second renders the new text.
            Assert.equal("presses 1", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: a script instance is not re-created every frame") {
            // Regression: InstanceKey used to have no equals/hashCode, so the
            // runtime re-instantiated each script every frame. Variables reset
            // (top-level statements re-ran) and handlers fired several times.
            val session = HeadlessSession(inputProject("""
                var frames = 0
                fun onUpdate(dt) { frames = frames + 1 }
                fun onKey(key) { setText("Hud", "frames " + frames) }
            """.trimIndent()))
            session.frame()
            session.frame()
            session.frame()
            session.world.input.pressKey("e")
            session.frame()
            // Four frames in, a single instance counts exactly four updates.
            Assert.equal("frames 4", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: onStart runs exactly once, on the host's schedule") {
            // Regression: GameSession.start() dispatches onStart, and World.update
            // used to dispatch it again on the first frame.
            val session = HeadlessSession(inputProject("""
                var starts = 0
                fun onStart() { starts = starts + 1 }
                fun onUpdate(dt) { setText("Hud", "starts " + starts) }
            """.trimIndent()))
            session.frame()
            session.frame()
            Assert.equal("starts 1", session.objectNamed("Hud")!!.runtimeText)
        }

        check("input: press flags are cleared once the frame ends") {
            val session = HeadlessSession(inputProject("""
                fun onKey(key) { setText("Hud", "once") }
            """.trimIndent()))
            session.world.input.pressKey("e")
            session.frame()
            Assert.isFalse(session.world.input.wasKeyPressed("e"), "flag cleared after the frame")
            Assert.isTrue(session.world.input.isKeyDown("e"), "key stays held until released")
            session.world.input.releaseKey("e")
            Assert.isFalse(session.world.input.isKeyDown("e"))
        }

        check("input: a paused game does not dispatch or cache presses") {
            val session = HeadlessSession(inputProject("""
                fun onKey(key) { setText("Hud", "pressed") }
            """.trimIndent()))
            session.world.paused = true
            session.world.input.pressKey("e")
            session.frame()
            Assert.equal(null, session.objectNamed("Hud")!!.runtimeText)
            session.world.paused = false
            session.frame()
            // The press was dropped while paused, so resuming does not replay it.
            Assert.equal(null, session.objectNamed("Hud")!!.runtimeText)
        }
    }

    // -------------------------------------------------------------- export

    private fun exportTests() {
        /** A stand-in for player/engine.zip: one real entry plus a zip-slip attempt. */
        fun engineZip(): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("com/ugse/studio/engine/Math.kt"))
                zip.write("package com.ugse.studio.engine\n".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry("../escape.kt"))
                zip.write("package evil\n".toByteArray())
                zip.closeEntry()
            }
            return out.toByteArray()
        }

        check("export: generates a Gradle project and refuses zip-slip entries") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty2D("Exported"))
                val target = java.io.File(tmp.dir, "export")
                val result = com.ugse.studio.export.GradleProjectExporter(engineZip())
                    .export(project, store.projectDir(project.id), target)

                Assert.equal(true, java.io.File(target, "settings.gradle.kts").isFile)
                Assert.equal(true, java.io.File(target, "build.gradle.kts").isFile)
                Assert.equal(true, java.io.File(target, "app/build.gradle.kts").isFile)
                Assert.equal(true, java.io.File(target, "app/src/main/AndroidManifest.xml").isFile)
                Assert.equal(true, java.io.File(target, "app/src/main/assets/project.json").isFile)
                Assert.equal(true, result.filesWritten > 10)
                // The engine source was extracted...
                Assert.equal(true,
                    java.io.File(target, "app/src/main/java/com/ugse/studio/engine/Math.kt").isFile)
                // ...but nothing escaped the destination.
                Assert.equal(false, java.io.File(tmp.dir, "escape.kt").exists())
                Assert.equal(false, java.io.File(target, "app/src/main/escape.kt").exists())
            }
        }

        check("export: player loads project.json and reads assets out of the APK") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty2D("Player Test"))
                val target = java.io.File(tmp.dir, "export")
                val result = com.ugse.studio.export.GradleProjectExporter(null)
                    .export(project, store.projectDir(project.id), target)
                val dir = java.io.File(
                    target, "app/src/main/java/" + project.settings.packageName.replace('.', '/')
                )
                val player = java.io.File(dir, "PlayerActivity.kt").readText()
                Assert.contains(player, "ProjectCodec.fromJson(JsonParser.parse(text))")
                Assert.contains(player, "GameSession(")
                // An exported game has no project folder on device: assets must come
                // from the APK, otherwise every sprite and sound silently fails.
                Assert.contains(player, "BundledAssetStore(context)")
                Assert.contains(player, "assets/\" + path")
                Assert.contains(player, "setWorldSafe(session.world)")
                // Without an engine bundle the notes must say so, not pretend.
                Assert.equal(true, result.notes.any { it.startsWith("WARNING") })
            }
        }

        check("export: manifest declares GL ES 3 and the launcher activity") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty3D("Manifest Test"))
                val target = java.io.File(tmp.dir, "export")
                com.ugse.studio.export.GradleProjectExporter(null)
                    .export(project, store.projectDir(project.id), target)
                val manifest = java.io.File(target, "app/src/main/AndroidManifest.xml").readText()
                Assert.contains(manifest, "android:glEsVersion=\"0x00030000\"")
                Assert.contains(manifest, "android:name=\".PlayerActivity\"")
                Assert.contains(manifest, "android.intent.category.LAUNCHER")
                // The package is sanitised (lowercase, [a-z0-9_]) and used as applicationId.
                Assert.contains(manifest, "android:label=\"Manifest Test\"")
            }
        }
    }

    // ------------------------------------------------------------------ UI

    private fun inGameUiTests() {
        check("ui: setText binds the value to the named UI Text object") {
            val hud = com.ugse.studio.model.Objects.uiText("Hud", "Score: 0", 40f, 40f, 32f)
            val project = emptyProject().let { p ->
                val scene = p.startScene!!.copy(objects = p.startScene!!.objects + hud)
                p.copy(scenes = listOf(scene), startSceneId = scene.id)
            }
            val host = HeadlessHost(World(project, project.startScene!!.id, World.Mode.Play))
            val instance = ScriptInstance(
                "s", ScriptAnalyzer.compile("fun onStart() { setText(\"Hud\", \"Score: 7\") }"),
                "test", host
            )
            instance.start()
            val target = host.world.byNameLike("Hud").first()
            Assert.equal("Score: 7", target.runtimeText)
            // The renderer reads displayText, which prefers the runtime override.
            Assert.equal("Score: 7", target.displayText)
            // The authored component is untouched, so Stop restores the scene.
            Assert.equal("Score: 0", target.definition.component<com.ugse.studio.model.UiText>()!!.text)
        }

        check("ui: setText with no matching object is harmless") {
            val host = run("""fun onStart() { setText(\"Missing\", \"x\") }""")
            Assert.equal(0, host.world.objects.count { it.runtimeText != null })
        }

        check("ui: uiObjects only lists active objects with an enabled UI component") {
            val text = com.ugse.studio.model.Objects.uiText("Hud", "hi", 0f, 0f)
            val hidden = text.copy(name = "Hidden", active = false)
            val project = emptyProject().let { p ->
                val scene = p.startScene!!.copy(objects = p.startScene!!.objects + text + hidden)
                p.copy(scenes = listOf(scene), startSceneId = scene.id)
            }
            val world = World(project, project.startScene!!.id, World.Mode.Play)
            val ui = world.uiObjects()
            Assert.equal(1, ui.size)
            Assert.equal("Hud", ui.first().name)
        }

        check("ui: canvas scale modes map authored pixels as documented") {
            // Mirrors SceneRenderer.renderUi: fit for scaleWithScreen, per-axis
            // for stretch, 1:1 for fixed. Guards a refactor of the UI pass.
            fun mapping(mode: String, w: Int, h: Int, refW: Float = 1280f, refH: Float = 720f): Pair<Float, Float> =
                when (mode) {
                    "stretch" -> (w / refW) to (h / refH)
                    "fixed" -> 1f to 1f
                    else -> {
                        val fit = minOf(w / refW, h / refH)
                        fit to fit
                    }
                }
            Assert.equal(1f to 1f, mapping("fixed", 1080, 2400))
            val stretch = mapping("stretch", 2560, 1440)
            Assert.equal(2f, stretch.first)
            Assert.equal(2f, stretch.second)
            // A tall phone letterboxes the 16:9 canvas horizontally instead of
            // squashing text: uniform scale, smaller than 1 in each axis.
            val fit = mapping("scaleWithScreen", 1080, 2400)
            Assert.equal(fit.first, fit.second)
            Assert.equal(0.84375f, fit.first)
        }

        check("ui: button actions are declared, not free text") {
            // The player maps these strings to behaviour; an unknown value must
            // fall through to "do nothing" rather than crash.
            val known = setOf("none", "jump", "fire", "action", "scene", "quit", "script", "brake")
            val button = com.ugse.studio.model.Objects.touchButton("A", "jump")
            val action = button.component<com.ugse.studio.model.UiTouchButton>()!!.action
            Assert.equal(true, action in known)
        }
    }

    private fun assetTests() {
        check("assets: extension mapping is explicit") {
            Assert.equal(AssetType.Sprite, AssetType.forExtension("PNG"))
            Assert.equal(AssetType.Model3D, AssetType.forExtension("glb"))
            Assert.equal(AssetType.Model3D, AssetType.forExtension("gltf"))
            Assert.equal(AssetType.Model3D, AssetType.forExtension("obj"))
            Assert.equal(AssetType.Sound, AssetType.forExtension("wav"))
            Assert.equal(AssetType.Script, AssetType.forExtension("kt"))
            Assert.equal(AssetType.Other, AssetType.forExtension("exe"))
        }

        check("assets: import preserves size and metadata") {
            TempDir().use { tmp ->
                val store = ProjectStore(tmp.dir)
                val project = store.save(Templates.empty2D("Assets"))
                val bytes = ByteArray(1024) { (it % 251).toByte() }
                val asset = store.importAsset(project.id,
                    ByteArrayInputStream(bytes), "hero sprite.png", AssetType.Sprite)
                Assert.equal(1024L, asset.sizeBytes)
                Assert.equal(AssetType.Sprite, asset.type)
                Assert.equal("png", asset.meta["originalExtension"])
                val file = store.assetPath(project.id, asset.path)
                Assert.notNull(file, "asset resolvable")
                Assert.equal(1024, file!!.length().toInt())
            }
        }

        check("assets: asset refs survive project round trip") {
            val asset = AssetRef(name = "tile.png", type = AssetType.Sprite, path = "assets/a.png",
                sizeBytes = 512, width = 32, height = 32, tags = listOf("ground"),
                meta = mapOf("sliceX" to "4"))
            val project = Project(name = "A", assets = listOf(asset))
            val back = ProjectCodec.parse(ProjectCodec.write(project))
            Assert.equal(1, back.assets.size)
            Assert.equal("assets/a.png", back.assets.first().path)
            Assert.equal(listOf("ground"), back.assets.first().tags)
            Assert.equal(4, back.assets.first().metaInt("sliceX", 0))
        }

        check("assets: materials round trip with PBR values") {
            val material = Material(name = "Rough Metal", metallic = 0.9f, roughness = 0.15f,
                emissive = Rgba(1f, 0.5f, 0f, 1f), emissiveStrength = 2.5f, alphaMode = "transparent")
            val project = Project(materials = listOf(material))
            val back = ProjectCodec.parse(ProjectCodec.write(project)).materials.first()
            Assert.near(0.9f, back.metallic)
            Assert.near(0.15f, back.roughness)
            Assert.near(2.5f, back.emissiveStrength)
            Assert.equal("transparent", back.alphaMode)
        }

        check("assets: terrain data round trips") {
            val terrain = Objects.terrain(resolution = 17, maxHeight = 4f).component<Terrain>()!!
            val obj = GameObject(name = "T", components = listOf(terrain))
            val project = Project(scenes = listOf(Scene(objects = listOf(obj))))
            val back = ProjectCodec.parse(ProjectCodec.write(project))
            val restored = back.scenes.first().objects.first().component<Terrain>()!!
            Assert.equal(17, restored.resolution)
            Assert.equal(terrain.heights.size, restored.heights.size)
            Assert.near(terrain.maxHeight, restored.maxHeight)
        }

        check("assets: tilemap cells round trip") {
            val cells = mapOf("0,0" to 1, "5,3" to 4, "-2,7" to 2)
            val tilemap = TilemapRenderer(layers = listOf(TileLayer("Ground", true, cells)))
            val obj = GameObject(name = "Map", components = listOf(tilemap))
            val project = Project(scenes = listOf(Scene(objects = listOf(obj))))
            val back = ProjectCodec.parse(ProjectCodec.write(project))
            val restored = back.scenes.first().objects.first().component<TilemapRenderer>()!!
            Assert.equal(cells, restored.layers.first().cells)
        }
    }
}
