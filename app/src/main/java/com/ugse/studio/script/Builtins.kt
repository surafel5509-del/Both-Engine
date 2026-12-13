package com.ugse.studio.script

import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.Ray
import com.ugse.studio.model.AudioSource
import com.ugse.studio.model.UiText
import com.ugse.studio.model.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.round
import kotlin.math.sqrt

/**
 * The scripting API surface. Every function listed here is implemented and
 * documented in docs/SCRIPTING.md; a unit test asserts that the documented list
 * and the implemented list stay in sync.
 */
object Builtins {

    /** name -> (min args, max args); -1 max means variadic. */
    val functionArities: Map<String, Pair<Int, Int>> = mapOf(
        // logging / debugging
        "print" to (1 to -1),
        "log" to (1 to -1),
        "warn" to (1 to -1),
        // math
        "abs" to (1 to 1), "min" to (2 to 2), "max" to (2 to 2), "clamp" to (3 to 3),
        "floor" to (1 to 1), "ceil" to (1 to 1), "round" to (1 to 1), "sqrt" to (1 to 1),
        "pow" to (2 to 2), "sin" to (1 to 1), "cos" to (1 to 1), "tan" to (1 to 1),
        "atan2" to (2 to 2), "lerp" to (3 to 3), "random" to (0 to 2), "randomInt" to (2 to 2),
        "sign" to (1 to 1), "distance" to (2 to 2), "deg2rad" to (1 to 1), "rad2deg" to (1 to 1),
        // time
        "deltaTime" to (0 to 0), "time" to (0 to 0), "frameCount" to (0 to 0),
        // objects
        "find" to (1 to 1), "findTag" to (1 to 1), "findAll" to (1 to 1),
        "spawn" to (2 to 4), "destroy" to (0 to 1), "setPosition" to (2 to 4),
        "getPosition" to (0 to 1), "setRotation" to (2 to 4), "setScale" to (2 to 4),
        "translate" to (2 to 4), "lookAt" to (1 to 1),
        "setTag" to (1 to 2), "setActive" to (1 to 2), "setVisible" to (1 to 2),
        "setState" to (2 to 3), "getState" to (1 to 2),
        // physics
        "applyForce" to (2 to 4), "setVelocity" to (2 to 4), "getVelocity" to (0 to 1),
        "jump" to (0 to 1), "moveAxis" to (1 to 2), "isGrounded" to (0 to 1),
        "raycast" to (2 to 3),
        // input
        "axis" to (0 to 1), "keyDown" to (1 to 1), "keyPressed" to (1 to 1),
        "touchDown" to (0 to 0), "touchCount" to (0 to 0), "buttonHeld" to (1 to 1),
        // audio
        "playSound" to (1 to 2), "playMusic" to (1 to 2), "stopAudio" to (0 to 1),
        // animation / scenes / ui
        "playAnimation" to (1 to 2), "stopAnimation" to (0 to 1),
        "loadScene" to (1 to 1), "restartScene" to (0 to 0), "quit" to (0 to 0),
        "setText" to (2 to 2), "haptic" to (0 to 1), "screenShake" to (0 to 2),
        "particles" to (0 to 2)
    )

    private val builtinNames = functionArities.keys

    fun isBuiltin(name: String) = name in builtinNames

    fun invoke(
        name: String,
        args: List<Value>,
        host: ScriptHost,
        line: Int,
        column: Int,
        interp: ScriptInstance
    ): Value = invokeWith(name, args, host, host.selfObject(), line, column, interp)

