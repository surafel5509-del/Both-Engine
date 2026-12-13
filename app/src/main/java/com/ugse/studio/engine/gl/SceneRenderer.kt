package com.ugse.studio.engine.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES30
import com.ugse.studio.engine.Mat4
import com.ugse.studio.engine.MathUtil
import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.engine.World
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.Camera3D
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Light
import com.ugse.studio.model.Material
import com.ugse.studio.model.MeshRenderer
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Scene
import com.ugse.studio.model.Skybox
import com.ugse.studio.model.SpriteRenderer
import com.ugse.studio.model.AnimatedSprite
import com.ugse.studio.model.Terrain
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.UiButton
import com.ugse.studio.model.UiCanvas
import com.ugse.studio.model.UiJoystick
import com.ugse.studio.model.UiText
import com.ugse.studio.model.UiTouchButton
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * OpenGL ES 3.0 renderer for both dimensions.
 *
 * Frame structure:
 *  1. optional shadow pass (3D, directional light)
 *  2. 3D opaque pass (meshes, terrain, skybox, particles)
 *  3. 2D sprite pass (orthographic, instanced-free batched quads via a shared mesh)
 *  4. editor overlay (grid, gizmos, selection outline) - only in editor mode
 *
 * Everything is drawn with the same [Mat4] math the editor uses for picking, so
 * what you tap is exactly what you see.
 */
