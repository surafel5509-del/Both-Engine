package com.ugse.studio.script

import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.model.Vec3

/** Runtime value of the UGSE Script language. */
sealed class Value {
    data class Num(val value: Double) : Value()
    data class Str(val value: String) : Value()
    data class Bool(val value: Boolean) : Value()
    object Null : Value()
    data class Obj(val runtime: ObjectRuntime) : Value()
    data class ListV(val items: MutableList<Value>) : Value()

    fun asDouble(): Double = when (this) {
        is Num -> value
        is Bool -> if (value) 1.0 else 0.0
        is Str -> value.toDoubleOrNull() ?: 0.0
        is ListV -> items.size.toDouble()
        else -> 0.0
    }

    fun asFloat(): Float = asDouble().toFloat()

    fun asInt(): Int = asDouble().toInt()

    fun asString(): String = when (this) {
        is Num -> Numbers.toIntString(value)
        is Str -> value
        is Bool -> value.toString()
        is ListV -> items.joinToString(", ") { it.asString() }
        is Obj -> runtime.name
        Null -> "null"
    }

    fun truthy(): Boolean = when (this) {
        is Bool -> value
        is Num -> Numbers.truthy(value)
        is Str -> value.isNotEmpty()
        Null -> false
        is Obj -> true
        is ListV -> items.isNotEmpty()
    }

    fun vec3OrSelf(): Vec3 = when (this) {
        is ListV -> Vec3(
            items.getOrNull(0)?.asFloat() ?: 0f,
            items.getOrNull(1)?.asFloat() ?: 0f,
            items.getOrNull(2)?.asFloat() ?: 0f
        )
        else -> Vec3(asFloat(), 0f, 0f)
    }

    companion object {
        val Zero = Num(0.0)
        val One = Num(1.0)
        fun of(v: Double) = Num(v)
        fun of(v: Float) = Num(v.toDouble())
        fun of(v: Int) = Num(v.toDouble())
        fun of(v: Boolean) = Bool(v)
        fun of(v: String) = Str(v)
        fun ofNullable(v: ObjectRuntime?) = if (v == null) Null else Obj(v)
    }
}

/**
 * Everything the script runtime needs from the app. Keeping this an interface
 * means script behaviour is unit-testable without Android, and the same builtins
 * power the editor console and the exported player.
 */
interface ScriptHost {
    val world: World

    /** Object the currently running script instance belongs to. */
    fun selfObject(): ObjectRuntime?

    fun log(level: String, message: String)

    /** Returns the asset id for an asset display name (or a raw id). */
    fun resolveAsset(name: String): String?

    fun playSound(assetId: String, volume: Float, loop: Boolean)

    fun stopAudio(assetId: String? = null)

    fun loadScene(nameOrId: String)

    fun restartScene()

    fun requestText(objectName: String, text: String)

    fun haptic(millis: Int)

    fun quitToMenu()

    fun setScreenShake(strength: Float, duration: Float)
}

/** Thrown when a script exceeds its per-frame budget; caught by the host. */
class ScriptTimeoutException(message: String) : RuntimeException(message)

/** Thrown by `destroy(self)` to abort the remaining script flow. */
class DestroyedException : RuntimeException(null, null, false, false)

class ReturnSignal(val value: Value?) : RuntimeException(null, null, false, false)
class BreakSignal : RuntimeException(null, null, false, false)
class ContinueSignal : RuntimeException(null, null, false, false)

class RuntimeScriptError(message: String, val line: Int, val column: Int) : RuntimeException(message)
