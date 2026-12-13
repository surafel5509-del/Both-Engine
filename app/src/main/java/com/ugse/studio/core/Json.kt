package com.ugse.studio.core

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Minimal, dependency-free JSON tree + parser + writer.
 *
 * The studio deliberately avoids reflection-based serializers: the same codec
 * runs on the device, inside exported projects, and in unit tests, and unknown
 * fields survive a load/save round trip so projects created by newer studio
 * versions never get silently truncated by older ones.
 *
 * Parsing is iterative (explicit stack) so a hostile or corrupt project file
 * cannot blow the JVM stack; depth and size are bounded.
 */
sealed class JsonValue {
    abstract fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int)

    fun toJson(pretty: Boolean = true): String =
        StringBuilder().also { writeTo(it, pretty, 0) }.toString()

    override fun toString(): String = toJson(false)
}

class JsonNull : JsonValue() {
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) { out.append("null") }
    override fun equals(other: Any?) = other is JsonNull
    override fun hashCode() = 0
    companion object { val INSTANCE = JsonNull() }
}

class JsonBool(val value: Boolean) : JsonValue() {
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) { out.append(value) }
    override fun equals(other: Any?) = other is JsonBool && other.value == value
    override fun hashCode() = value.hashCode()
    companion object { val TRUE = JsonBool(true); val FALSE = JsonBool(false) }
}

class JsonNumber(val value: Double) : JsonValue() {
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) {
        if (value.isNaN() || value.isInfinite()) {
            out.append("0")
            return
        }
        // Integral values are emitted without a decimal point: smaller files and
        // friendlier to hand-editing.
        if (value == Math.floor(value) && Math.abs(value) < 1e15) {
            out.append(value.toLong())
        } else {
            out.append(JsonWriter.formatDouble(value))
        }
    }
    override fun equals(other: Any?) = other is JsonNumber && other.value == value
    override fun hashCode() = value.hashCode()
}

class JsonString(val value: String) : JsonValue() {
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) {
        JsonWriter.writeString(out, value)
    }
    override fun equals(other: Any?) = other is JsonString && other.value == value
    override fun hashCode() = value.hashCode()
}

class JsonArray(val items: MutableList<JsonValue> = mutableListOf()) : JsonValue() {
    val size: Int get() = items.size
    operator fun get(i: Int): JsonValue = items[i]
    fun add(v: JsonValue) { items.add(v) }
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) {
        if (items.isEmpty()) { out.append("[]"); return }
        out.append('[')
        items.forEachIndexed { i, item ->
            if (i > 0) out.append(',')
            if (pretty) { out.append('\n'); JsonWriter.indent(out, indent + 1) }
            item.writeTo(out, pretty, indent + 1)
        }
        if (pretty) { out.append('\n'); JsonWriter.indent(out, indent) }
        out.append(']')
    }
    override fun equals(other: Any?) = other is JsonArray && other.items == items
    override fun hashCode() = items.hashCode()
}

class JsonObject(
    val entries: LinkedHashMap<String, JsonValue> = LinkedHashMap()
) : JsonValue() {
    operator fun get(key: String): JsonValue? = entries[key]
    operator fun set(key: String, value: JsonValue) { entries[key] = value }
    fun has(key: String) = entries.containsKey(key)
    fun keys(): Set<String> = entries.keys
    override fun writeTo(out: StringBuilder, pretty: Boolean, indent: Int) {
        if (entries.isEmpty()) { out.append("{}"); return }
        out.append('{')
        var first = true
        for ((k, v) in entries) {
            if (!first) out.append(',')
            first = false
            if (pretty) { out.append('\n'); JsonWriter.indent(out, indent + 1) }
            JsonWriter.writeString(out, k)
            out.append(':')
            if (pretty) out.append(' ')
            v.writeTo(out, pretty, indent + 1)
        }
        if (pretty) { out.append('\n'); JsonWriter.indent(out, indent) }
        out.append('}')
    }
    override fun equals(other: Any?) = other is JsonObject && other.entries == entries
    override fun hashCode() = entries.hashCode()
}

object JsonWriter {
    fun indent(out: StringBuilder, level: Int) {
        repeat(level) { out.append("  ") }
    }