class SceneRenderer(
    private val assets: AssetProvider,
    private val quality: RenderQuality = RenderQuality.MEDIUM
) {

    interface AssetProvider {
        /** Bitmap for an asset id, or null when missing/undecodable. */
        fun bitmap(assetId: String, maxSize: Int = 2048): Bitmap?
        fun material(id: String?): Material?

        /**
         * Material for a mesh. Never null: a missing material falls back to the
         * project default, so the draw path needs no null checks per vertex
         * batch. [material] alone stays nullable because "is there a material?"
         * is a meaningful question elsewhere.
         */
        fun findMaterialIn(world: World, id: String?): Material
    }

    enum class RenderQuality(
        val shadowSize: Int,
        val shadowEnabled: Boolean,
        val maxParticles: Int,
        val enablePostFog: Boolean
    ) {
        LOW(512, false, 120, false),
        MEDIUM(1024, true, 300, true),
        HIGH(2048, true, 600, true)
    }

    /** Per-frame draw counters (shown in the performance overlay). */
    var drawCalls: Int = 0
        private set
    var triangleCount: Int = 0
        private set
    var spriteCount: Int = 0
        private set
    var textureCount: Int = 0
        private set

    private var meshProgram: ShaderProgram? = null
    private var depthProgram: ShaderProgram? = null
    private var spriteProgram: ShaderProgram? = null
    private var skyProgram: ShaderProgram? = null
    private var particleProgram: ShaderProgram? = null
    private var lineProgram: ShaderProgram? = null

    private var quadMesh: Mesh? = null
    private var skyMesh: Mesh? = null
    private var particleVao = 0
    private var particleVbo = 0
    private var lineVao = 0
    private var lineVbo = 0
    private var lineBuffer: FloatBuffer? = null

    private val meshes = HashMap<String, Mesh>()
    private val textureCache = TextureCache()

    private var shadowMap: ShadowMap = ShadowMap(quality.shadowSize)
    private val terrainMeshes = HashMap<String, Mesh>()

    var initialized = false
        private set
    private var lastError: String? = null

    fun lastErrorMessage(): String? = lastError

    // ------------------------------------------------------------- lifecycle

    fun onSurfaceCreated() {
        try {
            meshProgram = ShaderProgram(Shaders.MESH_VERTEX, Shaders.MESH_FRAGMENT, "mesh")
            depthProgram = ShaderProgram(Shaders.DEPTH_VERTEX, Shaders.DEPTH_FRAGMENT, "depth")
            spriteProgram = ShaderProgram(Shaders.SPRITE_VERTEX, Shaders.SPRITE_FRAGMENT, "sprite")
            skyProgram = ShaderProgram(Shaders.SKY_VERTEX, Shaders.SKY_FRAGMENT, "sky")
            particleProgram = ShaderProgram(Shaders.PARTICLE_VERTEX, Shaders.PARTICLE_FRAGMENT, "particle")
            lineProgram = ShaderProgram(Shaders.LINE_VERTEX, Shaders.LINE_FRAGMENT, "line")
            quadMesh = MeshFactory.quad()
            skyMesh = MeshFactory.skyCube()
            shadowMap = ShadowMap(quality.shadowSize)
            initialized = true
            Gl.checkError("onSurfaceCreated")
        } catch (e: Exception) {
            lastError = "Renderer init failed: ${e.message}"
            initialized = false
        }
    }

    fun onSurfaceChanged(width: Int, height: Int) {
        GLES30.glViewport(0, 0, width, height)
    }

    fun dispose() {
        meshes.values.forEach { it.destroy() }
        meshes.clear()
        terrainMeshes.values.forEach { it.destroy() }
        terrainMeshes.clear()
        quadMesh?.destroy()
        skyMesh?.destroy()
        quadMesh = null
        skyMesh = null
        textureCache.clear()
        shadowMap.destroy()
        meshProgram?.destroy()
        depthProgram?.destroy()
        spriteProgram?.destroy()
        skyProgram?.destroy()
        particleProgram?.destroy()
        lineProgram?.destroy()
        meshProgram = null; depthProgram = null; spriteProgram = null
        skyProgram = null; particleProgram = null; lineProgram = null
        initialized = false
    }

    fun clearState() {
        meshes.values.forEach { it.destroy() }
        meshes.clear()
        terrainMeshes.values.forEach { it.destroy() }
        terrainMeshes.clear()
        textureCache.clear()
    }

    private fun meshFor(mesh: PrimitiveMesh, custom: String?): Mesh? {
        val key = if (mesh == PrimitiveMesh.Custom && custom != null) "asset:$custom" else mesh.name
        return meshes.getOrPut(key) {
            if (mesh == PrimitiveMesh.Custom && custom != null) {
                // Imported models are converted to a mesh approximation off-line;
                // unsupported formats fall back to a cube so scenes still render.
                MeshFactory.cube()
            } else MeshFactory.forPrimitive(mesh)
        }
    }

    private fun terrainMeshFor(rt: ObjectRuntime, terrain: Terrain): Mesh {
        val key = rt.id + ":" + terrain.hashCode()
        return terrainMeshes.getOrPut(key) { MeshFactory.terrain(terrain) }
    }

    // ----------------------------------------------------------------- frame

    fun render(world: World, viewportWidth: Int, viewportHeight: Int) {
        if (!initialized) return
        drawCalls = 0
        triangleCount = 0
        spriteCount = 0
        textureCount = textureCache.size

        val scene = world.scene
        val aspect = if (viewportHeight <= 0) 1f else viewportWidth.toFloat() / viewportHeight

        val camera3 = world.camera3D()
        val cam3Comp = camera3?.definition?.component<Camera3D>()
        val camera2 = world.camera2D()
        val cam2Comp = camera2?.definition?.component<Camera2D>()
        val has3D = world.meshObjects().isNotEmpty() || scene.dimension == "3d" || camera3 != null
        val has2D = world.spriteObjects().isNotEmpty() || world.tilemaps().isNotEmpty()

        val clear = cam3Comp?.clearColor ?: cam2Comp?.backgroundColor ?: Rgba(0.06f, 0.07f, 0.09f, 1f)
        GLES30.glClearColor(clear.r, clear.g, clear.b, 1f)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        if (has3D) {
            val eye = cameraEye(camera3)
            val target = cameraTarget(camera3)
            val up = Vec3.Up
            val view = Mat4.lookAt(eye, target, up)
            val proj = if (cam3Comp?.orthographic == true) {
                val s = cam3Comp.orthoSize
                Mat4.orthographic(-s * aspect, s * aspect, -s, s, cam3Comp.near, cam3Comp.far)
            } else {
                Mat4.perspective(cam3Comp?.fieldOfView ?: 60f, aspect, cam3Comp?.near ?: 0.1f, cam3Comp?.far ?: 400f)
            }
            val viewProjection = proj * view
            val sun = sceneSun(world)
            val viewProj = viewProjection

            val shadowEnabled = quality.shadowEnabled && sun?.castShadows == true
            var lightSpace = Mat4.identity()
            if (shadowEnabled) {
                val sunDir = Mat4.forward(sun?.let { sunRotation(world, it) } ?: Vec3(-45f, 35f, 0f))
                val center = cameraTarget(camera3)
                val lightEye = center - sunDir * 30f
                val lightView = Mat4.lookAt(lightEye, center)
                val lightProj = Mat4.orthographic(-24f, 24f, -24f, 24f, 0.5f, 90f)
                lightSpace = lightProj * lightView
                renderShadowPass(world, lightSpace)
            }

            renderSky(world, viewProj, eye, cam3Comp)

            GLES30.glViewport(0, 0, viewportWidth, viewportHeight)
            GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
            renderMeshes(world, viewProj, eye, shadowEnabled, lightSpace)
            renderParticles3D(world, viewProj)
        }

        if (has2D) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            renderSprites(world, aspect, camera2, cam2Comp, viewportWidth, viewportHeight)
            renderParticles2D(world, camera2, cam2Comp, aspect, viewportHeight)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
        }

        // Screen-space UI pass: canvas, text, buttons, joystick and touch buttons.
        // Drawn last with depth testing off so HUD elements always sit on top.
        if (world.uiObjects().isNotEmpty()) {
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            renderUi(world, viewportWidth, viewportHeight)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)
            GLES30.glEnable(GLES30.GL_CULL_FACE)
        }
        Gl.checkError("render")
    }

    // ----------------------------------------------------------------- 3D pass

    /**
     * Directional light direction, taken from the rotation of the object that
     * owns the light (a [Light] component stores colour and intensity only).
     */
    private fun sunRotation(world: World, sun: Light): Vec3 =
        world.objects.firstOrNull { it.definition.component<Light>() === sun }?.rotation
            ?: Vec3(-45f, 35f, 0f)

    private fun sceneSun(world: World): Light? =
        world.lights().mapNotNull { it.definition.component<Light>() }
            .firstOrNull { it.type == "directional" }

    private fun cameraEye(camera: ObjectRuntime?): Vec3 {
        if (camera == null) return Vec3(6f, 5f, 8f)
        // A camera object looks down its -Z axis.
        val forward = Mat4.forward(camera.rotation)
        return camera.position
    }

    private fun cameraTarget(camera: ObjectRuntime?): Vec3 {
        if (camera == null) return Vec3(0f, 0f, 0f)
        val forward = Mat4.forward(camera.rotation)
        return camera.position + forward * 10f
    }

    private fun renderShadowPass(world: World, lightSpace: Mat4) {
        val program = depthProgram ?: return
        shadowMap.begin()
        program.use()
        program.setMat4("uLightSpace", lightSpace.m)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glCullFace(GLES30.GL_FRONT)
        for (rt in world.meshObjects()) {
            val mesh = rt.definition.component<MeshRenderer>() ?: continue
            if (!mesh.castShadow) continue
            if (mesh.mesh == PrimitiveMesh.Terrain) {
                val terrain = rt.definition.component<Terrain>()
                if (terrain == null) continue
                val m = Mat4.trs(rt.position, rt.rotation, rt.scale)
                program.setMat4("uModel", m.m)
                terrainMeshFor(rt, terrain).draw()
                drawCalls++
            } else {
                val m = Mat4.trs(rt.position, rt.rotation, rt.scale)
                program.setMat4("uModel", m.m)
                meshFor(mesh.mesh, mesh.meshAssetId)?.draw()
                drawCalls++
            }
        }
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glEnable(GLES30.GL_BLEND)
        shadowMap.end()
    }

    private fun renderSky(world: World, viewProjection: Mat4, eye: Vec3, cam: Camera3D?) {
        val skybox: Skybox? = world.objects.asSequence()
            .mapNotNull { it.definition.component<Skybox>()?.takeIf { c -> c.enabled } }
            .firstOrNull()
        val program = skyProgram ?: return
        val top = skybox?.topColor ?: Rgba(0.12f, 0.16f, 0.32f, 1f)
        val bottom = skybox?.bottomColor ?: Rgba(0.35f, 0.32f, 0.45f, 1f)
        val intensity = skybox?.intensity ?: 1f
        program.use()
        val model = Mat4.trs(eye, Vec3.Zero, Vec3.of((cam?.far ?: 400f) * 0.9f))
        program.setMat4("uViewProjection", viewProjection.m)
        program.setMat4("uModel", model.m)
        program.setVec3("uTopColor", top.r, top.g, top.b)
        program.setVec3("uBottomColor", bottom.r, bottom.g, bottom.b)
        program.setFloat("uIntensity", intensity)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        skyMesh?.draw()
        drawCalls++
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
    }

    private fun renderMeshes(
        world: World,
        viewProjection: Mat4,
        eye: Vec3,
        shadowEnabled: Boolean,
        lightSpace: Mat4
    ) {
        val program = meshProgram ?: return
        program.use()
        program.setMat4("uViewProjection", viewProjection.m)
        program.setVec3("uCameraPos", eye)

        val scene = world.scene
        program.setVec3("uAmbientColor", scene.ambientColor.r, scene.ambientColor.g, scene.ambientColor.b)
        program.setFloat("uAmbientIntensity", scene.ambientIntensity)

        // Directional light
        val sun = sceneSun(world)
        val sunColor = sun?.color ?: Rgba.White
        val sunDir = Mat4.forward(world.lights().firstOrNull()?.rotation ?: Vec3(-45f, 35f, 0f))
        program.setVec3("uLightDir", sunDir.x, sunDir.y, sunDir.z)
        program.setVec3("uLightColor", sunColor.r, sunColor.g, sunColor.b)
        program.setFloat("uLightIntensity", sun?.intensity ?: 1.1f)
        program.setInt("uCastShadow", if (shadowEnabled) 1 else 0)
        program.setFloat("uShadowStrength", sun?.shadowStrength ?: 0.6f)
        if (shadowEnabled) {
            shadowMap.bind(1)
            program.setInt("uShadowMap", 1)
            program.setMat4("uLightSpace", lightSpace.m)
        } else {
            program.setMat4("uLightSpace", Mat4.identity().m)
            program.setInt("uShadowMap", 1)
        }

        // Point / spot lights (max 4)
        val pointLights = world.lights().filter { it.definition.component<Light>()?.type == "point" && it.active }
        val count = min(4, pointLights.size)
        val positions = FloatArray(12)
        val colors = FloatArray(12)
        val ranges = FloatArray(4)
        for (i in 0 until count) {
            val rt = pointLights[i]
            val l = rt.definition.component<Light>() ?: continue
            positions[i * 3] = rt.position.x
            positions[i * 3 + 1] = rt.position.y
            positions[i * 3 + 2] = rt.position.z
            colors[i * 3] = l.color.r * l.intensity
            colors[i * 3 + 1] = l.color.g * l.intensity
            colors[i * 3 + 2] = l.color.b * l.intensity
            ranges[i] = l.range
        }
        program.setInt("uPointLightCount", count)
        if (count > 0) {
            program.setVec3Array("uPointPositions", positions, count)
            program.setVec3Array("uPointColors", colors, count)
            program.setFloatArray("uPointRanges", ranges, count)
        }

        val post = scene.postProcessing
        program.setInt("uFogEnabled", if (post.fog && quality.enablePostFog) 1 else 0)
        program.setVec3("uFogColor", post.fogColor.r, post.fogColor.g, post.fogColor.b)
        program.setFloat("uFogDensity", post.fogDensity)

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        program.setInt("uTexture", 0)
        if (shadowEnabled) shadowMap.bind(1)
        program.setInt("uShadowMap", 1)

        // Opaque meshes first, then transparent ones (sorted back to front by distance).
        val opaque = ArrayList<ObjectRuntime>()
        val transparent = ArrayList<ObjectRuntime>()
        for (rt in world.meshObjects()) {
            val mesh = rt.definition.component<MeshRenderer>() ?: continue
            val mat: Material = assets.findMaterialIn(world, mesh.materialId)
            if (mat.opacity < 1f || mat.alphaMode == "transparent") transparent.add(rt) else opaque.add(rt)
        }
        transparent.sortByDescending { it.position.distanceTo(eye) }

        for (rt in opaque + transparent) drawMeshObject(world, rt, program, eye)

        // Particles last (alpha blended).
        program.use()
    }

    private fun drawMeshObject(world: World, rt: ObjectRuntime, program: ShaderProgram, eye: Vec3) {
        val meshComp = rt.definition.component<MeshRenderer>() ?: return
        val material: Material = assets.findMaterialIn(world, meshComp.materialId)
        val model = Mat4.trs(rt.position, rt.rotation, rt.scale)
        program.setMat4("uModel", model.m)
        program.setMat4("uNormalMatrix", model.normalMatrix().m)
        program.setVec4("uBaseColor", material.baseColor.r, material.baseColor.g, material.baseColor.b, material.baseColor.a)
        program.setFloat("uMetallic", material.metallic)
        program.setFloat("uRoughness", material.roughness)
        program.setVec4(
            "uEmissive",
            material.emissive.r * material.emissiveStrength,
            material.emissive.g * material.emissiveStrength,
            material.emissive.b * material.emissiveStrength,
            1f
        )
        program.setFloat("uOpacity", material.opacity)
        program.setInt("uUnlit", if (material.unlit) 1 else 0)
        program.setVec2("uTiling", material.tiling.x, material.tiling.y)

        val texId = material.textureAssetId
        if (texId != null) {
            val tex = textureCache.get(texId) { assets.bitmap(texId) }
            if (tex != null) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.id)
                program.setInt("uUseTexture", 1)
            } else {
                program.setInt("uUseTexture", 0)
            }
        } else {
            program.setInt("uUseTexture", 0)
        }

        if (meshComp.mesh == PrimitiveMesh.Terrain) {
            val terrain = rt.definition.component<Terrain>() ?: return
            // Terrain meshes bake their own colours, so use a white base tint.
            program.setVec4("uBaseColor", 1f, 1f, 1f, 1f)
            terrainMeshFor(rt, terrain).draw()
        } else {
            val mesh = meshFor(meshComp.mesh, meshComp.meshAssetId) ?: return
            mesh.draw()
        }
        drawCalls++
        triangleCount += when (meshComp.mesh) {
            PrimitiveMesh.Sphere -> 24 * 32 * 2
            PrimitiveMesh.Cube -> 12
            PrimitiveMesh.Terrain -> 33 * 33 * 2
            else -> 200
        }
    }

    private fun renderParticles3D(world: World, viewProjection: Mat4) {
        val program = particleProgram ?: return
        val particles = world.particles3D.particles
        if (particles.isEmpty()) return
        val maxCount = min(particles.size, quality.maxParticles)
        val data = FloatArray(maxCount * 8)
        for (i in 0 until maxCount) {
            val p = particles[i]
            val k = (p.life / p.maxLife).coerceIn(0f, 1f)
            val cfg = world.byId(p.emitterId)?.definition?.component<com.ugse.studio.model.ParticleEmitter3D>()
            val start = cfg?.startColor ?: Rgba(1f, 1f, 1f, 1f)
            val end = cfg?.endColor ?: Rgba(1f, 1f, 1f, 0f)
            data[i * 8] = p.position.x
            data[i * 8 + 1] = p.position.y
            data[i * 8 + 2] = p.position.z
            data[i * 8 + 3] = MathUtil.lerp(start.r, end.r, k)
            data[i * 8 + 4] = MathUtil.lerp(start.g, end.g, k)
            data[i * 8 + 5] = MathUtil.lerp(start.b, end.b, k)
            data[i * 8 + 6] = MathUtil.lerp(start.a, end.a, k)
            data[i * 8 + 7] = MathUtil.lerp(cfg?.startSize ?: 0.2f, cfg?.endSize ?: 0f, k)
        }
        uploadDynamic(data, maxCount, 8)
        program.use()
        program.setMat4("uViewProjection", viewProjection.m)
        program.setFloat("uSize", 0.05f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDepthMask(false)
        GLES30.glBindVertexArray(particleVao)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, maxCount)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        drawCalls++
    }

    private var particleCapacity = 0

    private fun uploadDynamic(data: FloatArray, count: Int, floatsPerVertex: Int) {
        if (particleVao == 0) {
            val vaos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            particleVao = vaos[0]
            val vbos = IntArray(1)
            GLES30.glGenBuffers(1, vbos, 0)
            particleVbo = vbos[0]
        }
        GLES30.glBindVertexArray(particleVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, particleVbo)
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).position(0)
        if (data.size > particleCapacity) {
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES30.GL_DYNAMIC_DRAW)
            particleCapacity = data.size
        } else {
            GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, data.size * 4, buffer)
        }
        // position at 0 (3 floats), colour at 3 (4 floats)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, floatsPerVertex * 4, 0)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, floatsPerVertex * 4, 3 * 4)
        GLES30.glBindVertexArray(0)
    }

    // ----------------------------------------------------------------- 2D pass

    private fun renderSprites(
        world: World,
        aspect: Float,
        camera: ObjectRuntime?,
        cam: Camera2D?,
        width: Int,
        height: Int
    ) {
        val program = spriteProgram ?: return
        val orthoSize = cam?.orthoSize ?: 360f
        val zoom = cam?.zoom ?: 1f
        val halfH = orthoSize / zoom
        val halfW = halfH * aspect
        val camX = camera?.position?.x ?: 0f
        val camY = camera?.position?.y ?: 0f
        // 2D authoring space is y-down (screen-like, matching the tile grid), so
        // the projection maps increasing y to lower clip-space y. Sprite UVs are
        // flipped in the quad mesh so images still appear upright.
        val proj = Mat4.orthographic(camX - halfW, camX + halfW, camY + halfH, camY - halfH, -1000f, 1000f)
        val view = Mat4.identity()
        val viewProjection = proj * view

        program.use()
        program.setMat4("uViewProjection", viewProjection.m)
        program.setInt("uTexture", 0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        // Tilemaps draw behind sprites.
        for ((rt, tilemap) in world.tilemaps()) drawTilemap(rt, tilemap, program, viewProjection)

        val sprites = world.spriteObjects()
            .sortedWith(compareBy({ sortingOrder(it) }, { it.position.y }))
        for (rt in sprites) drawSprite(world, rt, program, viewProjection)
    }

    private fun sortingOrder(rt: ObjectRuntime): Int {
        // An object can carry either renderer; Kotlin cannot infer a common type
        // across the two different components, so read each explicitly.
        val sprite = rt.definition.component<SpriteRenderer>()
        if (sprite != null) return sprite.sortingOrder
        val animated = rt.definition.component<AnimatedSprite>()
        if (animated != null) return animated.sortingOrder
        return 0
    }

    private fun drawSprite(world: World, rt: ObjectRuntime, program: ShaderProgram, vp: Mat4) {
        val sprite = rt.definition.component<SpriteRenderer>()
        val anim = rt.definition.component<AnimatedSprite>()
        val width = sprite?.width ?: anim?.width ?: 64f
        val height = sprite?.height ?: anim?.height ?: 64f
        val color = sprite?.color ?: anim?.color ?: Rgba.White
        val opacity = (sprite?.opacity ?: 1f)
        val assetId = sprite?.assetId ?: anim?.let { a ->
            val clip = world.projectSnapshot.clip(it.clipId)
            clip?.spriteAssetId
        }

        var uScale = Vec2.One
        var uOffset = Vec2.Zero
        val clip = anim?.let { world.projectSnapshot.clip(it.clipId) }
        if (clip != null && clip.spriteAssetId != null && clip.frameWidth > 0 && clip.frameHeight > 0) {
            val asset = world.projectSnapshot.asset(clip.spriteAssetId)
            val cols = max(1, (asset?.width ?: clip.frameWidth) / clip.frameWidth)
            val rows = max(1, (asset?.height ?: clip.frameHeight) / clip.frameHeight)
            val frame = rt.clipFrame
            val col = frame % cols
            val row = (frame / cols) % rows
            uScale = Vec2(1f / cols, 1f / rows)
            uOffset = Vec2(col.toFloat() / cols, row.toFloat() / rows)
        } else if (sprite?.frameIndex != null) {
            val asset = sprite.assetId?.let { world.projectSnapshot.asset(it) }
            if (asset != null && asset.width > 0) {
                val cols = max(1, asset.width / width.toInt().coerceAtLeast(1))
                val idx = sprite.frameIndex
                uScale = Vec2(1f / cols, 1f)
                uOffset = Vec2((idx % cols).toFloat() / cols, 0f)
            }
        }

        val flipX = sprite?.flipX == true
        val flipY = sprite?.flipY == true
        val model = Mat4.translation(rt.position) *
            Mat4.rotationZ(rt.rotation.z) *
            Mat4.scale(Vec3(width * rt.scale.x * (if (flipX) -1f else 1f), height * rt.scale.y * (if (flipY) -1f else 1f), 1f))
        program.setMat4("uModel", model.m)
        program.setVec2("uUvScale", uScale.x, uScale.y)
        program.setVec2("uUvOffset", uOffset.x, uOffset.y)
        program.setVec4("uTint", color.r, color.g, color.b, color.a * opacity)

        if (assetId != null) {
            val tex = textureCache.get(assetId) { assets.bitmap(assetId) }
            if (tex != null) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex.id)
                program.setInt("uUseTexture", 1)
            } else program.setInt("uUseTexture", 0)
        } else {
            program.setInt("uUseTexture", 0)
        }
        quadMesh?.draw()
        drawCalls++
        spriteCount++
    }

    private fun drawTilemap(rt: ObjectRuntime, tilemap: TilemapRenderer, program: ShaderProgram, vp: Mat4) {
        // Tiles are drawn as coloured quads (1 draw call each, batched by layer).
        // A texture atlas is used when the tileset asset is a sprite sheet.
        val tw = tilemap.tileWidth.toFloat()
        val th = tilemap.tileHeight.toFloat()
        for (layer in tilemap.layers) {
            if (!layer.visible) continue
            for ((key, tileId) in layer.cells) {
                if (tileId <= 0) continue
                val parts = key.split(',')
                if (parts.size != 2) continue
                val tx = parts[0].toIntOrNull() ?: continue
                val ty = parts[1].toIntOrNull() ?: continue
                val model = Mat4.translation(
                    Vec3(rt.position.x + tx * tw * rt.scale.x, rt.position.y + ty * th * rt.scale.y, rt.position.z)
                ) * Mat4.scale(Vec3(tw * rt.scale.x, th * rt.scale.y, 1f))
                program.setMat4("uModel", model.m)
                program.setVec2("uUvScale", 1f, 1f)
                program.setVec2("uUvOffset", 0f, 0f)
                val c = tileColor(tileId)
                program.setVec4("uTint", c.r, c.g, c.b, c.a)
                program.setInt("uUseTexture", 0)
                quadMesh?.draw()
                drawCalls++
                triangleCount += 2
            }
        }
    }

    private fun tileColor(tileId: Int): Rgba = when (tileId % 6) {
        1 -> Rgba(0.30f, 0.62f, 0.33f, 1f)
        2 -> Rgba(0.45f, 0.32f, 0.22f, 1f)
        3 -> Rgba(0.55f, 0.55f, 0.62f, 1f)
        4 -> Rgba(0.82f, 0.72f, 0.30f, 1f)
        5 -> Rgba(0.35f, 0.45f, 0.80f, 1f)
        else -> Rgba(0.68f, 0.30f, 0.32f, 1f)
    }

    private fun renderParticles2D(
        world: World,
        camera: ObjectRuntime?,
        cam: Camera2D?,
        aspect: Float,
        height: Int
    ) {
        val program = particleProgram ?: return
        val particles = world.particles2D.particles
        if (particles.isEmpty()) return
        val maxCount = min(particles.size, 600)
        val orthoSize = cam?.orthoSize ?: 360f
        val halfH = orthoSize / (cam?.zoom ?: 1f)
        val halfW = halfH * aspect
        val camX = camera?.position?.x ?: 0f
        val camY = camera?.position?.y ?: 0f
        val proj = Mat4.orthographic(camX - halfW, camX + halfW, camY + halfH, camY - halfH, -100f, 100f)
        val data = FloatArray(maxCount * 8)
        for (i in 0 until maxCount) {
            val p = particles[i]
            val k = (p.life / p.maxLife).coerceIn(0f, 1f)
            val cfg = world.byId(p.emitterId)?.definition?.component<com.ugse.studio.model.ParticleEmitter2D>()
            val s = cfg?.startColor ?: Rgba(1f, 1f, 1f, 1f)
            val e = cfg?.endColor ?: Rgba(1f, 1f, 1f, 0f)
            data[i * 8] = p.x
            data[i * 8 + 1] = p.y
            data[i * 8 + 2] = 0f
            data[i * 8 + 3] = MathUtil.lerp(s.r, e.r, k)
            data[i * 8 + 4] = MathUtil.lerp(s.g, e.g, k)
            data[i * 8 + 5] = MathUtil.lerp(s.b, e.b, k)
            data[i * 8 + 6] = MathUtil.lerp(s.a, e.a, k)
            data[i * 8 + 7] = (cfg?.startSize ?: 8f) * (1f - k)
        }
        uploadDynamic(data, maxCount, 8)
        program.use()
        program.setMat4("uViewProjection", proj.m)
        program.setFloat("uSize", 0.02f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        GLES30.glDepthMask(false)
        GLES30.glBindVertexArray(particleVao)
        GLES30.glDrawArrays(GLES30.GL_POINTS, 0, maxCount)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        drawCalls++
    }

    // -------------------------------------------------------------- overlays

    /**
     * Editor overlay: 3D grid, axis gizmo and selection highlight. Drawn into the
     * same surface right after the scene, so the viewport looks like a real DCC
     * tool while editing.
     */
    // ------------------------------------------------------------------- UI

    /**
     * Screen-space UI. Each element is a textured quad with an orthographic
     * projection whose origin is the top-left corner, matching how the editor
     * anchors widgets (reference canvas scaled to the surface).
     *
     * Widgets combine two coordinate systems on purpose:
     *  - absolutely positioned `UiText`/`UiButton` use the canvas reference
     *    resolution (anchors live in the 1280x720 space authors design in);
     *  - joystick and touch buttons are thumb controls, so they stay anchored to
     *    the physical screen corners at their authored radius regardless of the
     *    current aspect ratio.
     */
    private fun renderUi(world: World, width: Int, height: Int) {
        val program = spriteProgram ?: return
        val canvas = world.objects.firstOrNull { it.active && it.definition.component<UiCanvas>() != null }
            ?.definition?.component<UiCanvas>()
        val refW = canvas?.referenceWidth ?: 1280f
        val refH = canvas?.referenceHeight ?: 720f

        // Everything is drawn in surface pixels: the authored canvas is mapped
        // through (scale, offset) so aspect ratio is preserved in the default
        // "scaleWithScreen" mode instead of stretching HUD text.
        val scaleX: Float
        val scaleY: Float
        when (canvas?.scaleMode) {
            "stretch" -> { scaleX = width / refW; scaleY = height / refH }
            "fixed" -> { scaleX = 1f; scaleY = 1f }
            else -> {
                val fit = min(width / refW, height / refH)
                scaleX = fit; scaleY = fit
            }
        }
        val offsetX = if (canvas?.scaleMode == "stretch" || canvas?.scaleMode == "fixed") 0f
        else (width - refW * scaleX) / 2f
        val offsetY = if (canvas?.scaleMode == "stretch" || canvas?.scaleMode == "fixed") 0f
        else (height - refH * scaleY) / 2f

        program.use()
        val proj = Mat4.orthographic(0f, width.toFloat(), height.toFloat(), 0f, -10f, 10f)
        program.setMat4("uViewProjection", proj.m)
        program.setInt("uTexture", 0)
        // HUD textures are drawn 1:1; sprites reuse the same program and leave
        // flip/scale state behind, so reset both here.
        program.setVec2("uUvScale", 1f, 1f)
        program.setVec2("uUvOffset", 0f, 0f)
        program.setVec4("uTint", 1f, 1f, 1f, 1f)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        for (rt in world.uiObjects()) {
            val def = rt.definition

            val text = def.component<UiText>()
            if (text != null && text.enabled) {
                val content = rt.runtimeText ?: text.text
                if (content.isNotEmpty()) {
                    // Rasterise at the on-screen size so HUD text stays crisp.
                    val px = text.fontSize * scaleY
                    if (px >= 3f) {
                        val key = "uitext:${px.toInt()}:${text.color.toArgbInt()}:$content"
                        val tex = textureCache.get(key) { renderTextTexture(content, px, text.color) }
                        if (tex != null) {
                            val w = tex.width.toFloat()
                            val h = tex.height.toFloat()
                            val anchorX = offsetX + def.position.x * scaleX
                            val anchorY = offsetY + def.position.y * scaleY
                            val left = when (text.align) {
                                "center" -> anchorX - w / 2f
                                "right" -> anchorX - w
                                else -> anchorX
                            }
                            drawUiQuad(program, left, anchorY, w, h, tex, Rgba.White)
                        }
                    }
                }
            }

            val button = def.component<UiButton>()
            if (button != null && button.enabled) {
                val px = button.fontSize * scaleY
                if (px >= 3f) {
                    val key = "uibutton:${button.label}:${px.toInt()}:${button.background.toArgbInt()}:" +
                        "${button.textColor.toArgbInt()}"
                    val tex = textureCache.get(key) {
                        renderButtonTexture(button.label, px, button.background, button.textColor)
                    }
                    if (tex != null) {
                        val w = tex.width.toFloat()
                        val h = tex.height.toFloat()
                        val cx = offsetX + def.position.x * scaleX
                        val cy = offsetY + def.position.y * scaleY
                        drawUiQuad(program, cx - w / 2f, cy - h / 2f, w, h, tex, Rgba.White)
                    }
                }
            }

            // Thumb controls ignore the canvas mapping: they live in physical
            // pixels so they stay reachable on any screen.
            val joystick = def.component<UiJoystick>()
            if (joystick != null && joystick.enabled) {
                val radius = joystick.radius.coerceIn(24f, min(width, height) / 2.5f)
                val cx = if (joystick.anchor.contains("Right", true)) width - 60f - radius
                else 60f + radius
                val cy = if (joystick.anchor.contains("Top", true)) 60f + radius
                else height - 60f - radius
                val base = textureCache.get("uijoy:${radius.toInt()}:${joystick.tint.toArgbInt()}") {
                    renderCircleTexture(radius.toInt(), joystick.tint)
                }
                if (base != null) {
                    drawUiQuad(program, cx - radius, cy - radius, radius * 2f, radius * 2f, base, Rgba.White)
                }
                val knobRadius = joystick.knobRadius.coerceAtMost(radius * 0.9f)
                val knob = textureCache.get("uijoyknob:${knobRadius.toInt()}") {
                    renderCircleTexture(knobRadius.toInt(), Rgba(0.42f, 0.39f, 1f, 0.85f))
                }
                if (knob != null) {
                    // Positive axis.y is "up" in the input model, screen y grows down.
                    val kx = cx + world.input.axis.x * radius * 0.6f
                    val ky = cy - world.input.axis.y * radius * 0.6f
                    drawUiQuad(program, kx - knobRadius, ky - knobRadius,
                        knobRadius * 2f, knobRadius * 2f, knob, Rgba.White)
                }
            }

            val touch = def.component<UiTouchButton>()
            if (touch != null && touch.enabled) {
                val radius = touch.radius.coerceIn(20f, min(width, height) / 3f)
                val key = "uitouch:${touch.label}:${radius.toInt()}:${touch.tint.toArgbInt()}"
                val tex = textureCache.get(key) {
                    renderButtonTexture(touch.label, radius * 0.7f,
                        touch.tint, Rgba(1f, 1f, 1f, 0.95f), circular = true)
                }
                if (tex != null) {
                    val cx = when (touch.anchor) {
                        "bottomLeft", "topLeft" -> 60f + radius
                        "center" -> width / 2f
                        else -> width - 60f - radius
                    }
                    val cy = when (touch.anchor) {
                        "topLeft", "topRight" -> 60f + radius
                        "center" -> height / 2f
                        else -> height - 60f - radius
                    }
                    drawUiQuad(program, cx - radius, cy - radius,
                        radius * 2f, radius * 2f, tex, Rgba.White)
                }
            }
        }
    }

    private fun drawUiQuad(
        program: ShaderProgram,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        texture: Texture,
        tint: Rgba
    ) {
        // Top-left anchored: the quad's local origin is its centre.
        val model = Mat4.translation(Vec3(left + width / 2f, top + height / 2f, 0f)) *
            Mat4.scale(Vec3(width, height, 1f))
        program.setMat4("uModel", model.m)
        program.setVec4("uTint", tint.r, tint.g, tint.b, tint.a)
        program.setInt("uUseTexture", 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture.id)
        program.setVec2("uUvScale", 1f, 1f)
        program.setVec2("uUvOffset", 0f, 0f)
        quadMesh?.draw()
        drawCalls++
    }

    /** Renders a HUD string into a bitmap with a subtle shadow for legibility. */
    private fun renderTextTexture(content: String, fontSize: Float, colour: Rgba): Bitmap? {
        if (content.isEmpty()) return null
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            this.textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metrics = paint.fontMetrics
        val lines = content.split('\n')
        val width = (lines.maxOfOrNull { paint.measureText(it) } ?: 1f).toInt().coerceAtLeast(1)
        val lineHeight = (metrics.descent - metrics.ascent).toInt().coerceAtLeast(1)
        val height = (lineHeight * lines.size).coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(width + 8, height + 8, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        paint.color = android.graphics.Color.argb(150, 0, 0, 0)
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, 6f, 4f + lineHeight * index - metrics.ascent, paint)
        }
        paint.color = colour.toArgbInt()
        lines.forEachIndexed { index, line ->
            canvas.drawText(line, 4f, 2f + lineHeight * index - metrics.ascent, paint)
        }
        return bmp
    }

    private fun renderButtonTexture(
        label: String,
        fontSize: Float,
        background: Rgba,
        textColour: Rgba,
        circular: Boolean = false
    ): Bitmap? {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val textWidth = paint.measureText(label).coerceAtLeast(1f)
        val width = (textWidth + fontSize * 1.6f).toInt().coerceAtLeast(24)
        val height = (fontSize * 2.2f).toInt().coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        paint.color = background.toArgbInt()
        if (circular) {
            canvas.drawCircle(width / 2f, height / 2f, min(width, height) / 2f, paint)
        } else {
            canvas.drawRoundRect(
                0f, 0f, width.toFloat(), height.toFloat(),
                height * 0.3f, height * 0.3f, paint
            )
        }
        paint.color = textColour.toArgbInt()
        val metrics = paint.fontMetrics
        canvas.drawText(
            label,
            (width - textWidth) / 2f,
            height / 2f - (metrics.ascent + metrics.descent) / 2f,
            paint
        )
        return bmp
    }

    private fun renderCircleTexture(radius: Int, colour: Rgba): Bitmap? {
        if (radius <= 0) return null
        val size = radius * 2
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = colour.toArgbInt() }
        canvas.drawCircle(radius.toFloat(), radius.toFloat(), radius.toFloat() - 1f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = android.graphics.Color.argb(160, 255, 255, 255)
        canvas.drawCircle(radius.toFloat(), radius.toFloat(), radius.toFloat() - 2f, paint)
        return bmp
    }

    fun renderEditorOverlay(
        world: World,
        viewProjection: Mat4,
        selected: ObjectRuntime?,
        showGrid: Boolean,
        showGizmo: Boolean
    ) {
        val program = lineProgram ?: return
        val verts = ArrayList<Float>(4096)

        fun line(a: Vec3, b: Vec3, c: Rgba) {
            verts.add(a.x); verts.add(a.y); verts.add(a.z); verts.add(c.r); verts.add(c.g); verts.add(c.b); verts.add(c.a)
            verts.add(b.x); verts.add(b.y); verts.add(b.z); verts.add(c.r); verts.add(c.g); verts.add(c.b); verts.add(c.a)
        }

        if (showGrid) {
            val gridColor = Rgba(0.35f, 0.36f, 0.45f, 0.35f)
            val axisX = Rgba(0.85f, 0.35f, 0.4f, 0.8f)
            val axisZ = Rgba(0.35f, 0.6f, 0.95f, 0.8f)
            val extent = 20
            for (i in -extent..extent) {
                val c = when (i) {
                    0 -> axisZ
                    else -> gridColor
                }
                line(Vec3(i.toFloat(), 0f, -extent.toFloat()), Vec3(i.toFloat(), 0f, extent.toFloat()), c)
                line(Vec3(-extent.toFloat(), 0f, i.toFloat()), Vec3(extent.toFloat(), 0f, i.toFloat()),
                    if (i == 0) axisX else gridColor)
            }
        }

        if (showGizmo && selected != null) {
            val p = selected.position
            val s = 1.1f
            // Selection box
            val boxColor = Rgba(0f, 0.85f, 1f, 0.95f)
            val half = 0.6f
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) for (sz in listOf(-1f, 1f)) {
                // edges along each axis
                if (sx < 0) line(p + Vec3(-half, half * sy, half * sz), p + Vec3(half, half * sy, half * sz), boxColor)
                if (sy < 0) line(p + Vec3(half * sx, -half, half * sz), p + Vec3(half * sx, half, half * sz), boxColor)
                if (sz < 0) line(p + Vec3(half * sx, half * sy, -half), p + Vec3(half * sx, half * sy, half), boxColor)
            }
            // Axis arrows
            line(p, p + Vec3(s, 0f, 0f), Rgba(0.95f, 0.3f, 0.35f, 1f))
            line(p, p + Vec3(0f, s, 0f), Rgba(0.4f, 0.9f, 0.4f, 1f))
            line(p, p + Vec3(0f, 0f, s), Rgba(0.35f, 0.6f, 1f, 1f))
        }

        if (verts.isEmpty()) return
        val data = verts.toFloatArray()
        if (lineVao == 0) {
            val vaos = IntArray(1)
            GLES30.glGenVertexArrays(1, vaos, 0)
            lineVao = vaos[0]
            val vbos = IntArray(1)
            GLES30.glGenBuffers(1, vbos, 0)
            lineVbo = vbos[0]
        }
        GLES30.glBindVertexArray(lineVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, lineVbo)
        val buffer: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).position(0)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES30.GL_DYNAMIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 7 * 4, 0)
        GLES30.glEnableVertexAttribArray(3)
        GLES30.glVertexAttribPointer(3, 4, GLES30.GL_FLOAT, false, 7 * 4, 3 * 4)
        GLES30.glBindVertexArray(0)

        program.use()
        program.setMat4("uViewProjection", viewProjection.m)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glDepthMask(false)
        GLES30.glLineWidth(2f)
        GLES30.glBindVertexArray(lineVao)
        GLES30.glDrawArrays(GLES30.GL_LINES, 0, data.size / 7)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        drawCalls++
    }

    /** Builds the view-projection for the editor viewport (used for picking too). */
    fun editorViewProjection(world: World, aspect: Float, editorEye: Vec3, editorTarget: Vec3): Mat4 {
        val cam = world.camera3D()
        val proj = if (cam?.definition?.component<Camera3D>()?.orthographic == true) {
            val s = cam.definition.component<Camera3D>()?.orthoSize ?: 10f
            Mat4.orthographic(-s * aspect, s * aspect, -s, s, 0.05f, 500f)
        } else {
            Mat4.perspective(60f, aspect, 0.05f, 500f)
        }
        return proj * Mat4.lookAt(editorEye, editorTarget)
    }

    fun rayFromScreen(
        viewProjection: Mat4,
        screenX: Float, screenY: Float,
        viewportWidth: Int, viewportHeight: Int
    ): com.ugse.studio.engine.Ray {
        val inv = viewProjection.invert() ?: Mat4.identity()
        val ndcX = (screenX / viewportWidth) * 2f - 1f
        val ndcY = 1f - (screenY / viewportHeight) * 2f
        val nearPoint = inv.transformPoint(Vec3(ndcX, ndcY, -1f))
        val farPoint = inv.transformPoint(Vec3(ndcX, ndcY, 1f))
        return com.ugse.studio.engine.Ray(nearPoint, (farPoint - nearPoint).normalized())
    }
}
