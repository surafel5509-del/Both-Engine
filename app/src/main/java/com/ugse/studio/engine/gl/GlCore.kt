package com.ugse.studio.engine.gl

import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.GLUtils
import android.util.Log
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Terrain
import com.ugse.studio.model.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import kotlin.math.cos
import kotlin.math.sin

/**
 * Thin, dependency-free OpenGL ES 3.0 layer: shader programs with readable
 * compile errors, meshes, textures and a shadow map. Every call goes through
 * here so the renderer stays readable and error reporting is centralised.
 */
object Gl {
    private const val TAG = "UgseGL"

    fun checkError(where: String) {
        var err = GLES30.glGetError()
        while (err != GLES30.GL_NO_ERROR) {
            Log.e(TAG, "GL error 0x${Integer.toHexString(err)} at $where")
            err = GLES30.glGetError()
        }
    }
}

class ShaderProgram(
    vertexSource: String,
    fragmentSource: String,
    val name: String
) {
    val id: Int
    private val uniformCache = HashMap<String, Int>()

    init {
        val vs = compile(GLES30.GL_VERTEX_SHADER, vertexSource, "$name.vert")
        val fs = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSource, "$name.frag")
        id = GLES30.glCreateProgram()
        GLES30.glAttachShader(id, vs)
        GLES30.glAttachShader(id, fs)
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(id)
            GLES30.glDeleteProgram(id)
            throw IllegalStateException("Link failed for $name: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
    }

    private fun compile(type: Int, source: String, label: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("Compile failed for $label: $log")
        }
        return shader
    }

    fun use() { GLES30.glUseProgram(id) }

    fun uniform(name: String): Int = uniformCache.getOrPut(name) {
        GLES30.glGetUniformLocation(id, name)
    }

    fun setFloat(name: String, v: Float) { GLES30.glUniform1f(uniform(name), v) }
    fun setInt(name: String, v: Int) { GLES30.glUniform1i(uniform(name), v) }
    fun setVec2(name: String, x: Float, y: Float) { GLES30.glUniform2f(uniform(name), x, y) }
    fun setVec3(name: String, x: Float, y: Float, z: Float) { GLES30.glUniform3f(uniform(name), x, y, z) }
    fun setVec3(name: String, v: Vec3) = setVec3(name, v.x, v.y, v.z)
    fun setVec4(name: String, x: Float, y: Float, z: Float, w: Float) {
        GLES30.glUniform4f(uniform(name), x, y, z, w)
    }
    fun setMat4(name: String, m: FloatArray) {
        GLES30.glUniformMatrix4fv(uniform(name), 1, false, m, 0)
    }
    fun setFloatArray(name: String, values: FloatArray, count: Int) {
        GLES30.glUniform1fv(uniform(name), count, values, 0)
    }
    fun setVec3Array(name: String, values: FloatArray, count: Int) {
        GLES30.glUniform3fv(uniform(name), count, values, 0)
    }

    fun destroy() = GLES30.glDeleteProgram(id)
}

/** Interleaved vertex buffer: position(3) normal(3) uv(2) colour(4) = 12 floats. */
class Mesh(
    val vertices: FloatArray,
    val indices: IntArray,
    /** Bounding radius around the origin, for frustum/visibility tests. */
    val radius: Float = 1f
) {
    private var vao = 0
    private var vbo = 0
    private var ibo = 0
    var indexCount: Int = indices.size
        private set
    private var uploaded = false

    private val vertexStride = 12 * 4

    fun upload() {
        if (uploaded) return
        val vaoIds = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoIds, 0)
        vao = vaoIds[0]
        GLES30.glBindVertexArray(vao)

        val vboIds = IntArray(1)
        GLES30.glGenBuffers(1, vboIds, 0)
        vbo = vboIds[0]
        val vb: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        vb.put(vertices).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, vb, GLES30.GL_STATIC_DRAW)

        val iboIds = IntArray(1)
        GLES30.glGenBuffers(1, iboIds, 0)
        ibo = iboIds[0]
        val ib: IntBuffer = ByteBuffer.allocateDirect(indices.size * 4)
            .order(ByteOrder.nativeOrder()).asIntBuffer()
        ib.put(indices).position(0)
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo)
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, indices.size * 4, ib, GLES30.GL_STATIC_DRAW)

        bindAttributes()
        GLES30.glBindVertexArray(0)
        uploaded = true
    }

    fun bindAttributes() {
        val stride = vertexStride
        // location 0: aPosition
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        // location 1: aNormal
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, stride, 3 * 4)
        // location 2: aTexCoord
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 2, GLES30.GL_FLOAT, false, stride, 6 * 4)
        // location 3: aColor
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, stride, 8 * 4)
    }

    fun draw() {
        if (!uploaded) upload()
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }

    fun drawLines() {
        if (!uploaded) upload()
        GLES30.glBindVertexArray(vao)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
    }

    fun destroy() {
        if (uploaded) {
            GLES30.glDeleteBuffers(2, intArrayOf(vbo, ibo), 0)
            GLES30.glDeleteVertexArrays(1, intArrayOf(vao), 0)
            uploaded = false
        }
    }
}

