package com.ugse.studio.engine

import com.ugse.studio.model.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Column-major 4x4 matrix, exactly like OpenGL's layout, so instances can be
 * uploaded with `glUniformMatrix4fv(..., transpose=false, ...)`.
 *
 * Rotation convention: `R = Ry(yaw) * Rx(pitch) * Rz(roll)`. Euler angles are
 * stored in [com.ugse.studio.model.Vec3] degrees throughout the studio UI.
 */
class Mat4(val m: FloatArray = FloatArray(16)) {

    init {
        require(m.size == 16) { "Mat4 needs 16 floats" }
    }

    operator fun get(row: Int, col: Int): Float = m[col * 4 + row]
    operator fun set(row: Int, col: Int, v: Float) { m[col * 4 + row] = v }

    fun copy(): Mat4 = Mat4(m.copyOf())

    operator fun times(other: Mat4): Mat4 {
        val r = FloatArray(16)
        for (c in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) sum += this[row, k] * other[k, c]
                r[c * 4 + row] = sum
            }
        }
        return Mat4(r)
    }

    fun transformPoint(p: Vec3): Vec3 {
        val x = p.x; val y = p.y; val z = p.z
        val rx = this[0, 0] * x + this[0, 1] * y + this[0, 2] * z + this[0, 3]
        val ry = this[1, 0] * x + this[1, 1] * y + this[1, 2] * z + this[1, 3]
        val rz = this[2, 0] * x + this[2, 1] * y + this[2, 2] * z + this[2, 3]
        val rw = this[3, 0] * x + this[3, 1] * y + this[3, 2] * z + this[3, 3]
        return if (abs(rw) > 1e-6f && abs(rw - 1f) > 1e-6f) Vec3(rx / rw, ry / rw, rz / rw) else Vec3(rx, ry, rz)
    }

    fun transformDirection(d: Vec3): Vec3 {
        val x = this[0, 0] * d.x + this[0, 1] * d.y + this[0, 2] * d.z
        val y = this[1, 0] * d.x + this[1, 1] * d.y + this[1, 2] * d.z
        val z = this[2, 0] * d.x + this[2, 1] * d.y + this[2, 2] * d.z
        return Vec3(x, y, z)
    }

    fun translation(): Vec3 = Vec3(m[12], m[13], m[14])

    fun transpose(): Mat4 {
        val r = FloatArray(16)
        for (row in 0 until 4) for (col in 0 until 4) r[col * 4 + row] = this[col, row]
        return Mat4(r)
    }

    fun invert(): Mat4? {
        val a = m
        val inv = FloatArray(16)
        inv[0] = a[5] * a[10] * a[15] - a[5] * a[11] * a[14] - a[9] * a[6] * a[15] +
            a[9] * a[7] * a[14] + a[13] * a[6] * a[11] - a[13] * a[7] * a[10]
        inv[4] = -a[4] * a[10] * a[15] + a[4] * a[11] * a[14] + a[8] * a[6] * a[15] -
            a[8] * a[7] * a[14] - a[12] * a[6] * a[11] + a[12] * a[7] * a[10]
        inv[8] = a[4] * a[9] * a[15] - a[4] * a[11] * a[13] - a[8] * a[5] * a[15] +
            a[8] * a[7] * a[13] + a[12] * a[5] * a[11] - a[12] * a[7] * a[9]
        inv[12] = -a[4] * a[9] * a[14] + a[4] * a[10] * a[13] + a[8] * a[5] * a[14] -
            a[8] * a[6] * a[13] - a[12] * a[5] * a[10] + a[12] * a[6] * a[9]
        inv[1] = -a[1] * a[10] * a[15] + a[1] * a[11] * a[14] + a[9] * a[2] * a[15] -
            a[9] * a[3] * a[14] - a[13] * a[2] * a[11] + a[13] * a[3] * a[10]
        inv[5] = a[0] * a[10] * a[15] - a[0] * a[11] * a[14] - a[8] * a[2] * a[15] +
            a[8] * a[3] * a[14] + a[12] * a[2] * a[11] - a[12] * a[3] * a[10]
        inv[9] = -a[0] * a[9] * a[15] + a[0] * a[11] * a[13] + a[8] * a[1] * a[15] -
            a[8] * a[3] * a[13] - a[12] * a[1] * a[11] + a[12] * a[3] * a[9]
        inv[13] = a[0] * a[9] * a[14] - a[0] * a[10] * a[13] - a[8] * a[1] * a[14] +
            a[8] * a[2] * a[13] + a[12] * a[1] * a[10] - a[12] * a[2] * a[9]
        inv[2] = a[1] * a[6] * a[15] - a[1] * a[7] * a[14] - a[5] * a[2] * a[15] +
            a[5] * a[3] * a[14] + a[13] * a[2] * a[7] - a[13] * a[3] * a[6]
        inv[6] = -a[0] * a[6] * a[15] + a[0] * a[7] * a[14] + a[4] * a[2] * a[15] -
            a[4] * a[3] * a[14] - a[12] * a[2] * a[7] + a[12] * a[3] * a[6]
        inv[10] = a[0] * a[5] * a[15] - a[0] * a[7] * a[13] - a[4] * a[1] * a[15] +
            a[4] * a[3] * a[13] + a[12] * a[1] * a[7] - a[12] * a[3] * a[5]
        inv[14] = -a[0] * a[5] * a[14] + a[0] * a[6] * a[13] + a[4] * a[1] * a[14] -
            a[4] * a[2] * a[13] - a[12] * a[1] * a[6] + a[12] * a[2] * a[5]
        inv[3] = -a[1] * a[6] * a[11] + a[1] * a[7] * a[10] + a[5] * a[2] * a[11] -
            a[5] * a[3] * a[10] - a[9] * a[2] * a[7] + a[9] * a[3] * a[6]
        inv[7] = a[0] * a[6] * a[11] - a[0] * a[7] * a[10] - a[4] * a[2] * a[11] +
            a[4] * a[3] * a[10] + a[8] * a[2] * a[7] - a[8] * a[3] * a[6]
        inv[11] = -a[0] * a[5] * a[11] + a[0] * a[7] * a[9] + a[4] * a[1] * a[11] -
            a[4] * a[3] * a[9] - a[8] * a[1] * a[7] + a[8] * a[3] * a[5]
        inv[15] = a[0] * a[5] * a[10] - a[0] * a[6] * a[9] - a[4] * a[1] * a[10] +
            a[4] * a[2] * a[9] + a[8] * a[1] * a[6] - a[8] * a[2] * a[5]

        var det = a[0] * inv[0] + a[1] * inv[4] + a[2] * inv[8] + a[3] * inv[12]
        if (abs(det) < 1e-12f) return null
        det = 1f / det
        for (i in 0 until 16) inv[i] *= det
        return Mat4(inv)
    }

    /** Normal matrix = inverse-transpose of the upper-left 3x3, as Mat4. */
    fun normalMatrix(): Mat4 {
        val r = Mat4()
        val inv = invert() ?: return Mat4.identity()
        for (row in 0 until 3) for (col in 0 until 3) r[row, col] = inv[col, row]
        return r
    }

    companion object {
        fun identity(): Mat4 = Mat4().also { it.m[0] = 1f; it.m[5] = 1f; it.m[10] = 1f; it.m[15] = 1f }

        fun translation(t: Vec3): Mat4 = identity().also {
            it.m[12] = t.x; it.m[13] = t.y; it.m[14] = t.z
        }

        fun scale(s: Vec3): Mat4 = Mat4().also {
            it.m[0] = s.x; it.m[5] = s.y; it.m[10] = s.z; it.m[15] = 1f
        }

        fun rotationX(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return identity().also { it.m[5] = c; it.m[6] = s; it.m[9] = -s; it.m[10] = c }
        }

        fun rotationY(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return identity().also { it.m[0] = c; it.m[2] = -s; it.m[8] = s; it.m[10] = c }
        }

        fun rotationZ(deg: Float): Mat4 {
            val r = Math.toRadians(deg.toDouble())
            val c = cos(r).toFloat(); val s = sin(r).toFloat()
            return identity().also { it.m[0] = c; it.m[1] = s; it.m[4] = -s; it.m[5] = c }
        }

        fun rotation(eulerDeg: Vec3): Mat4 =
            rotationY(eulerDeg.y) * rotationX(eulerDeg.x) * rotationZ(eulerDeg.z)

        /** Model matrix for a transform: T * R * S. */
        fun trs(position: Vec3, rotationDeg: Vec3, scale: Vec3): Mat4 =
            translation(position) * rotation(rotationDeg) * scale(scale)

        fun perspective(fovYDeg: Float, aspect: Float, near: Float, far: Float): Mat4 {
            val f = 1f / tan(Math.toRadians(fovYDeg.toDouble() / 2.0)).toFloat()
            val a = if (aspect <= 0f) 1f else aspect
            return Mat4().also {
                it.m[0] = f / a
                it.m[5] = f
                it.m[10] = (far + near) / (near - far)
                it.m[11] = -1f
                it.m[14] = (2f * far * near) / (near - far)
            }
        }

        fun orthographic(left: Float, right: Float, bottom: Float, top: Float, near: Float, far: Float): Mat4 =
            Mat4().also {
                it.m[0] = 2f / (right - left)
                it.m[5] = 2f / (top - bottom)
                it.m[10] = -2f / (far - near)
                it.m[12] = -(right + left) / (right - left)
                it.m[13] = -(top + bottom) / (top - bottom)
                it.m[14] = -(far + near) / (far - near)
                it.m[15] = 1f
            }

        fun lookAt(eye: Vec3, target: Vec3, up: Vec3 = Vec3.Up): Mat4 {
            val f = (target - eye).normalized()
            var s = f.cross(up)
            if (s.length() < 1e-5f) s = f.cross(Vec3(0f, 0f, 1f))
            s = s.normalized()
            val u = s.cross(f)
            return identity().also {
                it.m[0] = s.x; it.m[4] = s.y; it.m[8] = s.z
                it.m[1] = u.x; it.m[5] = u.y; it.m[9] = u.z
                it.m[2] = -f.x; it.m[6] = -f.y; it.m[10] = -f.z
                it.m[12] = -s.dot(eye)
                it.m[13] = -u.dot(eye)
                it.m[14] = f.dot(eye)
            }
        }

        /** Direction from Euler angles (degrees), matching [rotation]. */
        fun forward(eulerDeg: Vec3): Vec3 =
            rotation(eulerDeg).transformDirection(Vec3(0f, 0f, -1f)).normalized()
    }
}

