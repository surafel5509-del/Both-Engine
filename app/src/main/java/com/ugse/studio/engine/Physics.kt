package com.ugse.studio.engine

import com.ugse.studio.model.BodyType
import com.ugse.studio.model.Collider2D
import com.ugse.studio.model.ColliderShape2D
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 2D rigid-body simulation: gravity, character controllers, tilemap collision
 * resolution and body-vs-body contact resolution, all swept at a fixed step of
 * 1/60 s by [World].
 *
 * Deliberately dependency free: the same code runs in the editor preview, the
 * on-device player and in unit tests.
 */
class Physics2D(private val world: World) {

    private class Body(
        val rt: ObjectRuntime,
        val isDynamic: Boolean,
        val isTrigger: Boolean,
        val layer: Int,
        val mask: Int
    )

    private val bodies = ArrayList<Body>()
    private val tileColliders = ArrayList<Pair<Aabb, ObjectRuntime>>()
    private val seenContacts = HashSet<String>()

    fun rebuild() {
        bodies.clear()
        tileColliders.clear()
        for (rt in world.objects) {
            if (!rt.active) continue
            val col = rt.collider2D()
            if (col == null || !col.enabled) continue
            val rb = rt.body2D()
            val bodyType = rb?.bodyType ?: BodyType.Static
            bodies.add(
                Body(
                    rt = rt,
                    isDynamic = bodyType == BodyType.Dynamic,
                    isTrigger = col.isTrigger,
                    layer = rb?.layer ?: 1,
                    mask = rb?.mask ?: 0xFF
                )
            )
        }
        for ((rt, tilemap) in world.tilemaps()) {
            for (layer in tilemap.layers) {
                if (!layer.visible) continue
                for ((key, tileId) in layer.cells) {
                    if (!isSolidTile(tileId)) continue
                    val parts = key.split(',')
                    if (parts.size != 2) continue
                    val tx = parts[0].toIntOrNull() ?: continue
                    val ty = parts[1].toIntOrNull() ?: continue
                    val w = tilemap.tileWidth.toFloat()
                    val h = tilemap.tileHeight.toFloat()
                    val originX = rt.position.x + tx * w * rt.scale.x
                    val originY = rt.position.y + ty * h * rt.scale.y
                    tileColliders.add(
                        Aabb(
                            Vec3(originX, originY, -1f),
                            Vec3(originX + w * rt.scale.x, originY + h * rt.scale.y, 1f)
                        ) to rt
                    )
                }
            }
        }
    }

    /** Convention: tile id 0 is empty, every other id is a solid block. */
    fun isSolidTile(tileId: Int): Boolean = tileId > 0

    fun step(dt: Float) {
        if (bodies.isEmpty() && tileColliders.isEmpty()) return
        val gravity = world.scene.gravity2d ?: world.projectSnapshot.settings.gravity2d

        for (body in bodies) {
            val rt = body.rt
            if (!rt.active) continue
            if (!body.isDynamic) {
                // Kinematic objects still follow script-driven velocity.
                if (rt.velocity.length() > 0.001f) {
                    rt.position = rt.position + rt.velocity * dt
                }
                continue
            }
            val rb = rt.body2D() ?: continue
            // Gravity + damping
            val vel = Vec2(rt.velocity.x, rt.velocity.y)
            var newVel = Vec2(
                vel.x + gravity.x * rb.gravityScale * dt,
                vel.y + gravity.y * rb.gravityScale * dt
            )
            // Exponential, framerate-independent damping: linearDamping is a
            // per-second coefficient, so 60 Hz and 120 Hz devices behave the same.
            val damp = kotlin.math.exp(-rb.linearDamping.toDouble() * dt).toFloat()
            newVel = Vec2(newVel.x * damp, newVel.y * damp)

            val char = rt.character2D()
            if (char != null && char.enabled) {
                newVel = applyCharacterControl(rt, char, newVel, dt)
            }

            val maxFall = char?.maxFallSpeed ?: 2000f
            newVel = Vec2(newVel.x, min(newVel.y, maxFall))

            rt.velocity = Vec3(newVel.x, newVel.y, 0f)
            moveAndCollide(rt, body, newVel.x * dt, newVel.y * dt)
        }

        resolveBodyContacts()
        emitTriggers()
    }