/** Builds primitive meshes procedurally - no asset files needed. */
object MeshFactory {
    private const val FLOATS = 12

    private class Builder {
        val verts = ArrayList<Float>(4096)
        val idx = ArrayList<Int>(4096)

        fun vertex(px: Float, py: Float, pz: Float, nx: Float, ny: Float, nz: Float,
                   u: Float, v: Float, r: Float = 1f, g: Float = 1f, b: Float = 1f, a: Float = 1f): Int {
            val start = verts.size / FLOATS
            verts.add(px); verts.add(py); verts.add(pz)
            verts.add(nx); verts.add(ny); verts.add(nz)
            verts.add(u); verts.add(v)
            verts.add(r); verts.add(g); verts.add(b); verts.add(a)
            return start
        }

        fun tri(a: Int, b: Int, c: Int) { idx.add(a); idx.add(b); idx.add(c) }

        fun quad(a: Int, b: Int, c: Int, d: Int) { tri(a, b, c); tri(a, c, d) }

        fun build(radius: Float = 1f): Mesh = Mesh(verts.toFloatArray(), idx.toIntArray(), radius)
    }

    fun cube(): Mesh {
        val b = Builder()
        // 6 faces, each 4 vertices with correct normals and UVs.
        fun face(nx: Float, ny: Float, nz: Float, ux: Float, uy: Float, uz: Float, vx: Float, vy: Float, vz: Float) {
            val i0 = b.vertex(-ux - vx + nx, -uy - vy + ny, -uz - vz + nz, nx, ny, nz, 0f, 0f)
            val i1 = b.vertex(ux - vx + nx, uy - vy + ny, uz - vz + nz, nx, ny, nz, 1f, 0f)
            val i2 = b.vertex(ux + vx + nx, uy + vy + ny, uz + vz + nz, nx, ny, nz, 1f, 1f)
            val i3 = b.vertex(-ux + vx + nx, -uy + vy + ny, -uz + vz + nz, nx, ny, nz, 0f, 1f)
            b.quad(i0, i1, i2, i3)
        }
        face(0.5f, 0f, 0f, 0f, 0.5f, 0f, 0f, 0f, 0.5f)    // +X
        face(-0.5f, 0f, 0f, 0f, 0f, 0.5f, 0f, 0.5f, 0f)   // -X
        face(0f, 0.5f, 0f, 0f, 0f, 0.5f, 0.5f, 0f, 0f)    // +Y
        face(0f, -0.5f, 0f, 0.5f, 0f, 0f, 0f, 0f, 0.5f)   // -Y
        face(0f, 0f, 0.5f, 0.5f, 0f, 0f, 0f, 0.5f, 0f)    // +Z
        face(0f, 0f, -0.5f, 0f, 0.5f, 0f, 0.5f, 0f, 0f)   // -Z
        return b.build(0.87f)
    }

    fun plane(size: Float = 1f, segments: Int = 1): Mesh {
        val b = Builder()
        val half = size / 2f
        val ids = Array(segments + 1) { i ->
            Array(segments + 1) { j ->
                val x = -half + size * i / segments
                val z = -half + size * j / segments
                b.vertex(x, 0f, z, 0f, 1f, 0f, i.toFloat() / segments, j.toFloat() / segments)
            }
        }
        for (i in 0 until segments) for (j in 0 until segments) {
            b.quad(ids[i][j], ids[i + 1][j], ids[i + 1][j + 1], ids[i][j + 1])
        }
        return b.build(size)
    }

    fun sphere(radius: Float = 0.5f, rings: Int = 24, sectors: Int = 32): Mesh {
        val b = Builder()
        val grid = Array(rings + 1) { r ->
            val phi = Math.PI * r / rings
            Array(sectors + 1) { s ->
                val theta = 2.0 * Math.PI * s / sectors
                val x = (sin(phi) * cos(theta)).toFloat()
                val y = cos(phi).toFloat()
                val z = (sin(phi) * sin(theta)).toFloat()
                b.vertex(x * radius, y * radius, z * radius, x, y, z,
                    s.toFloat() / sectors, r.toFloat() / rings)
            }
        }
        for (r in 0 until rings) for (s in 0 until sectors) {
            b.quad(grid[r][s], grid[r][s + 1], grid[r + 1][s + 1], grid[r + 1][s])
        }
        return b.build(radius)
    }

