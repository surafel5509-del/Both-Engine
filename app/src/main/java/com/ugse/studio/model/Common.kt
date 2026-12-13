package com.ugse.studio.model

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** 2-component vector, unit-agnostic (pixels in the 2D editor, UV elsewhere). */
data class Vec2(val x: Float = 0f, val y: Float = 0f) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    fun length() = sqrt(x * x + y * y)
    fun normalized(): Vec2 {
        val l = length()
        return if (l < 1e-5f) Vec2(0f, 0f) else Vec2(x / l, y / l)
    }
    fun distanceTo(o: Vec2) = (this - o).length()
    fun rotated(degrees: Float): Vec2 {
        val r = Math.toRadians(degrees.toDouble())
        val c = cos(r).toFloat(); val s = sin(r).toFloat()
        return Vec2(x * c - y * s, x * s + y * c)
    }
    companion object {
        val Zero = Vec2(0f, 0f)
        val One = Vec2(1f, 1f)
        fun of(x: Number, y: Number) = Vec2(x.toFloat(), y.toFloat())
    }
}

/** 3-component vector: world units for 3D, Euler angles in degrees for rotation. */
data class Vec3(val x: Float = 0f, val y: Float = 0f, val z: Float = 0f) {
    operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
    operator fun times(s: Float) = Vec3(x * s, y * s, z * s)
    operator fun unaryMinus() = Vec3(-x, -y, -z)
    fun dot(o: Vec3) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec3) = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(x * x + y * y + z * z)
    fun normalized(): Vec3 {
        val l = length()
        return if (l < 1e-6f) Vec3(0f, 0f, 0f) else Vec3(x / l, y / l, z / l)
    }
    fun distanceTo(o: Vec3) = (this - o).length()
    val xy: Vec2 get() = Vec2(x, y)
    companion object {
        val Zero = Vec3(0f, 0f, 0f)
        val One = Vec3(1f, 1f, 1f)
        val Up = Vec3(0f, 1f, 0f)
        fun of(v: Float) = Vec3(v, v, v)
    }
}

/** Linear RGBA colour, stored as sRGB 0..1 components. */
data class Rgba(
    val r: Float = 1f,
    val g: Float = 1f,
    val b: Float = 1f,
    val a: Float = 1f
) {
    fun toArgbInt(): Int {
        val ri = (r.coerceIn(0f, 1f) * 255).roundToInt()
        val gi = (g.coerceIn(0f, 1f) * 255).roundToInt()
        val bi = (b.coerceIn(0f, 1f) * 255).roundToInt()
        val ai = (a.coerceIn(0f, 1f) * 255).roundToInt()
        return (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    /** `#AARRGGBB`, matching [parse] and Android's Color conventions. */
    fun hex(): String = String.format("#%02X%02X%02X%02X",
        (a * 255).roundToInt().coerceIn(0, 255),
        (r * 255).roundToInt().coerceIn(0, 255),
        (g * 255).roundToInt().coerceIn(0, 255),
        (b * 255).roundToInt().coerceIn(0, 255))

    companion object {
        val White = Rgba(1f, 1f, 1f, 1f)
        val Black = Rgba(0f, 0f, 0f, 1f)
        val Clear = Rgba(0f, 0f, 0f, 0f)
        fun fromArgb(argb: Int): Rgba = Rgba(
            ((argb shr 16) and 0xFF) / 255f,
            ((argb shr 8) and 0xFF) / 255f,
            (argb and 0xFF) / 255f,
            ((argb ushr 24) and 0xFF) / 255f
        )
        /** Accepts #RGB, #RRGGBB and #AARRGGBB. */
        fun parse(text: String): Rgba? {
            val t = text.trim().removePrefix("#")
            return try {
                when (t.length) {
                    3 -> fromArgb(
                        (0xFF shl 24) or
                            (t[0].digit() * 17 shl 16) or
                            (t[1].digit() * 17 shl 8) or
                            (t[2].digit() * 17)
                    )
                    6 -> fromArgb((0xFF shl 24) or t.toInt(16))
                    8 -> fromArgb(t.toLong(16).toInt())
                    else -> null
                }
            } catch (e: Exception) {
                null
            }
        }
        private fun Char.digit(): Int = Character.digit(this, 16)
    }
}

/** Deterministic id generator so generated projects diff cleanly. */
object Ids {
    private var counter = 0

    fun next(prefix: String): String {
        counter = (counter + 1) and 0x7FFFFFFF
        val t = System.currentTimeMillis()
        return "$prefix-${t.toString(36)}-${counter.toString(36)}"
    }

    fun short(): String = next("id").takeLast(8)
}