    private fun applyCharacterControl(
        rt: ObjectRuntime,
        char: com.ugse.studio.model.CharacterController2D,
        vel: Vec2,
        dt: Float
    ): Vec2 {
        val input = world.input
        val axisName = char.inputAxis
        var target = when (axisName) {
            "vertical" -> input.axis.y
            "horizontal" -> input.axis.x
            else -> if (axisName.isNotEmpty() && input.heldAction(axisName)) 1f else 0f
        }
        if (target == 0f) {
            // Keyboard fallback so the same scene plays on desktop/emulator.
            if (input.isKeyDown("d") || input.isKeyDown("right")) target += 1f
            if (input.isKeyDown("a") || input.isKeyDown("left")) target -= 1f
        }
        target = target.coerceIn(-1f, 1f)

        val grounded = rt.grounded
        val control = if (grounded) 1f else char.airControl
        val desiredX = target * char.moveSpeed
        var vx = MathUtil.moveTowards(vel.x, desiredX, char.moveSpeed * control * dt / 0.12f)
        val vy = vel.y

        // Coyote time + jump buffer.
        rt.coyoteTimer = if (grounded) char.coyoteTime else max(0f, rt.coyoteTimer - dt)
        rt.jumpCooldown = max(0f, rt.jumpCooldown - dt)
        val wantsJump = input.jumpPressed || (char.autoJump && grounded)
        if (wantsJump && rt.jumpCooldown <= 0f) {
            if (grounded || rt.coyoteTimer > 0f) {
                rt.velocity = Vec3(vx, -char.jumpVelocity, 0f)
                rt.jumpCooldown = 0.12f
                rt.coyoteTimer = 0f
                rt.extraJumps = if (char.canDoubleJump) 1 else 0
                return Vec2(vx, -char.jumpVelocity)
            } else if (char.canDoubleJump && rt.extraJumps > 0) {
                rt.extraJumps--
                rt.jumpCooldown = 0.12f
                return Vec2(vx, -char.jumpVelocity)
            }
        }
        return Vec2(vx, vy)
    }

    /**
     * Moves [rt] by the requested delta, resolving against solid tiles and
     * static colliders on each axis separately (classic platformer behaviour:
     * sliding along walls, landing on floors, head-bump on ceilings).
     */
    private fun moveAndCollide(rt: ObjectRuntime, body: Body, dx: Float, dy: Float) {
        val col = rt.collider2D() ?: return
        val wasGrounded = rt.grounded
        val w = when (col.shape) {
            ColliderShape2D.Box -> col.width * abs(rt.scale.x)
            ColliderShape2D.Circle -> col.radius * 2 * abs(rt.scale.x)
        }
        val h = when (col.shape) {
            ColliderShape2D.Box -> col.height * abs(rt.scale.y)
            ColliderShape2D.Circle -> col.radius * 2 * abs(rt.scale.y)
        }

        var x = rt.position.x
        var y = rt.position.y
        var velocity = Vec2(rt.velocity.x, rt.velocity.y)
        var landed = false

        // ---- horizontal
        x += dx
        var box = Aabb.fromCenterSize(
            Vec3(x + col.offset.x * rt.scale.x, y + col.offset.y * rt.scale.y, 0f),
            Vec3(w, h, 1f)
        )
        for (tile in tileColliders) {
            if (box.overlaps(tile.first)) {
                val push = if (dx > 0) tile.first.min.x - box.max.x else tile.first.max.x - box.min.x
                x += push
                velocity = Vec2(0f, velocity.y)
                box = Aabb.fromCenterSize(
                    Vec3(x + col.offset.x * rt.scale.x, y + col.offset.y * rt.scale.y, 0f),
                    Vec3(w, h, 1f)
                )
            }
        }

        // ---- vertical
        y += dy
        box = Aabb.fromCenterSize(
            Vec3(x + col.offset.x * rt.scale.x, y + col.offset.y * rt.scale.y, 0f),
            Vec3(w, h, 1f)
        )
        for (tile in tileColliders) {
            if (box.overlaps(tile.first)) {
                // 2D authoring space is y-down: dy > 0 means "moving down the
                // screen", which is how gravity pulls and how a landing resolves.
                if (dy > 0) {
                    val push = tile.first.min.y - box.max.y
                    y += push
                    landed = true
                } else {
                    val push = tile.first.max.y - box.min.y
                    y += push
                }
                velocity = Vec2(velocity.x, 0f)
                box = Aabb.fromCenterSize(
                    Vec3(x + col.offset.x * rt.scale.x, y + col.offset.y * rt.scale.y, 0f),
                    Vec3(w, h, 1f)
                )
            }
        }

        // ---- screen/level floor fallback so nothing falls forever
        val floorY = 20000f
        if (y > floorY) { y = floorY; velocity = Vec2(velocity.x, 0f) }

        rt.position = Vec3(x, y, rt.position.z)
        rt.velocity = Vec3(velocity.x, velocity.y, 0f)
        // A body that is resting is grounded even on frames where no penetration
        // was resolved (velocity is zero, so no new contact is created).
        rt.grounded = landed || (wasGrounded && velocity.y >= -1f && dy >= -0.01f)
    }