    fun cylinder(radius: Float = 0.5f, height: Float = 1f, sectors: Int = 24): Mesh {
        val b = Builder()
        val half = height / 2f
        val topCenter = b.vertex(0f, half, 0f, 0f, 1f, 0f, 0.5f, 0.5f)
        val bottomCenter = b.vertex(0f, -half, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
        val top = ArrayList<Int>()
        val bottom = ArrayList<Int>()
        for (s in 0..sectors) {
            val ang = 2.0 * Math.PI * s / sectors
            val x = (cos(ang) * radius).toFloat()
            val z = (sin(ang) * radius).toFloat()
            top.add(b.vertex(x, half, z, 0f, 1f, 0f, s.toFloat() / sectors, 1f))
            bottom.add(b.vertex(x, -half, z, 0f, -1f, 0f, s.toFloat() / sectors, 0f))
        }
        for (s in 0 until sectors) {
            b.tri(topCenter, top[s + 1], top[s])
            b.tri(bottomCenter, bottom[s], bottom[s + 1])
        }
        // Side wall with smooth normals.
        val wallTop = ArrayList<Int>()
        val wallBottom = ArrayList<Int>()
        for (s in 0..sectors) {
            val ang = 2.0 * Math.PI * s / sectors
            val nx = cos(ang).toFloat()
            val nz = sin(ang).toFloat()
            wallTop.add(b.vertex(nx * radius, half, nz * radius, nx, 0f, nz, s.toFloat() / sectors, 1f))
            wallBottom.add(b.vertex(nx * radius, -half, nz * radius, nx, 0f, nz, s.toFloat() / sectors, 0f))
        }
        for (s in 0 until sectors) {
            b.quad(wallBottom[s], wallBottom[s + 1], wallTop[s + 1], wallTop[s])
        }
        return b.build(maxOf(radius, half) * 1.5f)
    }

    fun cone(radius: Float = 0.5f, height: Float = 1f, sectors: Int = 24): Mesh {
        val b = Builder()
        val half = height / 2f
        val apex = b.vertex(0f, half, 0f, 0f, 1f, 0f, 0.5f, 1f)
        val baseCenter = b.vertex(0f, -half, 0f, 0f, -1f, 0f, 0.5f, 0.5f)
        val ring = ArrayList<Int>()
        for (s in 0..sectors) {
            val ang = 2.0 * Math.PI * s / sectors
            val x = (cos(ang) * radius).toFloat()
            val z = (sin(ang) * radius).toFloat()
            ring.add(b.vertex(x, -half, z, 0f, -1f, 0f, s.toFloat() / sectors, 0f))
        }
        for (s in 0 until sectors) {
            b.tri(apex, ring[s + 1], ring[s])
            b.tri(baseCenter, ring[s], ring[s + 1])
        }
        return b.build(height)
    }

    fun capsule(radius: Float = 0.35f, height: Float = 1f, rings: Int = 10, sectors: Int = 20): Mesh {
        val b = Builder()
        val halfBody = (height / 2f - radius).coerceAtLeast(0.01f)
        val grid = ArrayList<List<Int>>()
        val totalRings = rings * 2 + 2
        for (r in 0..totalRings) {
            val t = r.toFloat() / totalRings
            // Upper hemisphere, cylinder, lower hemisphere.
            val (y, ny, nz2) = when {
                r <= rings -> {
                    val a = Math.PI / 2 * (1 - r.toFloat() / rings)
                    Triple(halfBody + (radius * sin(a)).toFloat(), cos(a).toFloat(), sin(a).toFloat())
                }
                r <= rings * 2 -> Triple(
                    halfBody - (2 * halfBody) * ((r - rings).toFloat() / rings), 0f, 1f
                )
                else -> {
                    val a = -Math.PI / 2 * ((r - rings * 2).toFloat() / (totalRings - rings * 2))
                    Triple(-halfBody + (radius * sin(a)).toFloat(), cos(a).toFloat(), sin(a).toFloat())
                }
            }
            val ring = ArrayList<Int>()
            for (s in 0..sectors) {
                val ang = 2.0 * Math.PI * s / sectors
                val nx = (cos(ang) * nz2).toFloat()
                val nz = (sin(ang) * nz2).toFloat()
                ring.add(
                    b.vertex(nx * radius, y, nz * radius, nx, ny, nz,
                        s.toFloat() / sectors, t)
                )
            }
            grid.add(ring)
        }
        for (r in 0 until totalRings) for (s in 0 until sectors) {
            b.quad(grid[r][s], grid[r][s + 1], grid[r + 1][s + 1], grid[r + 1][s])
        }
        return b.build(height)
    }

    fun torus(major: Float = 0.6f, minor: Float = 0.22f, majorSegments: Int = 32, minorSegments: Int = 16): Mesh {
        val b = Builder()
        val grid = Array(majorSegments + 1) { i ->
            val u = 2.0 * Math.PI * i / majorSegments
            Array(minorSegments + 1) { j ->
                val v = 2.0 * Math.PI * j / minorSegments
                val cx = cos(u) * (major + minor * cos(v))
                val cy = sin(v) * minor
                val cz = sin(u) * (major + minor * cos(v))
                val nx = cos(u) * cos(v)
                val ny = sin(v)
                val nz = sin(u) * cos(v)
                b.vertex(cx.toFloat(), cy.toFloat(), cz.toFloat(),
                    nx.toFloat(), ny.toFloat(), nz.toFloat(),
                    i.toFloat() / majorSegments, j.toFloat() / minorSegments)
            }
        }
        for (i in 0 until majorSegments) for (j in 0 until minorSegments) {
            b.quad(grid[i][j], grid[i + 1][j], grid[i + 1][j + 1], grid[i][j + 1])
        }
        return b.build(major + minor)
    }

    /** Terrain from a [Terrain] component; vertex colours encode height bands. */
    fun terrain(terrain: Terrain): Mesh {
        val b = Builder()
        val res = terrain.resolution.coerceIn(2, 129)
        val size = terrain.size
        val half = size / 2f
        val heights = terrain.heights
        fun heightAt(i: Int, j: Int): Float {
            val idx = j * res + i
            val normalized = heights.getOrNull(idx) ?: 0f
            return normalized * terrain.maxHeight
        }
        val base = when (terrain.theme) {
            "sand" -> Triple(0.82f, 0.74f, 0.5f)
            "rock" -> Triple(0.55f, 0.55f, 0.6f)
            "snow" -> Triple(0.92f, 0.95f, 1f)
            else -> Triple(0.35f, 0.7f, 0.35f)
        }
        val ids = Array(res) { i ->
            Array(res) { j ->
                val x = -half + size * i / (res - 1)
                val z = -half + size * j / (res - 1)
                val y = heightAt(i, j)
                val hl = heightAt((i - 1).coerceAtLeast(0), j)
                val hr = heightAt((i + 1).coerceAtMost(res - 1), j)
                val hd = heightAt(i, (j - 1).coerceAtLeast(0))
                val hu = heightAt(i, (j + 1).coerceAtMost(res - 1))
                val n = Vec3(hl - hr, 2f * size / (res - 1), hd - hu).normalized()
                val band = (y / terrain.maxHeight.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                val r = base.first * (0.55f + 0.45f * band)
                val g = base.second * (0.55f + 0.45f * band)
                val bl = base.third * (0.55f + 0.45f * band)
                b.vertex(x, y, z, n.x, n.y, n.z,
                    i.toFloat() / (res - 1) * 4f, j.toFloat() / (res - 1) * 4f, r, g, bl, 1f)
            }
        }
        for (i in 0 until res - 1) for (j in 0 until res - 1) {
            b.quad(ids[i][j], ids[i + 1][j], ids[i + 1][j + 1], ids[i][j + 1])
        }
        return b.build(size)
    }

    fun forPrimitive(mesh: PrimitiveMesh): Mesh = when (mesh) {
        PrimitiveMesh.Sphere -> sphere()
        PrimitiveMesh.Plane -> plane(10f, 1)
        PrimitiveMesh.Cylinder -> cylinder()
        PrimitiveMesh.Capsule -> capsule()
        PrimitiveMesh.Cone -> cone()
        PrimitiveMesh.Torus -> torus()
        else -> cube()
    }

    /** Unit quad in XY plane, centred, for sprites/UI (uv 0..1, +Z normal). */
    fun quad(): Mesh {
        val b = Builder()
        // V is flipped (1 at the bottom vertex) because the 2D camera uses a
        // y-down projection: without it, sprites would render upside down.
        val i0 = b.vertex(-0.5f, -0.5f, 0f, 0f, 0f, 1f, 0f, 0f)
        val i1 = b.vertex(0.5f, -0.5f, 0f, 0f, 0f, 1f, 1f, 0f)
        val i2 = b.vertex(0.5f, 0.5f, 0f, 0f, 0f, 1f, 1f, 1f)
        val i3 = b.vertex(-0.5f, 0.5f, 0f, 0f, 0f, 1f, 0f, 1f)
        b.quad(i0, i1, i2, i3)
        return b.build(0.71f)
    }

    /** Skybox cube (inverted normals, no lighting). */
    fun skyCube(): Mesh {
        val b = Builder()
        fun face(nx: Float, ny: Float, nz: Float, ux: Float, uy: Float, uz: Float, vx: Float, vy: Float, vz: Float) {
            val i0 = b.vertex(-ux - vx, -uy - vy, -uz - vz, -nx, -ny, -nz, 0f, 0f)
            val i1 = b.vertex(ux - vx, uy - vy, uz - vz, -nx, -ny, -nz, 1f, 0f)
            val i2 = b.vertex(ux + vx, uy + vy, uz + vz, -nx, -ny, -nz, 1f, 1f)
            val i3 = b.vertex(-ux + vx, -uy + vy, -uz + vz, -nx, -ny, -nz, 0f, 1f)
            b.quad(i0, i1, i2, i3)
        }
        face(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)
        face(-1f, 0f, 0f, 0f, 0f, 1f, 0f, 1f, 0f)
        face(0f, 1f, 0f, 0f, 0f, 1f, 1f, 0f, 0f)
        face(0f, -1f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
        face(0f, 0f, 1f, 1f, 0f, 0f, 0f, 1f, 0f)
        face(0f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, 0f)
        return b.build(1.73f)
    }
}

/** GPU texture with reference counting so assets can be unloaded. */
class Texture(
    val id: Int,
    val width: Int,
    val height: Int,
    val label: String
) {
    var refs: Int = 1

    fun destroy() {
        if (id != 0) GLES30.glDeleteTextures(1, intArrayOf(id), 0)
    }
}

/** Creates GL textures from bitmaps, keyed by asset id, with an LRU-ish trim. */
class TextureCache(private val maxTextures: Int = 96) {
    private val cache = LinkedHashMap<String, Texture>(16, 0.75f, true)
    private var white: Texture? = null

    fun whiteTexture(): Texture {
        white?.let { return it }
        val bmp = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.WHITE)
        val t = upload(bmp, "white")
        bmp.recycle()
        white = t
        return t
    }

    fun get(key: String, provider: () -> Bitmap?): Texture? {
        cache[key]?.let { return it }
        val bmp = provider() ?: return null
        val tex = try {
            upload(bmp, key)
        } finally {
            bmp.recycle()
        }
        cache[key] = tex
        trim()
        return tex
    }

    private fun upload(bitmap: Bitmap, label: String): Texture {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ids[0])
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_REPEAT)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_REPEAT)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        return Texture(ids[0], bitmap.width, bitmap.height, label)
    }

    /** Previews for editor panels reuse the same cache. */
    private fun trim() {
        while (cache.size > maxTextures) {
            val eldest = cache.entries.firstOrNull() ?: break
            cache.remove(eldest.key)
            eldest.value.destroy()
        }
    }

    fun clear() {
        cache.values.forEach { it.destroy() }
        cache.clear()
        white?.destroy()
        white = null
    }

    val size: Int get() = cache.size
}

