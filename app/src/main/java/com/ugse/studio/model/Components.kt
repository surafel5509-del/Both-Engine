package com.ugse.studio.model

/**
 * A component is a behaviour or data block attached to a [GameObject].
 *
 * Serialization is handled by the hand-written codec in `core/Json.kt` +
 * `model/ComponentCodec.kt` (no annotation processing, no reflection), so a
 * component simply declares a stable `type` string in [ComponentCodec].
 * Adding a component type is backwards compatible: unknown type strings load as
 * [UnknownComponent] and are preserved on save instead of failing the project.
 */
sealed interface Component {
    val enabled: Boolean
}

sealed interface Component2D : Component
sealed interface Component3D : Component
sealed interface UiComponent : Component

// ---------------------------------------------------------------------------
// Rendering (2D)
// ---------------------------------------------------------------------------

data class SpriteRenderer(
    val assetId: String? = null,
    val color: Rgba = Rgba.White,
    val width: Float = 64f,
    val height: Float = 64f,
    val sortingOrder: Int = 0,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** 0..1 alpha multiplier, separate from tint alpha so fades are cheap. */
    val opacity: Float = 1f,
    /** Optional sheet region: index into the sheet, or null for whole image. */
    val frameIndex: Int? = null,
    override val enabled: Boolean = true
) : Component2D

data class AnimatedSprite(
    val clipId: String? = null,
    val color: Rgba = Rgba.White,
    val width: Float = 64f,
    val height: Float = 64f,
    val autoPlay: Boolean = true,
    val loop: Boolean = true,
    val speed: Float = 1f,
    val sortingOrder: Int = 0,
    override val enabled: Boolean = true
) : Component2D

data class Camera2D(
    val orthoSize: Float = 360f,
    val backgroundColor: Rgba = Rgba(0.06f, 0.07f, 0.09f, 1f),
    val followTargetId: String? = null,
    val followSmoothing: Float = 6f,
    val zoom: Float = 1f,
    /** Parallax layers scroll relative to this camera. */
    val parallaxEnabled: Boolean = true,
    override val enabled: Boolean = true
) : Component2D

data class ParallaxLayer(
    val assetId: String? = null,
    val factor: Float = 0.5f,
    val repeatX: Boolean = true,
    val tileWidth: Float = 1024f,
    val yOffset: Float = 0f,
    val color: Rgba = Rgba.White,
    override val enabled: Boolean = true
) : Component2D

data class ParticleEmitter2D(
    /**
     * `burst` = all particles at once (explosions). `stream` = continuous
     * emission at [rate] per second (rain, fire, sparks).
     */
    val mode: String = "stream",
    val rate: Float = 40f,
    val burstCount: Int = 24,
    val lifetime: Float = 0.8f,
    val lifetimeVariance: Float = 0.2f,
    val speed: Float = 120f,
    val speedVariance: Float = 40f,
    val directionDeg: Float = -90f,
    val spreadDeg: Float = 45f,
    val gravity: Vec2 = Vec2(0f, 320f),
    val startSize: Float = 8f,
    val endSize: Float = 0f,
    val startColor: Rgba = Rgba(1f, 0.85f, 0.3f, 1f),
    val endColor: Rgba = Rgba(1f, 0.2f, 0.1f, 0f),
    val emitting: Boolean = true,
    override val enabled: Boolean = true
) : Component2D

// ---------------------------------------------------------------------------
// Physics (2D)
// ---------------------------------------------------------------------------

enum class BodyType { Static, Dynamic, Kinematic }

enum class ColliderShape2D { Box, Circle }

data class Rigidbody2D(
    val bodyType: BodyType = BodyType.Dynamic,
    val mass: Float = 1f,
    val gravityScale: Float = 1f,
    val friction: Float = 0.4f,
    val restitution: Float = 0f,
    val linearDamping: Float = 0.02f,
    val fixedRotation: Boolean = false,
    val initialVelocity: Vec2 = Vec2.Zero,
    /** Collision layer bit 0..7 and the layers it can hit. */
    val layer: Int = 1,
    val mask: Int = 0xFF,
    override val enabled: Boolean = true
) : Component2D

data class Collider2D(
    val shape: ColliderShape2D = ColliderShape2D.Box,
    val width: Float = 64f,
    val height: Float = 64f,
    val radius: Float = 32f,
    val offset: Vec2 = Vec2.Zero,
    val isTrigger: Boolean = false,
    override val enabled: Boolean = true
) : Component2D