    private fun resolveBodyContacts() {
        val n = bodies.size
        if (n < 2) return
        for (i in 0 until n) {
            val a = bodies[i]
            if (!a.isDynamic || a.isTrigger) continue
            val aBox = a.rt.aabb2D() ?: continue
            for (j in 0 until n) {
                if (i == j) continue
                val b = bodies[j]
                if (a.layer and b.mask == 0 || b.layer and a.mask == 0) continue
                if (a.isTrigger || b.isTrigger) continue
                val bBox = b.rt.aabb2D() ?: continue
                if (!aBox.overlaps(bBox)) continue
                val overlapX = min(aBox.max.x, bBox.max.x) - max(aBox.min.x, bBox.min.x)
                val overlapY = min(aBox.max.y, bBox.max.y) - max(aBox.min.y, bBox.min.y)
                if (overlapX <= 0f || overlapY <= 0f) continue
                if (overlapX < overlapY) {
                    val dir = if (aBox.center.x < bBox.center.x) -1f else 1f
                    a.rt.position = Vec3(a.rt.position.x + dir * overlapX, a.rt.position.y, a.rt.position.z)
                    a.rt.velocity = Vec3(0f, a.rt.velocity.y, 0f)
                } else {
                    val dir = if (aBox.center.y < bBox.center.y) -1f else 1f
                    a.rt.position = Vec3(a.rt.position.x, a.rt.position.y + dir * overlapY, a.rt.position.z)
                    if (dir < 0) a.rt.grounded = true
                    a.rt.velocity = Vec3(a.rt.velocity.x, 0f, 0f)
                }
            }
        }
    }

    private fun emitTriggers() {
        val current = HashSet<String>()
        for (i in bodies.indices) {
            val a = bodies[i]
            val aBox = a.rt.aabb2D() ?: continue
            for (j in bodies.indices) {
                if (i == j) continue
                val b = bodies[j]
                if (a.layer and b.mask == 0 || b.layer and a.mask == 0) continue
                val bBox = b.rt.aabb2D() ?: continue
                if (!aBox.overlaps(bBox)) continue
                val key = a.rt.id + "|" + b.rt.id
                current.add(key)
                if (seenContacts.add(key)) {
                    world.events.emit(GameEventBus.Event.Collision(a.rt.id, b.rt.id, b.rt.tag, a.isTrigger || b.isTrigger))
                    world.events.emit(GameEventBus.Event.Trigger(a.rt.id, b.rt.id, true))
                    world.behaviourHost?.dispatchCollision(a.rt, b.rt.id, b.rt.tag)
                }
            }
        }
        val exited = seenContacts.filter { it !in current }
        for (key in exited) {
            val parts = key.split('|')
            if (parts.size == 2) world.events.emit(GameEventBus.Event.Trigger(parts[0], parts[1], false))
        }
        seenContacts.removeAll(exited.toSet())
    }

    // ------------------------------------------------------------ utilities

    /** Ray cast against dynamic+static colliders and solid tiles. */
    fun raycast(origin: Vec2, direction: Vec2, maxDistance: Float): Pair<ObjectRuntime, Float>? {
        val dir = direction.normalized()
        val ray = Ray(Vec3(origin.x, origin.y, 0f), Vec3(dir.x, dir.y, 0f))
        var best: Pair<ObjectRuntime, Float>? = null
        for (b in bodies) {
            val box = b.rt.aabb2D() ?: continue
            val t = ray.intersectAabb(box) ?: continue
            if (t > maxDistance) continue
            if (best == null || t < best.second) best = b.rt to t
        }
        for ((box, rt) in tileColliders) {
            val t = ray.intersectAabb(box) ?: continue
            if (t > maxDistance) continue
            if (best == null || t < best.second) best = rt to t
        }
        return best
    }

    /** Overlap query used by spawn-point validation and trigger volumes. */
    fun overlapPoint(p: Vec2, radius: Float = 0f): List<ObjectRuntime> = bodies.mapNotNull { b ->
        val box = b.rt.aabb2D() ?: return@mapNotNull null
        val hit = if (radius <= 0f) box.contains(Vec3(p.x, p.y, 0f)) else Poly2.circleVsAabb(
            p.x, p.y, radius, box.min.x, box.min.y, box.max.x, box.max.y
        )
        if (hit) b.rt else null
    }