/**
 * Depth-only shadow map for a single directional light (2048² or 1024² on
 * low-end devices). Rendered with a light-space orthographic projection.
 */
class ShadowMap(size: Int = 1024) {
    val size = size.coerceIn(512, 2048)
    private var fbo = 0
    private var depthTexture = 0
    var initialized = false
        private set

    fun init() {
        if (initialized) return
        val fboIds = IntArray(1)
        GLES30.glGenFramebuffers(1, fboIds, 0)
        fbo = fboIds[0]
        val texIds = IntArray(1)
        GLES30.glGenTextures(1, texIds, 0)
        depthTexture = texIds[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTexture)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_DEPTH_COMPONENT24, this.size, this.size, 0,
            GLES30.GL_DEPTH_COMPONENT, GLES30.GL_UNSIGNED_INT, null
        )
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT,
            GLES30.GL_TEXTURE_2D, depthTexture, 0
        )
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            Log.w("UgseGL", "Shadow framebuffer incomplete: 0x${Integer.toHexString(status)}")
        }
        GLES30.glDrawBuffers(0, IntArray(0), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        initialized = true
    }

    fun begin() {
        init()
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo)
        GLES30.glViewport(0, 0, size, size)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    fun end() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    }

    fun bind(unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, depthTexture)
    }

    fun destroy() {
        if (!initialized) return
        GLES30.glDeleteFramebuffers(1, intArrayOf(fbo), 0)
        GLES30.glDeleteTextures(1, intArrayOf(depthTexture), 0)
        initialized = false
    }
}