    /**
     * Same as [invoke] but with an explicit `self`. Object methods
     * (`cam.setRotation(...)`) reuse the global implementations with the receiver
     * as `self`, so behaviour can never drift between the two call styles.
     */
    fun invokeWith(
        name: String,
        args: List<Value>,
        host: ScriptHost,
        self: ObjectRuntime?,
        line: Int,
        column: Int,
        interp: ScriptInstance
    ): Value {
        val world = host.world
        fun a(i: Int): Value = args.getOrNull(i) ?: Value.Null
        fun f(i: Int): Float = a(i).asFloat()
        fun s(i: Int): String = a(i).asString()
        fun selfOrArg(i: Int): ObjectRuntime? {
            if (args.size > i && a(i) is Value.Obj) return (a(i) as Value.Obj).runtime
            if (args.size > i && a(i) is Value.Str) {
                val n = a(i).asString()
                return world.find(n) ?: world.byId(n)
            }
            return self
        }

        return when (name) {
            "print", "log" -> { host.log("log", args.joinToString(" ") { it.asString() }); Value.Null }
            "warn" -> { host.log("warn", args.joinToString(" ") { it.asString() }); Value.Null }

            "abs" -> Value.of(abs(a(0).asDouble()))
            "min" -> Value.of(kotlin.math.min(a(0).asDouble(), a(1).asDouble()))
            "max" -> Value.of(kotlin.math.max(a(0).asDouble(), a(1).asDouble()))
            "clamp" -> Value.of(Numbers.clamp(a(0).asDouble(), a(1).asDouble(), a(2).asDouble()))
            "floor" -> Value.of(floor(a(0).asDouble()))
            "ceil" -> Value.of(ceil(a(0).asDouble()))
            "round" -> Value.of(round(a(0).asDouble()))
            "sqrt" -> Value.of(Numbers.sqrtSafe(a(0).asDouble()))
            "pow" -> Value.of(Numbers.pow(a(0).asDouble(), a(1).asDouble()))
            "sin" -> Value.of(Numbers.sinDeg(a(0).asDouble()))
            "cos" -> Value.of(Numbers.cosDeg(a(0).asDouble()))
            "tan" -> Value.of(Numbers.tanDeg(a(0).asDouble()))
            "atan2" -> Value.of(Math.toDegrees(atan2(a(0).asDouble(), a(1).asDouble())))
            "lerp" -> Value.of(a(0).asDouble() + (a(1).asDouble() - a(0).asDouble()) * a(2).asDouble())
            "random" -> {
                val lo = if (args.isNotEmpty()) a(0).asDouble() else 0.0
                val hi = if (args.size > 1) a(1).asDouble() else 1.0
                Value.of(lo + world.random.nextDouble() * (hi - lo))
            }
            "randomInt" -> {
                val lo = a(0).asInt(); val hi = a(1).asInt()
                if (hi <= lo) Value.of(lo.toDouble())
                else Value.of((lo + world.random.nextInt(hi - lo + 1)).toDouble())
            }
            "sign" -> Value.of(when { a(0).asDouble() > 0 -> 1.0; a(0).asDouble() < 0 -> -1.0; else -> 0.0 })
            "distance" -> {
                val p = a(0).vec3OrSelf()
                val q = a(1).vec3OrSelf()
                Value.of(p.distanceTo(q).toDouble())
            }
            "deg2rad" -> Value.of(Math.toRadians(a(0).asDouble()))
            "rad2deg" -> Value.of(Math.toDegrees(a(0).asDouble()))

            "deltaTime" -> Value.of(lastDelta.toDouble())
            "time" -> Value.of(world.time.toDouble())
            "frameCount" -> Value.of(world.frame.toDouble())

            "find" -> Value.ofNullable(world.find(s(0)) ?: world.byId(s(0)))
            "findTag" -> Value.ofNullable(world.findTagged(s(0)).firstOrNull())
            "findAll" -> Value.ListV(world.byNameLike(s(0)).map { Value.Obj(it) }.toMutableList())
            "spawn" -> {
                val prefab = s(0)
                val x = if (args.size > 1) f(1) else 0f
                val y = if (args.size > 2) f(2) else 0f
                val z = if (args.size > 3) f(3) else 0f
                val template = world.projectSnapshot.scenes.flatMap { it.objects }
                    .firstOrNull { it.name == prefab }
                if (template == null) {
                    host.log("warn", "spawn(): no object named '$prefab' to use as a prefab")
                    Value.Null
                } else {
                    val copy = template.copy(
                        id = com.ugse.studio.model.Ids.next("spawned"),
                        parentId = null,
                        position = Vec3(x, y, z)
                    )
                    val rt = world.spawnImmediate(copy)
                    host.log("log", "spawned '$prefab'")
                    Value.ofNullable(rt)
                }
            }
            "destroy" -> {
                val target = selfOrArg(0)
                if (target != null) {
                    world.destroy(target.id)
                    if (target === self) {
                        interp.disabled = true
                        throw DestroyedException()
                    }
                }
                Value.Null
            }
            "setPosition" -> {
                val rt = selfOrArg(3) ?: return Value.Null
                val y = if (args.size > 1) f(1) else rt.position.y
                val z = if (args.size > 2) f(2) else rt.position.z
                rt.position = Vec3(f(0), y, z)
                Value.Null
            }
            "getPosition" -> {
                val rt = selfOrArg(0)
                if (rt == null) Value.Null
                else Value.ListV(mutableListOf(
                    Value.Num(rt.position.x.toDouble()),
                    Value.Num(rt.position.y.toDouble()),
                    Value.Num(rt.position.z.toDouble())
                ))
            }
            "setRotation" -> {
                val rt = selfOrArg(3) ?: return Value.Null
                rt.rotation = Vec3(f(0), if (args.size > 1) f(1) else rt.rotation.y, if (args.size > 2) f(2) else rt.rotation.z)
                Value.Null
            }
            "setScale" -> {
                val rt = selfOrArg(3) ?: return Value.Null
                rt.scale = Vec3(f(0), if (args.size > 1) f(1) else rt.scale.y, if (args.size > 2) f(2) else rt.scale.z)
                Value.Null
            }
            "translate" -> {
                val rt = selfOrArg(3) ?: return Value.Null
                rt.position = rt.position + Vec3(f(0), if (args.size > 1) f(1) else 0f, if (args.size > 2) f(2) else 0f)
                Value.Null
            }
            "lookAt" -> {
                val rt = self ?: return Value.Null
                val target = selfOrArg(0) ?: return Value.Null
                val d = target.position - rt.position
                val yaw = Math.toDegrees(atan2(-d.x.toDouble(), -d.z.toDouble())).toFloat()
                rt.rotation = Vec3(rt.rotation.x, yaw, rt.rotation.z)
                Value.Null
            }
            "setTag" -> {
                val rt = selfOrArg(1) ?: return Value.Null
                tagOverrides[rt.id] = s(0)
                Value.Null
            }
            "setActive" -> {
                val rt = selfOrArg(1) ?: return Value.Null
                rt.active = if (args.isNotEmpty() && a(0) is Value.Bool) a(0).truthy() else true
                Value.Null
            }
            "setVisible" -> {
                val rt = selfOrArg(1) ?: return Value.Null
                rt.visible = if (args.isNotEmpty() && a(0) is Value.Bool) a(0).truthy() else true
                Value.Null
            }
            "setState" -> {
                val rt = selfOrArg(2) ?: return Value.Null
                val key = s(0)
                val v = a(1)
                if (v is Value.Str) rt.stateStrings[key] = v.value else rt.state[key] = v.asFloat()
                Value.Null
            }
            "getState" -> {
                val rt = selfOrArg(1) ?: return Value.Num(0.0)
                val key = s(0)
                (rt.stateStrings[key]?.let { Value.Str(it) } ?: Value.Num((rt.state[key] ?: 0f).toDouble()))
            }

            "applyForce" -> {
                val rt = self ?: return Value.Null
                rt.velocity = rt.velocity + Vec3(f(0), if (args.size > 1) f(1) else 0f, if (args.size > 2) f(2) else 0f)
                Value.Null
            }
            "setVelocity" -> {
                val rt = self ?: return Value.Null
                rt.velocity = Vec3(f(0), if (args.size > 1) f(1) else 0f, if (args.size > 2) f(2) else 0f)
                Value.Null
            }
            "getVelocity" -> {
                val rt = selfOrArg(0) ?: return Value.Null
                Value.ListV(mutableListOf(
                    Value.Num(rt.velocity.x.toDouble()),
                    Value.Num(rt.velocity.y.toDouble()),
                    Value.Num(rt.velocity.z.toDouble())
                ))
            }
            "jump" -> {
                val rt = self ?: return Value.Null
                val force = if (args.isNotEmpty()) f(0) else (rt.character2D()?.jumpVelocity ?: 6f)
                rt.velocity = Vec3(rt.velocity.x, -abs(force), rt.velocity.z)
                rt.grounded = false
                Value.Null
            }
            "moveAxis" -> {
                val rt = self ?: return Value.Null
                val speed = if (args.size > 1) f(1) else (rt.character2D()?.moveSpeed ?: 5f)
                val x = world.input.axis.x * speed
                rt.velocity = Vec3(x, rt.velocity.y, rt.velocity.z)
                Value.Null
            }
            "isGrounded" -> Value.Bool((selfOrArg(0) ?: self)?.grounded ?: false)
            "raycast" -> {
                val ox = f(0); val oy = if (args.size > 1) f(1) else 0f
                val dx = if (args.size > 2) f(2) else 0f
                val dy = if (args.size > 3) f(3) else 0f
                val maxDist = if (args.size > 4) f(4) else 1000f
                val dir = if (dx == 0f && dy == 0f) com.ugse.studio.model.Vec2(0f, 1f)
                else com.ugse.studio.model.Vec2(dx, dy)
                val hit = world.physics2D.raycast(com.ugse.studio.model.Vec2(ox, oy), dir, maxDist)
                    ?: world.physics3D.raycast(Ray(Vec3(ox, oy, 0f), Vec3(dx, dy, 0f).normalized()), maxDist)
                Value.ofNullable(hit?.first)
            }

            "axis" -> {
                val which = if (args.isNotEmpty()) s(0) else "horizontal"
                Value.of((if (which == "vertical") world.input.axis.y else world.input.axis.x).toDouble())
            }
            "keyDown" -> Value.Bool(world.input.isKeyDown(s(0)) || world.input.heldAction(s(0)))
            "keyPressed" -> Value.Bool(world.input.wasKeyPressed(s(0)))
            "touchDown" -> Value.Bool(world.input.touchesDown.isNotEmpty())
            "touchCount" -> Value.Num(world.input.touchesDown.size.toDouble())
            "buttonHeld" -> Value.Bool(world.input.heldAction(s(0)))

            "playSound" -> {
                val asset = host.resolveAsset(s(0))
                if (asset == null) {
                    host.log("warn", "playSound(): asset '${s(0)}' not found")
                } else {
                    host.playSound(asset, if (args.size > 1) f(1) else 1f, false)
                }
                Value.Null
            }
            "playMusic" -> {
                val asset = host.resolveAsset(s(0))
                if (asset == null) host.log("warn", "playMusic(): asset '${s(0)}' not found")
                else host.playSound(asset, if (args.size > 1) f(1) else 0.8f, true)
                Value.Null
            }
            "stopAudio" -> {
                host.stopAudio(if (args.isNotEmpty()) host.resolveAsset(s(0)) else null)
                Value.Null
            }

            "playAnimation" -> {
                val rt = self ?: return Value.Null
                val clip = world.projectSnapshot.clips.firstOrNull { it.name == s(0) || it.id == s(0) }
                if (clip == null) host.log("warn", "playAnimation(): clip '${s(0)}' not found")
                else world.animation.play(rt, clip.id, restart = args.size < 2 || a(1).truthy())
                Value.Null
            }
            "stopAnimation" -> { (selfOrArg(0) ?: self)?.let { world.animation.stop(it) }; Value.Null }

            "loadScene" -> { host.loadScene(s(0)); Value.Null }
            "restartScene" -> { host.restartScene(); Value.Null }
            "quit" -> { host.quitToMenu(); Value.Null }

            "setText" -> {
                // setText("Hud", "Score: 3") binds the string to the UI Text named
                // "Hud" in the scene, so the renderer draws the new value. The host
                // is also notified for host-side overlays.
                val targetName = s(0)
                val text = s(1)
                val target = host.world.byNameLike(targetName).firstOrNull()
                if (target != null) {
                    val uiText = target.definition.component<com.ugse.studio.model.UiText>()
                    if (uiText != null) target.runtimeText = text
                }
                host.requestText(targetName, text)
                Value.Null
            }
            "haptic" -> { host.haptic(if (args.isNotEmpty()) a(0).asInt() else 30); Value.Null }
            "screenShake" -> {
                host.setScreenShake(if (args.isNotEmpty()) f(0) else 0.4f, if (args.size > 1) f(1) else 0.3f)
                Value.Null
            }
            "particles" -> {
                val rt = selfOrArg(0) ?: self
                if (rt != null) world.particles2D.burst(rt, if (args.size > 1) a(1).asInt() else 24)
                Value.Null
            }

            else -> throw RuntimeScriptError("Unknown function '$name'", line, column)
        }
    }