    val bodyCount: Int get() = bodies.size
    val tileCount: Int get() = tileColliders.size
}

/**
 * 3D physics: gravity, character controllers with ground probing, AABB contact
 * resolution against static colliders, triggers and a raycast used by the
 * touch-based object picker in the 3D viewport.
 */
class Physics3D(private val world: World) {

    private class Body(
        val rt: ObjectRuntime,
        val shape: String,
        val size: Vec3,
        val radius: Float,
        val isDynamic: Boolean,
        val isTrigger: Boolean,
        val layer: Int,
        val mask: Int
    )

    private val bodies = ArrayList<Body>()
    private val seenContacts = HashSet<String>()

    fun rebuild() {
        bodies.clear()
        for (rt in world.objects) {
            if (!rt.active) continue
            val col = rt.collider3D()
            if (col == null || !col.enabled) continue
            val rb = rt.body3D()
            val type = rb?.bodyType ?: BodyType.Static
            bodies.add(
                Body(
                    rt = rt,
                    shape = col.shape,
                    size = col.size,
                    radius = col.radius,
                    isDynamic = type == BodyType.Dynamic && !col.isStatic,
                    isTrigger = col.isTrigger,
                    layer = rb?.layer ?: 1,
                    mask = rb?.mask ?: 0xFF
                )
            )
        }
    }

    fun step(dt: Float) {
        val gravity = world.projectSnapshot.settings.gravity3d
        for (body in bodies) {
            val rt = body.rt
            if (!rt.active) continue
            val char = rt.character3D()
            if (char != null && char.enabled) {
                stepCharacter(rt, char, dt)
                continue
            }
            if (!body.isDynamic) continue
            val rb = rt.body3D() ?: continue
            var v = rt.velocity
            if (rb.useGravity) v = v + gravity * dt
            val damp = kotlin.math.exp(-rb.linearDamping.toDouble() * dt).toFloat()
            v = Vec3(v.x * damp, v.y * damp, v.z * damp)
            rt.velocity = v
            var next = rt.position + v * dt
            next = resolveDynamic(rt, body, next)
            // Ground plane at y = 0 is always present in 3D scenes.
            val halfY = bodyHalfHeight(body)
            if (next.y - halfY < 0f && v.y <= 0f) {
                next = Vec3(next.x, halfY, next.z)
                if (rt.velocity.y < -2f) {
                    rt.velocity = Vec3(rt.velocity.x * rb.friction, -rt.velocity.y * rb.restitution, rt.velocity.z * rb.friction)
                } else {
                    rt.velocity = Vec3(rt.velocity.x, 0f, rt.velocity.z)
                }
                rt.grounded = true
            } else if (v.y > 0f) {
                rt.grounded = false
            }
            next = resolveStatic(rt, body, next, dt)
            rt.position = next
        }
        emitTriggers()
    }

    private fun bodyHalfHeight(b: Body): Float = when (b.shape) {
        "sphere" -> b.radius * max(b.rt.scale.y, 0.01f)
        "capsule" -> 1f * b.rt.scale.y
        else -> (b.size.y * b.rt.scale.y) / 2f
    }

    private fun stepCharacter(rt: ObjectRuntime, char: com.ugse.studio.model.CharacterController3D, dt: Float) {
        val input = world.input
        var moveX = input.axis.x
        var moveZ = input.axis.y
        if (moveX == 0f && moveZ == 0f) {
            if (input.isKeyDown("w") || input.isKeyDown("up")) moveZ -= 1f
            if (input.isKeyDown("s") || input.isKeyDown("down")) moveZ += 1f
            if (input.isKeyDown("d") || input.isKeyDown("right")) moveX += 1f
            if (input.isKeyDown("a") || input.isKeyDown("left")) moveX -= 1f
        }
        val yaw = if (char.mode == "firstPerson") rt.rotation.y
        else world.camera3D()?.rotation?.y ?: 0f
        val forward = Mat4.rotationY(yaw).transformDirection(Vec3(0f, 0f, -1f))
        val right = Mat4.rotationY(yaw).transformDirection(Vec3(1f, 0f, 0f))
        val wish = (forward * (-moveZ) + right * moveX)
        val speed = char.walkSpeed * if (input.runHeld) char.runMultiplier else 1f
        var vel = Vec3(wish.x * speed, rt.velocity.y, wish.z * speed)
        if (wish.length() > 1f) vel = Vec3(vel.x * 0.7071f, vel.y, vel.z * 0.7071f)

        vel = Vec3(vel.x, vel.y + char.gravity * dt, vel.z)
        if (input.jumpPressed && (rt.grounded || char.mode == "firstPerson")) {
            vel = Vec3(vel.x, char.jumpVelocity, vel.z)
            rt.grounded = false
        }
        rt.velocity = vel
        var next = rt.position + vel * dt
        if (next.y < 0f) {
            next = Vec3(next.x, 0f, next.z)
            rt.velocity = Vec3(rt.velocity.x, 0f, rt.velocity.z)
            rt.grounded = true
        }
        // Keep the character on the top of static platforms.
        for (b in bodies) {
            if (b.isDynamic || b.isTrigger || b.rt === rt) continue
            val top = b.rt.aabb3D()?.max?.y ?: continue
            val box = b.rt.aabb3D() ?: continue
            if (next.x in box.min.x..box.max.x && next.z in box.min.z..box.max.z &&
                rt.position.y >= top - 0.35f && next.y <= top
            ) {
                next = Vec3(next.x, top, next.z)
                rt.velocity = Vec3(rt.velocity.x, 0f, rt.velocity.z)
                rt.grounded = true
            }
        }
        rt.characterGroundedState = rt.grounded
        rt.position = next
    }