data class CharacterController2D(
    val moveSpeed: Float = 260f,
    val jumpVelocity: Float = 520f,
    val maxFallSpeed: Float = 900f,
    val grounded: Boolean = false,
    val canDoubleJump: Boolean = false,
    val airControl: Float = 0.65f,
    val coyoteTime: Float = 0.09f,
    /** Which input axis drives horizontal movement. */
    val inputAxis: String = "horizontal",
    val autoJump: Boolean = false,
    override val enabled: Boolean = true
) : Component2D

data class TilemapRenderer(
    val tileSetId: String? = null,
    val tileWidth: Int = 32,
    val tileHeight: Int = 32,
    val layers: List<TileLayer> = listOf(TileLayer("Ground")),
    /** Draw a dark grid behind the tiles while editing. */
    val showGrid: Boolean = true,
    override val enabled: Boolean = true
) : Component2D

data class TileLayer(
    val name: String = "Layer",
    val visible: Boolean = true,
    /** `"x,y"` -> tile id. Sparse storage keeps level files small. */
    val cells: Map<String, Int> = emptyMap()
)

data class AudioSource(
    val assetId: String? = null,
    val volume: Float = 0.8f,
    val pitch: Float = 1f,
    val loop: Boolean = false,
    val playOnAwake: Boolean = false,
    val spatial: Boolean = false,
    val maxDistance: Float = 25f,
    /** "sfx" | "music" | "voice" - resolves against the audio mixer. */
    val bus: String = "sfx",
    override val enabled: Boolean = true
) : Component2D

data class ScriptComponent(
    /** Ids of `Kotlin` scripts or visual script graphs, run in order. */
    val scriptIds: List<String> = emptyList(),
    override val enabled: Boolean = true
) : Component

// ---------------------------------------------------------------------------
// Rendering (3D)
// ---------------------------------------------------------------------------

enum class PrimitiveMesh { Cube, Sphere, Plane, Cylinder, Capsule, Cone, Torus, Custom, Terrain }

data class MeshRenderer(
    val mesh: PrimitiveMesh = PrimitiveMesh.Cube,
    /** Set when [mesh] == Custom: imported asset id (GLB/glTF/OBJ). */
    val meshAssetId: String? = null,
    val materialId: String? = null,
    val castShadow: Boolean = true,
    val receiveShadow: Boolean = true,
    val wireframe: Boolean = false,
    override val enabled: Boolean = true
) : Component3D

data class Light(
    /** "directional" | "point" | "spot" */
    val type: String = "directional",
    val color: Rgba = Rgba.White,
    val intensity: Float = 1.2f,
    val range: Float = 12f,
    val spotAngle: Float = 45f,
    val castShadows: Boolean = true,
    val shadowStrength: Float = 0.65f,
    override val enabled: Boolean = true
) : Component3D

data class Camera3D(
    val fieldOfView: Float = 60f,
    val near: Float = 0.1f,
    val far: Float = 400f,
    val orthographic: Boolean = false,
    val orthoSize: Float = 10f,
    val clearColor: Rgba = Rgba(0.06f, 0.07f, 0.09f, 1f),
    /** true = the app camera follows this object with [Camera3D] logic. */
    val followTargetId: String? = null,
    val followDistance: Float = 6f,
    val followHeight: Float = 3f,
    override val enabled: Boolean = true
) : Component3D

data class Rigidbody3D(
    val bodyType: BodyType = BodyType.Dynamic,
    val mass: Float = 1f,
    val useGravity: Boolean = true,
    val friction: Float = 0.5f,
    val restitution: Float = 0.1f,
    val linearDamping: Float = 0.05f,
    val freezeRotation: Boolean = false,
    val initialVelocity: Vec3 = Vec3.Zero,
    val layer: Int = 1,
    val mask: Int = 0xFF,
    override val enabled: Boolean = true
) : Component3D

data class Collider3D(
    /** "box" | "sphere" | "capsule" | "mesh" */
    val shape: String = "box",
    val size: Vec3 = Vec3.One,
    val radius: Float = 0.5f,
    val height: Float = 2f,
    val center: Vec3 = Vec3.Zero,
    val isTrigger: Boolean = false,
    val isStatic: Boolean = false,
    override val enabled: Boolean = true
) : Component3D

data class CharacterController3D(
    val walkSpeed: Float = 4.5f,
    val runMultiplier: Float = 1.8f,
    val jumpVelocity: Float = 6f,
    val grounded: Boolean = false,
    val gravity: Float = -18f,
    /** "firstPerson" | "thirdPerson" */
    val mode: String = "thirdPerson",
    val mouseSensitivity: Float = 2.2f,
    override val enabled: Boolean = true
) : Component3D