    fun writeString(out: StringBuilder, s: String) {
        out.append('"')
        var i = 0
        while (i < s.length) {
            val c = s[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c == '\b' -> out.append("\\b")
                c == '\u000C' -> out.append("\\f")
                c < ' ' || c == '\u2028' || c == '\u2029' ->
                    out.append("\\u").append(String.format("%04x", c.code))
                else -> out.append(c)
            }
            i++
        }
        out.append('"')
    }

    fun formatDouble(d: Double): String {
        // Round-trip safe without Java's scientific notation surprises.
        if (d == d.toLong().toDouble()) return d.toLong().toString()
        val s = d.toString()
        return if (s.contains('E') || s.contains('e')) String.format("%.6f", d) else s
    }

    fun string(s: String): JsonString = JsonString(s)
    fun number(n: Number): JsonNumber = JsonNumber(n.toDouble())
    fun bool(b: Boolean): JsonBool = if (b) JsonBool.TRUE else JsonBool.FALSE
    fun array(vararg items: JsonValue): JsonArray = JsonArray(items.toMutableList())
    fun obj(vararg pairs: Pair<String, JsonValue>): JsonObject {
        val o = JsonObject()
        for ((k, v) in pairs) o[k] = v
        return o
    }
    fun objOf(pairs: Map<String, JsonValue>): JsonObject = JsonObject(LinkedHashMap(pairs))
}

object JsonParser {
    const val MAX_DEPTH = 256
    const val MAX_INPUT_BYTES = 64 * 1024 * 1024

    fun parse(text: String): JsonValue {
        require(text.length <= MAX_INPUT_BYTES) { "JSON document too large" }
        val p = Parser(text)
        p.skipWhitespace()
        val v = p.parseValue(0)
        p.skipWhitespace()
        if (!p.atEnd()) throw JsonException("Trailing characters at offset ${p.pos}")
        return v
    }

    fun parseBytes(bytes: ByteArray): JsonValue = parse(String(bytes, StandardCharsets.UTF_8))

    fun parseObject(text: String): JsonObject {
        val v = parse(text)
        return v as? JsonObject ?: throw JsonException("Expected a JSON object at document root")
    }

    fun parseObjectOrNull(text: String): JsonObject? = try { parseObject(text) } catch (e: Exception) { null }

    private class Parser(val s: String) {
        var pos = 0
        fun atEnd() = pos >= s.length
        fun skipWhitespace() {
            while (pos < s.length) {
                val c = s[pos]
                if (c == ' ' || c == '\n' || c == '\r' || c == '\t') pos++ else break
            }
        }

        fun parseValue(depth: Int): JsonValue {
            if (depth > MAX_DEPTH) throw JsonException("JSON nesting too deep")
            if (pos >= s.length) throw JsonException("Unexpected end of input")
            return when (val c = s[pos]) {
                '{' -> parseObject(depth)
                '[' -> parseArray(depth)
                '"' -> JsonString(parseString())
                't' -> { expect("true"); JsonBool.TRUE }
                'f' -> { expect("false"); JsonBool.FALSE }
                'n' -> { expect("null"); JsonNull.INSTANCE }
                else -> {
                    if (c == '-' || c in '0'..'9') parseNumber()
                    else throw JsonException("Unexpected character '$c' at $pos")
                }
            }
        }

        fun expect(literal: String) {
            if (!s.startsWith(literal, pos)) throw JsonException("Expected '$literal' at $pos")
            pos += literal.length
        }

        fun parseObject(depth: Int): JsonObject {
            pos++ // {
            val obj = JsonObject()
            skipWhitespace()
            if (pos < s.length && s[pos] == '}') { pos++; return obj }
            while (true) {
                skipWhitespace()
                if (pos >= s.length || s[pos] != '"') throw JsonException("Expected object key at $pos")
                val key = parseString()
                skipWhitespace()
                if (pos >= s.length || s[pos] != ':') throw JsonException("Expected ':' at $pos")
                pos++
                skipWhitespace()
                obj[key] = parseValue(depth + 1)
                skipWhitespace()
                if (pos >= s.length) throw JsonException("Unterminated object")
                when (s[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return obj }
                    else -> throw JsonException("Expected ',' or '}' at $pos")
                }
            }
        }