    /**
     * Stops a falling dynamic body from tunnelling through static geometry:
     * when its new AABB overlaps a static body horizontally, clamp it onto the
     * surface it is moving toward.
     */
    private fun resolveDynamic(rt: ObjectRuntime, body: Body, proposed: Vec3): Vec3 {
        var p = proposed
        val own = aabbOf(body, p)
        for (b in bodies) {
            if (b.rt === rt || b.isDynamic || b.isTrigger) continue
            if (body.layer and b.mask == 0 || b.layer and body.mask == 0) continue
            val other = b.rt.aabb3D() ?: continue
            val horizontal = p.x + own.size.x / 2 > other.min.x && p.x - own.size.x / 2 < other.max.x &&
                p.z + own.size.z / 2 > other.min.z && p.z - own.size.z / 2 < other.max.z
            if (!horizontal) continue
            val falling = rt.velocity.y <= 0f
            val above = rt.position.y >= other.max.y - 0.25f
            if (falling && above && p.y - own.size.y / 2 < other.max.y) {
                p = Vec3(p.x, other.max.y + own.size.y / 2, p.z)
                rt.velocity = Vec3(rt.velocity.x, 0f, rt.velocity.z)
                rt.grounded = true
            }
        }
        return p
    }

    private fun aabbOf(body: Body, at: Vec3): Aabb {
        val size = when (body.shape) {
            "sphere" -> Vec3.of(body.radius * 2f)
            "capsule" -> Vec3(body.radius * 2f, body.size.y * body.rt.scale.y, body.radius * 2f)
            else -> Vec3(body.size.x * body.rt.scale.x, body.size.y * body.rt.scale.y,
                body.size.z * body.rt.scale.z)
        }
        return Aabb.fromCenterSize(at, size)
    }

    private fun resolveStatic(rt: ObjectRuntime, body: Body, proposed: Vec3, dt: Float): Vec3 {
        var p = proposed
        val own = Aabb.fromCenterSize(p, Vec3(
            if (body.shape == "sphere") body.radius * 2 else body.size.x,
            if (body.shape == "sphere") body.radius * 2 else body.size.y,
            if (body.shape == "sphere") body.radius * 2 else body.size.z
        ))
        for (b in bodies) {
            if (b.rt === rt) continue
            if (b.isTrigger) continue
            if (body.layer and b.mask == 0 || b.layer and body.mask == 0) continue
            val other = b.rt.aabb3D() ?: continue
            if (!own.overlaps(other)) continue
            // Push out along the axis of least penetration.
            val dx1 = other.max.x - own.min.x
            val dx2 = own.max.x - other.min.x
            val dy1 = other.max.y - own.min.y
            val dy2 = own.max.y - other.min.y
            val dz1 = other.max.z - own.min.z
            val dz2 = own.max.z - other.min.z
            val minPen = min(min(dx1, dx2), min(min(dy1, dy2), min(dz1, dz2)))
            // Resolution distances: dx1/dy1/dz1 push along +axis (this body is on
            // the positive side of the other), dx2/dy2/dz2 push along -axis.
            p = when (minPen) {
                dx1 -> Vec3(p.x - dx1, p.y, p.z)
                dx2 -> Vec3(p.x + dx2, p.y, p.z)
                dy1 -> Vec3(p.x, p.y + dy1, p.z)
                dy2 -> Vec3(p.x, p.y - dy2, p.z)
                dz1 -> Vec3(p.x, p.y, p.z - dz1)
                else -> Vec3(p.x, p.y, p.z + dz2)
            }
            if (minPen == dy1) rt.grounded = true
            rt.velocity = Vec3(
                if (minPen == dx1 || minPen == dx2) 0f else rt.velocity.x,
                if (minPen == dy1 || minPen == dy2) 0f else rt.velocity.y,
                if (minPen == dz1 || minPen == dz2) 0f else rt.velocity.z
            )
            break
        }
        return p
    }