    /** Methods callable on object values: `obj.getPosition()`, `self.setState(...)`. */
    fun objectMethod(
        rt: ObjectRuntime,
        method: String,
        args: List<Value>,
        host: ScriptHost,
        line: Int,
        column: Int,
        interp: ScriptInstance? = null
    ): Value {
        fun a(i: Int) = args.getOrNull(i) ?: Value.Null
        fun selfCall(): Value? {
            val instance = interp ?: return null
            if (method !in builtinNames) return null
            val (minArity, _) = functionArities[method] ?: return null
            if (args.size < minArity) return null
            return invokeWith(method, args, host, rt, line, column, instance)
        }
        return when (method) {
            "getPosition", "position" -> Value.ListV(mutableListOf(
                Value.Num(rt.position.x.toDouble()),
                Value.Num(rt.position.y.toDouble()),
                Value.Num(rt.position.z.toDouble())
            ))
            "setPosition" -> {
                rt.position = Vec3(a(0).asFloat(),
                    if (args.size > 1) a(1).asFloat() else rt.position.y,
                    if (args.size > 2) a(2).asFloat() else rt.position.z)
                Value.Null
            }
            "translate" -> { rt.position = rt.position + Vec3(a(0).asFloat(), a(1).asFloat(), a(2).asFloat()); Value.Null }
            "setRotation" -> {
                rt.rotation = Vec3(
                    if (args.isNotEmpty()) a(0).asFloat() else rt.rotation.x,
                    if (args.size > 1) a(1).asFloat() else rt.rotation.y,
                    if (args.size > 2) a(2).asFloat() else rt.rotation.z
                )
                Value.Null
            }
            "setScale" -> {
                rt.scale = Vec3(
                    if (args.isNotEmpty()) a(0).asFloat() else rt.scale.x,
                    if (args.size > 1) a(1).asFloat() else rt.scale.y,
                    if (args.size > 2) a(2).asFloat() else rt.scale.z
                )
                Value.Null
            }
            "setVelocity" -> {
                rt.velocity = Vec3(a(0).asFloat(),
                    if (args.size > 1) a(1).asFloat() else 0f,
                    if (args.size > 2) a(2).asFloat() else 0f)
                Value.Null
            }
            "getVelocity" -> Value.ListV(mutableListOf(
                Value.Num(rt.velocity.x.toDouble()), Value.Num(rt.velocity.y.toDouble()),
                Value.Num(rt.velocity.z.toDouble())
            ))
            "jump" -> {
                val force = if (args.isNotEmpty()) a(0).asFloat() else (rt.character2D()?.jumpVelocity ?: 6f)
                rt.velocity = Vec3(rt.velocity.x, -abs(force), rt.velocity.z)
                rt.grounded = false
                Value.Null
            }
            "distanceTo" -> {
                val other = (a(0) as? Value.Obj)?.runtime
                if (other == null) Value.Num(0.0)
                else Value.of(rt.position.distanceTo(other.position).toDouble())
            }
            "playAnimation" -> {
                val clip = host.world.projectSnapshot.clips.firstOrNull {
                    it.name == a(0).asString() || it.id == a(0).asString()
                }
                if (clip != null) host.world.animation.play(rt, clip.id)
                Value.Null
            }
            "destroy" -> { host.world.destroy(rt.id); Value.Null }
            "setState" -> {
                val key = a(0).asString()
                val v = a(1)
                if (v is Value.Str) rt.stateStrings[key] = v.value else rt.state[key] = v.asFloat()
                Value.Null
            }
            "getState" -> rt.stateStrings[a(0).asString()]?.let { Value.Str(it) }
                ?: Value.Num((rt.state[a(0).asString()] ?: 0f).toDouble())
            "set" -> {
                val key = a(0).asString()
                val v = a(1)
                when (key) {
                    "x" -> rt.position = Vec3(v.asFloat(), rt.position.y, rt.position.z)
                    "y" -> rt.position = Vec3(rt.position.x, v.asFloat(), rt.position.z)
                    "z" -> rt.position = Vec3(rt.position.x, rt.position.y, v.asFloat())
                    "rotation" -> {
                        val list = (v as? Value.ListV)?.items
                        if (list != null && list.size >= 3) {
                            rt.rotation = Vec3(list[0].asFloat(), list[1].asFloat(), list[2].asFloat())
                        } else throw RuntimeScriptError(
                            "rotation must be a list of 3 numbers, e.g. [pitch, yaw, roll]", line, column
                        )
                    }
                    "scale" -> {
                        val list = (v as? Value.ListV)?.items
                        if (list != null && list.size >= 3) {
                            rt.scale = Vec3(list[0].asFloat(), list[1].asFloat(), list[2].asFloat())
                        } else throw RuntimeScriptError(
                            "scale must be a list of 3 numbers", line, column
                        )
                    }
                    "active" -> rt.active = v.truthy()
                    "visible" -> rt.visible = v.truthy()
                    "tag" -> tagOverrides[rt.id] = v.asString()
                    else -> {
                        if (v is Value.Str) rt.stateStrings[key] = v.value else rt.state[key] = v.asFloat()
                    }
                }
                Value.Null
            }
            "isGrounded" -> Value.Bool(rt.grounded)
            "setVisible" -> { rt.visible = a(0).truthy(); Value.Null }
            "setActive" -> { rt.active = a(0).truthy(); Value.Null }
            "setTag" -> { tagOverrides[rt.id] = a(0).asString(); Value.Null }
            "particles" -> {
                host.world.particles2D.burst(rt, if (args.size > 1) a(1).asInt() else 24)
                Value.Null
            }
            "getChild" -> Value.Null
            else -> selfCall() ?: throw RuntimeScriptError("Object has no method '$method'", line, column)
        }
    }