/** Axis-aligned bounding box. Used by 2D physics, picking, and frustum tests. */
data class Aabb(
    val min: Vec3 = Vec3.Zero,
    val max: Vec3 = Vec3.Zero
) {
    val center: Vec3 get() = (min + max) * 0.5f
    val size: Vec3 get() = max - min

    fun contains(p: Vec3): Boolean =
        p.x in min.x..max.x && p.y in min.y..max.y && p.z in min.z..max.z

    fun overlaps(o: Aabb): Boolean =
        min.x <= o.max.x && max.x >= o.min.x &&
            min.y <= o.max.y && max.y >= o.min.y &&
            min.z <= o.max.z && max.z >= o.min.z

    fun expanded(by: Float) = Aabb(
        Vec3(min.x - by, min.y - by, min.z - by),
        Vec3(max.x + by, max.y + by, max.z + by)
    )

    fun transformed(m: Mat4): Aabb {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        for (i in 0 until 8) {
            val p = Vec3(
                if (i and 1 == 0) min.x else max.x,
                if (i and 2 == 0) min.y else max.y,
                if (i and 4 == 0) min.z else max.z
            )
            val t = m.transformPoint(p)
            minX = minOf(minX, t.x); minY = minOf(minY, t.y); minZ = minOf(minZ, t.z)
            maxX = maxOf(maxX, t.x); maxY = maxOf(maxY, t.y); maxZ = maxOf(maxZ, t.z)
        }
        return Aabb(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ))
    }

    companion object {
        fun fromCenterSize(center: Vec3, size: Vec3) = Aabb(
            Vec3(center.x - size.x / 2, center.y - size.y / 2, center.z - size.z / 2),
            Vec3(center.x + size.x / 2, center.y + size.y / 2, center.z + size.z / 2)
        )
        fun empty(): Aabb = Aabb(Vec3(1e9f, 1e9f, 1e9f), Vec3(-1e9f, -1e9f, -1e9f))
    }
}