    private fun emitTriggers() {
        val current = HashSet<String>()
        for (i in bodies.indices) {
            val a = bodies[i]
            for (j in bodies.indices) {
                if (i == j) continue
                val b = bodies[j]
                if (!a.isTrigger && !b.isTrigger) continue
                if (a.layer and b.mask == 0 || b.layer and a.mask == 0) continue
                val ba = a.rt.aabb3D() ?: continue
                val bb = b.rt.aabb3D() ?: continue
                if (!ba.overlaps(bb)) continue
                val key = a.rt.id + "|" + b.rt.id
                current.add(key)
                if (seenContacts.add(key)) {
                    world.events.emit(GameEventBus.Event.Collision(a.rt.id, b.rt.id, b.rt.tag, true))
                    world.behaviourHost?.dispatchCollision(a.rt, b.rt.id, b.rt.tag)
                }
            }
        }
        seenContacts.retainAll(current)
    }

    fun raycast(ray: Ray, maxDistance: Float): Pair<ObjectRuntime, Float>? {
        var best: Pair<ObjectRuntime, Float>? = null
        for (b in bodies) {
            val box = b.rt.aabb3D() ?: continue
            val t = ray.intersectAabb(box) ?: continue
            if (t > maxDistance) continue
            if (best == null || t < best.second) best = b.rt to t
        }
        return best
    }

    /** Picking that also works for objects without a collider (editor mode). */
    fun pick(ray: Ray, maxDistance: Float): Pair<ObjectRuntime, Float>? {
        raycast(ray, maxDistance)?.let { return it }
        var best: Pair<ObjectRuntime, Float>? = null
        for (rt in world.objects) {
            if (!rt.active) continue
            val mesh = rt.definition.component<com.ugse.studio.model.MeshRenderer>() ?: continue
            val half = meshHalfExtents(mesh)
            val box = Aabb.fromCenterSize(rt.position, Vec3(
                half.x * rt.scale.x, half.y * rt.scale.y, half.z * rt.scale.z
            ) * 2f)
            val t = ray.intersectAabb(box) ?: continue
            if (t > maxDistance) continue
            if (best == null || t < best.second) best = rt to t
        }
        return best
    }

    fun meshHalfExtents(mesh: com.ugse.studio.model.MeshRenderer): Vec3 = when (mesh.mesh) {
        com.ugse.studio.model.PrimitiveMesh.Sphere -> Vec3(0.5f, 0.5f, 0.5f)
        com.ugse.studio.model.PrimitiveMesh.Plane -> Vec3(5f, 0.01f, 5f)
        com.ugse.studio.model.PrimitiveMesh.Cylinder -> Vec3(0.5f, 1f, 0.5f)
        com.ugse.studio.model.PrimitiveMesh.Capsule -> Vec3(0.5f, 1f, 0.5f)
        com.ugse.studio.model.PrimitiveMesh.Cone -> Vec3(0.5f, 1f, 0.5f)
        com.ugse.studio.model.PrimitiveMesh.Torus -> Vec3(0.75f, 0.75f, 0.25f)
        com.ugse.studio.model.PrimitiveMesh.Terrain -> Vec3(20f, 3f, 20f)
        else -> Vec3(0.5f, 0.5f, 0.5f)
    }

    val bodyCount: Int get() = bodies.size
}

/** Simple deterministic particle simulation shared by the 2D and 3D renderers. */
class ParticleRuntime2D(private val world: World) {
    data class Particle(
        var x: Float = 0f, var y: Float = 0f,
        var vx: Float = 0f, var vy: Float = 0f,
        var life: Float = 0f, var maxLife: Float = 1f,
        var size: Float = 1f,
        var emitterId: String = ""
    )

    val particles = ArrayList<Particle>(512)
    private val emitAccumulator = HashMap<String, Float>()
    private val maxParticles = 700