data class Terrain(
    val resolution: Int = 33,
    val size: Float = 40f,
    val maxHeight: Float = 6f,
    /** resolution^2 heights in 0..1, row-major. Empty = flat. */
    val heights: List<Float> = emptyList(),
    val materialId: String? = null,
    /** "grass" | "sand" | "rock" - drives the default vertex colouring. */
    val theme: String = "grass",
    override val enabled: Boolean = true
) : Component3D

data class Skybox(
    /** "gradient" | "solid" | "cubemap" */
    val mode: String = "gradient",
    val topColor: Rgba = Rgba(0.12f, 0.16f, 0.32f, 1f),
    val bottomColor: Rgba = Rgba(0.35f, 0.32f, 0.45f, 1f),
    val cubemapAssetId: String? = null,
    val intensity: Float = 1f,
    override val enabled: Boolean = true
) : Component3D

data class ParticleEmitter3D(
    val rate: Float = 18f,
    val burstCount: Int = 30,
    val mode: String = "stream",
    val lifetime: Float = 1.4f,
    val speed: Float = 3f,
    val startSize: Float = 0.35f,
    val endSize: Float = 0.02f,
    val startColor: Rgba = Rgba(0.4f, 0.9f, 1f, 1f),
    val endColor: Rgba = Rgba(0.2f, 0.3f, 1f, 0f),
    val gravity: Vec3 = Vec3(0f, -2f, 0f),
    val emitting: Boolean = true,
    override val enabled: Boolean = true
) : Component3D

// ---------------------------------------------------------------------------
// UI / touch controls
// ---------------------------------------------------------------------------

data class UiCanvas(
    val referenceWidth: Float = 1280f,
    val referenceHeight: Float = 720f,
    /** "scaleWithScreen" | "stretch" | "fixed" */
    val scaleMode: String = "scaleWithScreen",
    override val enabled: Boolean = true
) : UiComponent

data class UiText(
    val text: String = "Score: 0",
    val fontSize: Float = 32f,
    val color: Rgba = Rgba.White,
    val align: String = "left",
    override val enabled: Boolean = true
) : UiComponent

data class UiButton(
    val label: String = "Play",
    val fontSize: Float = 28f,
    val background: Rgba = Rgba(0.42f, 0.39f, 1f, 1f),
    val textColor: Rgba = Rgba.White,
    /** Visual scripts fired when pressed. */
    val onPressedScriptId: String? = null,
    val action: String = "none",
    /** Optional target scene for the `scene` action. */
    val sceneId: String? = null,
    override val enabled: Boolean = true
) : UiComponent

data class UiJoystick(
    val radius: Float = 130f,
    val knobRadius: Float = 54f,
    val anchor: String = "bottomLeft",
    val tint: Rgba = Rgba(1f, 1f, 1f, 0.35f),
    override val enabled: Boolean = true
) : UiComponent

data class UiTouchButton(
    val label: String = "A",
    val radius: Float = 60f,
    val anchor: String = "bottomRight",
    /** Virtual axis/button name consumed by CharacterController/Jump nodes. */
    val action: String = "jump",
    val onDownScriptId: String? = null,
    val onUpScriptId: String? = null,
    val tint: Rgba = Rgba(0.42f, 0.39f, 1f, 0.8f),
    override val enabled: Boolean = true
) : UiComponent

data class UnknownComponent(
    val originalType: String = "",
    /** Raw JSON of the component, preserved verbatim so saving never loses data. */
    val raw: String = "",
    override val enabled: Boolean = true
) : Component

// ---------------------------------------------------------------------------
// Animation
// ---------------------------------------------------------------------------

data class AnimationClip(
    val id: String,
    val name: String,
    /** "sprite" | "transform" */
    val kind: String = "sprite",
    val fps: Float = 12f,
    val loop: Boolean = true,
    val speed: Float = 1f,
    /** Sprite clips reference an asset + frame rectangles. */
    val spriteAssetId: String? = null,
    val frameWidth: Int = 64,
    val frameHeight: Int = 64,
    val frames: List<Int> = emptyList(),
    /** Transform clips animate an object's local transform. */
    val tracks: List<AnimationTrack> = emptyList()
)

data class AnimationTrack(
    val path: String = "position", // position | rotation | scale | opacity
    val keys: List<Keyframe> = emptyList()
)

data class Keyframe(
    val time: Float,
    val value: Vec3 = Vec3.Zero,
    /** "linear" | "step" | "smooth" */
    val easing: String = "linear"
)