/** Ray for picking (touch selection in the 3D viewport, ground checks). */
data class Ray(val origin: Vec3, val direction: Vec3) {
    fun pointAt(t: Float): Vec3 = origin + direction * t

    /** Slab test; returns entry distance or null. */
    fun intersectAabb(box: Aabb): Float? {
        var tmin = -Float.MAX_VALUE
        var tmax = Float.MAX_VALUE
        for (axis in 0 until 3) {
            val o = when (axis) { 0 -> origin.x; 1 -> origin.y; else -> origin.z }
            val d = when (axis) { 0 -> direction.x; 1 -> direction.y; else -> direction.z }
            val lo = when (axis) { 0 -> box.min.x; 1 -> box.min.y; else -> box.min.z }
            val hi = when (axis) { 0 -> box.max.x; 1 -> box.max.y; else -> box.max.z }
            if (abs(d) < 1e-8f) {
                if (o < lo || o > hi) return null
            } else {
                var t1 = (lo - o) / d
                var t2 = (hi - o) / d
                if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
                tmin = maxOf(tmin, t1)
                tmax = minOf(tmax, t2)
                if (tmin > tmax) return null
            }
        }
        return if (tmax < 0f) null else if (tmin < 0f) 0f else tmin
    }

    fun intersectSphere(center: Vec3, radius: Float): Float? {
        val oc = origin - center
        val b = oc.dot(direction)
        val c = oc.dot(oc) - radius * radius
        val disc = b * b - c
        if (disc < 0f) return null
        val sq = sqrt(disc)
        val t0 = -b - sq
        val t1 = -b + sq
        return when {
            t0 >= 0f -> t0
            t1 >= 0f -> t1
            else -> null
        }
    }