    fun step(dt: Float) {
        for (emitter in world.particleEmitters2D()) {
            val (rt, cfg) = emitter
            if (!cfg.emitting || world.mode != World.Mode.Play) continue
            if (cfg.mode == "burst") {
                val key = rt.id + ":burst"
                val acc = emitAccumulator[key] ?: 0f
                if (acc <= 0f) {
                    emit(rt, cfg, cfg.burstCount)
                    emitAccumulator[key] = cfg.lifetime * 2f
                } else {
                    emitAccumulator[key] = acc - dt
                }
            } else {
                val key = rt.id + ":stream"
                var acc = (emitAccumulator[key] ?: 0f) + cfg.rate * dt
                val count = acc.toInt()
                if (count > 0) {
                    emit(rt, cfg, min(count, 40))
                    acc -= count
                }
                emitAccumulator[key] = acc
            }
        }

        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.maxLife) { it.remove(); continue }
            val cfg = emitterConfig(p.emitterId)
            p.vx += (cfg?.gravity?.x ?: 0f) * dt
            p.vy += (cfg?.gravity?.y ?: 0f) * dt
            p.x += p.vx * dt
            p.y += p.vy * dt
        }
    }

    fun burst(rt: ObjectRuntime, count: Int = 24) {
        val cfg = rt.definition.component<com.ugse.studio.model.ParticleEmitter2D>() ?: return
        emit(rt, cfg, count)
    }

    private fun emitterConfig(id: String): com.ugse.studio.model.ParticleEmitter2D? =
        world.byId(id)?.definition?.component()

    private fun emit(rt: ObjectRuntime, cfg: com.ugse.studio.model.ParticleEmitter2D, count: Int) {
        val room = maxParticles - particles.size
        if (room <= 0) return
        val rnd = world.random
        repeat(min(count, room)) {
            val angle = Math.toRadians(
                (cfg.directionDeg + (rnd.nextFloat() - 0.5f) * cfg.spreadDeg).toDouble()
            )
            val speed = cfg.speed + (rnd.nextFloat() - 0.5f) * cfg.speedVariance * 2f
            particles.add(
                Particle(
                    x = rt.position.x,
                    y = rt.position.y,
                    vx = (kotlin.math.cos(angle) * speed).toFloat(),
                    vy = (kotlin.math.sin(angle) * speed).toFloat(),
                    maxLife = (cfg.lifetime + (rnd.nextFloat() - 0.5f) * cfg.lifetimeVariance * 2f)
                        .coerceAtLeast(0.05f),
                    size = cfg.startSize,
                    emitterId = rt.id
                )
            )
        }
    }

    fun clear() { particles.clear(); emitAccumulator.clear() }
}

class ParticleRuntime3D(private val world: World) {
    data class Particle(
        var position: Vec3 = Vec3.Zero,
        var velocity: Vec3 = Vec3.Zero,
        var life: Float = 0f,
        var maxLife: Float = 1f,
        var size: Float = 0.2f,
        var emitterId: String = ""
    )

    val particles = ArrayList<Particle>(256)
    private val emitAccumulator = HashMap<String, Float>()
    private val maxParticles = 400

    fun step(dt: Float) {
        for ((rt, cfg) in world.particleEmitters3D()) {
            if (!cfg.emitting || world.mode != World.Mode.Play) continue
            val key = rt.id
            if (cfg.mode == "burst") {
                val acc = emitAccumulator[key] ?: 0f
                if (acc <= 0f) {
                    emit(rt, cfg, cfg.burstCount)
                    emitAccumulator[key] = cfg.lifetime * 2f
                } else emitAccumulator[key] = acc - dt
            } else {
                var acc = (emitAccumulator[key] ?: 0f) + cfg.rate * dt
                val count = acc.toInt()
                if (count > 0) { emit(rt, cfg, min(count, 20)); acc -= count }
                emitAccumulator[key] = acc
            }
        }
        val it = particles.iterator()
        while (it.hasNext()) {
            val p = it.next()
            p.life += dt
            if (p.life >= p.maxLife) { it.remove(); continue }
            val cfg = world.byId(p.emitterId)?.definition?.component<com.ugse.studio.model.ParticleEmitter3D>()
            p.velocity = p.velocity + (cfg?.gravity ?: Vec3(0f, -2f, 0f)) * dt
            p.position = p.position + p.velocity * dt
        }
    }