    /** Tag overrides written by `setTag()`, applied by the world each frame. */
    val tagOverrides = HashMap<String, String>()

    /** Last frame delta, injected by the runtime host. */
    @Volatile
    var lastDelta: Float = 0f

    /** Human-readable list used by the code editor's API reference panel. */
    val reference: List<Triple<String, String, String>> = listOf(
        Triple("print(...)", "log values to the console", "print(\"score\", score)"),
        Triple("deltaTime()", "seconds since the previous frame", "x += 60 * deltaTime()"),
        Triple("time()", "seconds since the scene started", "if (time() > 10) loadScene(\"Win\")"),
        Triple("find(name)", "find an object by name", "var p = find(\"Player\")"),
        Triple("findTag(tag)", "first object with a tag", "var e = findTag(\"Enemy\")"),
        Triple("findAll(query)", "all objects whose name contains query", "var list = findAll(\"Coin\")"),
        Triple("setPosition(x, y, z?)", "move an object", "setPosition(120, 240)"),
        Triple("translate(dx, dy, dz?)", "offset an object", "translate(0, -2)"),
        Triple("setVelocity(x, y, z?)", "set physics velocity", "setVelocity(0, -8)"),
        Triple("jump(force?)", "character jump (2D, negative Y is up)", "jump(9)"),
        Triple("axis(name?)", "input axis -1..1 (horizontal/vertical)", "x += axis() * 90 * deltaTime()"),
        Triple("keyDown(key)", "true while a key/virtual button is held", "if (keyDown(\"jump\")) jump()"),
        Triple("spawn(name, x, y, z?)", "instantiate a copy of an object", "spawn(\"Bullet\", self.x, self.y)"),
        Triple("destroy(obj?)", "remove an object", "destroy(self)"),
        Triple("setText(object, text)", "update a UI text", "setText(\"Score\", \"Score: \" + score)"),
        Triple("playSound(name, volume?)", "play a one-shot sound", "playSound(\"coin\")"),
        Triple("playMusic(name, volume?)", "start looping music", "playMusic(\"theme\", 0.6)"),
        Triple("playAnimation(name)", "play an animation clip", "playAnimation(\"Run\")"),
        Triple("loadScene(name)", "switch scene by name or id", "loadScene(\"Level2\")"),
        Triple("random(min?, max?)", "random float", "var a = random(1, 6)"),
        Triple("distance(a, b)", "distance between two points", "if (distance(self.position, target.position) < 2)"),
        Triple("raycast(x, y, dx, dy, max?)", "first object hit by a ray", "var hit = raycast(self.x, self.y, 1, 0, 200)"),
        Triple("haptic(ms?)", "short vibration", "haptic(40)")
    )
}