    /** Möller-Trumbore. Returns (distance) when hit. */
    fun intersectTriangle(v0: Vec3, v1: Vec3, v2: Vec3): Float? {
        val e1 = v1 - v0
        val e2 = v2 - v0
        val p = direction.cross(e2)
        val det = e1.dot(p)
        if (abs(det) < 1e-8f) return null
        val invDet = 1f / det
        val tv = origin - v0
        val u = tv.dot(p) * invDet
        if (u < -1e-4f || u > 1f + 1e-4f) return null
        val q = tv.cross(e1)
        val v = direction.dot(q) * invDet
        if (v < -1e-4f || u + v > 1f + 1e-4f) return null
        val t = e2.dot(q) * invDet
        return if (t > 1e-4f) t else null
    }

    /** Horizontal ground plane (y = height). Free-fall helpers use this. */
    fun intersectPlaneY(height: Float): Float? {
        if (abs(direction.y) < 1e-8f) return null
        val t = (height - origin.y) / direction.y
        return if (t >= 0f) t else null
    }
}

object MathUtil {
    fun clamp(v: Float, lo: Float, hi: Float) = if (v < lo) lo else if (v > hi) hi else v
    fun clamp01(v: Float) = clamp(v, 0f, 1f)
    fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
    fun lerp(a: Vec2, b: Vec2, t: Float) = Vec2(lerp(a.x, b.x, t), lerp(a.y, b.y, t))
    fun lerp(a: Vec3, b: Vec3, t: Float) =
        Vec3(lerp(a.x, b.x, t), lerp(a.y, b.y, t), lerp(a.z, b.z, t))
    fun smoothStep(t: Float): Float { val c = clamp01(t); return c * c * (3f - 2f * c) }
    fun moveTowards(current: Float, target: Float, maxDelta: Float): Float {
        val d = target - current
        return if (abs(d) <= maxDelta) target else current + if (d > 0) maxDelta else -maxDelta
    }
    fun wrapAngle(deg: Float): Float {
        var a = deg % 360f
        if (a < 0) a += 360f
        return a
    }
    fun angleDelta(from: Float, to: Float): Float {
        var d = (to - from) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }
}

/** Bounding-sphere-ish quad for 2D sprites, ordered as a convex polygon. */
object Poly2 {
    fun circleVsAabb(cx: Float, cy: Float, r: Float, minX: Float, minY: Float, maxX: Float, maxY: Float): Boolean {
        val nx = MathUtil.clamp(cx, minX, maxX)
        val ny = MathUtil.clamp(cy, minY, maxY)
        val dx = cx - nx
        val dy = cy - ny
        return dx * dx + dy * dy <= r * r
    }

    fun circleVsCircle(ax: Float, ay: Float, ar: Float, bx: Float, by: Float, br: Float): Boolean {
        val dx = ax - bx
        val dy = ay - by
        val r = ar + br
        return dx * dx + dy * dy <= r * r
    }

    fun aabbVsAabb(
        aMinX: Float, aMinY: Float, aMaxX: Float, aMaxY: Float,
        bMinX: Float, bMinY: Float, bMaxX: Float, bMaxY: Float
    ): Boolean = aMinX <= bMaxX && aMaxX >= bMinX && aMinY <= bMaxY && aMaxY >= bMinY
}

// Local import alias to keep call sites short without a wildcard import.
private typealias Vec2 = com.ugse.studio.model.Vec2