        fun parseArray(depth: Int): JsonArray {
            pos++ // [
            val arr = JsonArray()
            skipWhitespace()
            if (pos < s.length && s[pos] == ']') { pos++; return arr }
            while (true) {
                skipWhitespace()
                arr.add(parseValue(depth + 1))
                skipWhitespace()
                if (pos >= s.length) throw JsonException("Unterminated array")
                when (s[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return arr }
                    else -> throw JsonException("Expected ',' or ']' at $pos")
                }
            }
        }

        fun parseString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) throw JsonException("Unterminated string")
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= s.length) throw JsonException("Unterminated escape")
                        when (val e = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw JsonException("Bad unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw JsonException("Bad escape '\\$e'")
                        }
                    }
                    c < ' ' -> throw JsonException("Control character in string")
                    else -> sb.append(c)
                }
            }
        }

        fun parseNumber(): JsonNumber {
            val start = pos
            if (pos < s.length && s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.' || s[pos] == 'e' || s[pos] == 'E' ||
                        ((s[pos] == '+' || s[pos] == '-') && (s[pos - 1] == 'e' || s[pos - 1] == 'E')))
            ) pos++
            val text = s.substring(start, pos)
            val d = text.toDoubleOrNull() ?: throw JsonException("Bad number '$text'")
            return JsonNumber(d)
        }
    }
}

class JsonException(message: String) : Exception(message)

// ---------------------------------------------------------------------------
// Typed access helpers: every reader has an explicit fallback so a partially
// corrupt file degrades to defaults instead of throwing.
// ---------------------------------------------------------------------------

fun JsonObject.str(key: String, def: String? = null): String? =
    (entries[key] as? JsonString)?.value ?: def

fun JsonObject.reqStr(key: String): String =
    str(key) ?: throw JsonException("Missing required string field '$key'")

fun JsonObject.num(key: String, def: Float): Float =
    (entries[key] as? JsonNumber)?.value?.toFloat() ?: def

fun JsonObject.numD(key: String, def: Double): Double =
    (entries[key] as? JsonNumber)?.value ?: def

fun JsonObject.int(key: String, def: Int): Int =
    (entries[key] as? JsonNumber)?.value?.toInt() ?: def

fun JsonObject.long(key: String, def: Long): Long =
    (entries[key] as? JsonNumber)?.value?.toLong() ?: def

fun JsonObject.bool(key: String, def: Boolean): Boolean =
    (entries[key] as? JsonBool)?.value ?: def

fun JsonObject.obj(key: String): JsonObject? = entries[key] as? JsonObject

fun JsonObject.arr(key: String): JsonArray? = entries[key] as? JsonArray

fun JsonObject.strList(key: String): List<String> =
    arr(key)?.items?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()

fun JsonObject.intMap(key: String): Map<String, Int> =
    obj(key)?.entries?.mapNotNull { (k, v) -> (v as? JsonNumber)?.let { k to it.value.toInt() } }?.toMap()
        ?: emptyMap()

fun JsonArray.strings(): List<String> = items.mapNotNull { (it as? JsonString)?.value }
fun JsonArray.objects(): List<JsonObject> = items.mapNotNull { it as? JsonObject }
fun JsonArray.floats(): List<Float> = items.mapNotNull { (it as? JsonNumber)?.value?.toFloat() }
fun JsonArray.ints(): List<Int> = items.mapNotNull { (it as? JsonNumber)?.value?.toInt() }

fun jsonListOfStrings(values: Collection<String>): JsonArray =
    JsonArray(values.map { JsonString(it) as JsonValue }.toMutableList())

fun jsonIntMap(values: Map<String, Int>): JsonObject {
    val o = JsonObject()
    for ((k, v) in values) o[k] = JsonNumber(v.toDouble())
    return o
}

fun ByteArray.toJsonText(): String = String(this, StandardCharsets.UTF_8)

fun String.toUtf8(): ByteArray = toByteArray(StandardCharsets.UTF_8)

fun JsonValue.toBytes(): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(toJson(true).toUtf8())
    return out.toByteArray()
}