    private fun emit(rt: ObjectRuntime, cfg: com.ugse.studio.model.ParticleEmitter3D, count: Int) {
        val room = maxParticles - particles.size
        if (room <= 0) return
        repeat(min(count, room)) {
            val rnd = world.random
            val dir = Vec3(
                rnd.nextFloat() * 2f - 1f,
                rnd.nextFloat(),
                rnd.nextFloat() * 2f - 1f
            ).normalized()
            particles.add(
                Particle(
                    position = rt.position,
                    velocity = dir * cfg.speed,
                    maxLife = cfg.lifetime,
                    size = cfg.startSize,
                    emitterId = rt.id
                )
            )
        }
    }

    fun clear() { particles.clear(); emitAccumulator.clear() }
}

/**
 * Sprite + keyframe animation playback. Transform tracks are sampled and applied
 * to runtime objects, so animation works identically in Play and in the
 * Animation Studio preview.
 */
class AnimationRuntime(private val world: World) {

    fun play(rt: ObjectRuntime, clipId: String, restart: Boolean = true) {
        if (restart || rt.clipId != clipId) {
            rt.clipId = clipId
            rt.clipTime = 0f
            rt.clipFrame = 0
        }
    }

    fun stop(rt: ObjectRuntime) { rt.clipId = null; rt.clipTime = 0f; rt.clipFrame = 0 }

    fun step(dt: Float) {
        // Auto-start AnimatedSprite components that ask for it.
        for (rt in world.objects) {
            if (rt.clipId == null) {
                val anim = rt.definition.component<com.ugse.studio.model.AnimatedSprite>()
                if (anim != null && anim.autoPlay && anim.clipId != null) play(rt, anim.clipId, restart = false)
            }
            val clipId = rt.clipId ?: continue
            val clip = world.projectSnapshot.clip(clipId) ?: continue
            val anim = rt.definition.component<com.ugse.studio.model.AnimatedSprite>()
            val speed = clip.speed * (anim?.speed ?: 1f)
            val totalTime = if (clip.kind == "sprite") {
                (clip.frames.size.coerceAtLeast(1)) / max(clip.fps, 0.001f)
            } else {
                clip.tracks.flatMap { it.keys }.maxOfOrNull { it.time } ?: 1f
            }
            rt.clipTime += dt * speed
            if (rt.clipTime > totalTime) {
                if (clip.loop || anim?.loop == true) rt.clipTime %= totalTime.coerceAtLeast(0.001f)
                else rt.clipTime = totalTime
            }
            if (clip.kind == "sprite") {
                val idx = (rt.clipTime * clip.fps).toInt().coerceIn(0, clip.frames.size.coerceAtLeast(1) - 1)
                rt.clipFrame = clip.frames.getOrNull(idx) ?: idx
            } else {
                for (track in clip.tracks) {
                    val v = sampleTrack(track, rt.clipTime) ?: continue
                    when (track.path) {
                        "position" -> rt.position = v
                        "rotation" -> rt.rotation = v
                        "scale" -> rt.scale = v
                    }
                }
            }
        }
    }

    fun sampleTrack(track: com.ugse.studio.model.AnimationTrack, t: Float): Vec3? {
        val keys = track.keys.sortedBy { it.time }
        if (keys.isEmpty()) return null
        if (t <= keys.first().time) return keys.first().value
        if (t >= keys.last().time) return keys.last().value
        for (i in 0 until keys.size - 1) {
            val a = keys[i]
            val b = keys[i + 1]
            if (t in a.time..b.time) {
                val span = (b.time - a.time).coerceAtLeast(1e-5f)
                var k = (t - a.time) / span
                k = when (a.easing) {
                    "step" -> 0f
                    "smooth" -> MathUtil.smoothStep(k)
                    else -> k
                }
                return Vec3(
                    MathUtil.lerp(a.value.x, b.value.x, k),
                    MathUtil.lerp(a.value.y, b.value.y, k),
                    MathUtil.lerp(a.value.z, b.value.z, k)
                )
            }
        }
        return keys.last().value
    }

    /** Total duration of a clip in seconds (used by the timeline UI). */
    fun clipDuration(clip: com.ugse.studio.model.AnimationClip): Float =
        if (clip.kind == "sprite") clip.frames.size / max(clip.fps, 0.001f)
        else clip.tracks.flatMap { it.keys }.maxOfOrNull { it.time } ?: 1f
}

/** Host-provided audio playback (Android: SoundPool/MediaPlayer, tests: a fake). */
interface AudioSink {
    fun play(
        assetId: String,
        volume: Float,
        pitch: Float,
        loop: Boolean,
        spatial: Boolean,
        position: Vec3,
        bus: String
    )
    fun stop(assetId: String)
    fun stopAll()
    fun setBusVolume(bus: String, volume: Float)
    fun isPlaying(assetId: String): Boolean
}
