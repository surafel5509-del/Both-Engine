package com.ugse.studio.ui.screens.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.model.AnimatedSprite
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.AudioSource
import com.ugse.studio.model.BodyType
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.Camera3D
import com.ugse.studio.model.CharacterController2D
import com.ugse.studio.model.CharacterController3D
import com.ugse.studio.model.Collider2D
import com.ugse.studio.model.Collider3D
import com.ugse.studio.model.ColliderShape2D
import com.ugse.studio.model.Component
import com.ugse.studio.model.ComponentCodec
import com.ugse.studio.model.GameObject
import com.ugse.studio.model.Light
import com.ugse.studio.model.MeshRenderer
import com.ugse.studio.model.ParallaxLayer
import com.ugse.studio.model.ParticleEmitter2D
import com.ugse.studio.model.ParticleEmitter3D
import com.ugse.studio.model.PrimitiveMesh
import com.ugse.studio.model.Rgba
import com.ugse.studio.model.Rigidbody2D
import com.ugse.studio.model.Rigidbody3D
import com.ugse.studio.model.ScriptComponent
import com.ugse.studio.model.Skybox
import com.ugse.studio.model.SpriteRenderer
import com.ugse.studio.model.Terrain
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.UiButton
import com.ugse.studio.model.UiCanvas
import com.ugse.studio.model.UiJoystick
import com.ugse.studio.model.UiText
import com.ugse.studio.model.UiTouchButton
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.ColorRow
import com.ugse.studio.ui.DividerLine
import com.ugse.studio.ui.NumberField
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.SliderRow
import com.ugse.studio.ui.StudioTextField
import com.ugse.studio.ui.ToggleRow
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatNumber

/**
 * Inspector for the selected object. Every field writes through
 * [onUpdate], which routes into the undo stack; sliders coalesce so a drag is a
 * single undo step.
 */
@Composable
fun ObjectInspector(
    obj: GameObject,
    assets: List<AssetRef>,
    scripts: List<com.ugse.studio.model.ScriptFile>,
    clips: List<com.ugse.studio.model.AnimationClip>,
    materials: List<com.ugse.studio.model.Material>,
    is3D: Boolean,
    sceneList: List<Pair<String, String>> = emptyList(),
    objectList: List<Pair<String, String>> = emptyList(),
    onUpdate: (coalesceKey: String?, (GameObject) -> GameObject) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
    onAddComponent: (String) -> Unit,
    onRemoveComponent: (Component) -> Unit,
    onOpenScript: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var addMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(obj.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            IconButton(onClick = onDuplicate, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Add, "Duplicate", Modifier.size(16.dp))
            }
            IconButton(onClick = { confirmDelete = true }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.Delete, "Delete", Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.error)
            }
        }

        SectionTitle("Identity")
        StudioTextField(
            value = obj.name,
            onValueChange = { value -> onUpdate(null) { it.copy(name = value) } },
            label = "Name"
        )
        Spacer(Modifier.height(6.dp))
        StudioTextField(
            value = obj.tag,
            onValueChange = { value -> onUpdate(null) { it.copy(tag = value) } },
            label = "Tag (findTag in scripts)"
        )
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleChip("Active", obj.active) { value -> onUpdate(null) { it.copy(active = value) } }
            ToggleChip("Visible", obj.visible) { value -> onUpdate(null) { it.copy(visible = value) } }
            ToggleChip("Locked", obj.locked) { value -> onUpdate(null) { it.copy(locked = value) } }
        }

        SectionTitle("Transform")
        Vec3Editor("Position", obj.position,
            { v -> onUpdate("transform-pos") { it.copy(position = v) } },
            step = if (is3D) 0.25f else 4f)
        Vec3Editor("Rotation", obj.rotation,
            { v -> onUpdate("transform-rot") { it.copy(rotation = v) } }, step = 5f)
        Vec3Editor("Scale", obj.scale,
            { v -> onUpdate("transform-scale") { it.copy(scale = v) } }, step = 0.1f)

        SectionTitle("Components") {
            Box {
                TextButton(onClick = { addMenu = true }) {
                    Icon(Icons.Default.Add, null, Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add", fontSize = 12.sp)
                }
                DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                    val types = ComponentCodec.allTypes.filter { type ->
                        if (is3D) type !in setOf("camera2d", "parallax", "particles2d", "tilemap",
                            "rigidbody2d", "collider2d", "character2d", "animatedSprite")
                        else type !in setOf("mesh", "light", "camera3d", "terrain", "skybox", "particles3d",
                            "rigidbody3d", "collider3d", "character3d")
                    }
                    types.forEach { type ->
                        DropdownMenuItem(
                            text = { Text(ComponentCodec.label(type)) },
                            onClick = { addMenu = false; onAddComponent(type) }
                        )
                    }
                }
            }
        }

        for (component in obj.components) {
            ComponentEditor(
                component = component,
                obj = obj,
                assets = assets,
                scripts = scripts,
                clips = clips,
                materials = materials,
                sceneList = sceneList,
                objectList = objectList,
                onUpdate = onUpdate,
                onRemove = { onRemoveComponent(component) },
                onOpenScript = onOpenScript
            )
        }

        if (is3D && obj.component<Terrain>() != null) {
            SectionTitle("Terrain sculpting")
            TerrainSculptControls(obj, onUpdate)
        }
        Spacer(Modifier.height(40.dp))
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete '${obj.name}'?") },
            text = { Text("This also deletes its children. Undo brings it back.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

@Composable
private fun ToggleChip(label: String, active: Boolean, onChange: (Boolean) -> Unit) {
    Chip(label, selected = active) { onChange(!active) }
}

@Composable
fun Vec3Editor(
    label: String,
    value: Vec3,
    onChange: (Vec3) -> Unit,
    step: Float = 1f,
    showZ: Boolean = true
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            AxisField("X", value.x, step) { v -> onChange(value.copy(x = v)) }
            AxisField("Y", value.y, step) { v -> onChange(value.copy(y = v)) }
            if (showZ) AxisField("Z", value.z, step) { v -> onChange(value.copy(z = v)) }
        }
    }
}

@Composable
private fun AxisField(axis: String, value: Float, step: Float, onChange: (Float) -> Unit) {
    val colour = when (axis) {
        "X" -> Color(0xFFE74C3C)
        "Y" -> Color(0xFF2ECC71)
        else -> Color(0xFF3498DB)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(axis, color = colour, fontSize = 10.sp, modifier = Modifier.width(10.dp))
        NumberField("", value, onChange, Modifier.width(78.dp))
        Column {
            TinyStep("▲") { onChange(value + step) }
            TinyStep("▼") { onChange(value - step) }
        }
    }
}

@Composable
private fun TinyStep(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 8.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 1.dp)
    )
}

@Composable
private fun ComponentEditor(
    component: Component,
    obj: GameObject,
    assets: List<AssetRef>,
    scripts: List<com.ugse.studio.model.ScriptFile>,
    clips: List<com.ugse.studio.model.AnimationClip>,
    materials: List<com.ugse.studio.model.Material>,
    sceneList: List<Pair<String, String>>,
    objectList: List<Pair<String, String>>,
    onUpdate: (String?, (GameObject) -> GameObject) -> Unit,
    onRemove: () -> Unit,
    onOpenScript: (String) -> Unit
) {
    var expanded by remember(component) { mutableStateOf(true) }
    val type = ComponentCodec.typeOf(component)
    Panel(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        padding = androidx.compose.foundation.layout.PaddingValues(10.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            Text(ComponentCodec.label(type), style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f))
            IconButton(onClick = onRemove, modifier = Modifier.size(24.dp)) {
                Icon(Icons.Default.Close, "Remove component", Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.error)
            }
        }
        if (!expanded) return@Panel
        Spacer(Modifier.height(6.dp))

        fun set(key: String, block: (GameObject) -> GameObject) = onUpdate("comp-$type-$key", block)
        fun <T : Component> replace(new: T, key: String? = null) = onUpdate(
            key?.let { "comp-$type-$it" }
        ) { go -> go.replaceComponent(component, new) }

        when (component) {
            is SpriteRenderer -> {
                AssetPicker("Sprite", component.assetId, assets, listOf("sprite", "texture", "spritesheet")) { id ->
                    replace(component.copy(assetId = id))
                }
                ColorRow("Tint", component.color, { replace(component.copy(color = it), "color") })
                SliderRow("Opacity", component.opacity, { replace(component.copy(opacity = it), "opacity") })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width", component.width, { replace(component.copy(width = it), "size") })
                    NumberField("Height", component.height, { replace(component.copy(height = it), "size") })
                }
                SliderRow("Sorting order", component.sortingOrder.toFloat(),
                    { replace(component.copy(sortingOrder = it.toInt()), "sort") },
                    valueRange = -30f..30f, steps = 59,
                    display = { it.toInt().toString() })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("Flip X", component.flipX) { replace(component.copy(flipX = it)) }
                    ToggleChip("Flip Y", component.flipY) { replace(component.copy(flipY = it)) }
                }
            }
            is AnimatedSprite -> {
                DropdownField(
                    "Clip",
                    clips.firstOrNull { it.id == component.clipId }?.name ?: "None",
                    clips.map { it.id to it.name }
                ) { id -> replace(component.copy(clipId = id)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width", component.width, { replace(component.copy(width = it), "size") })
                    NumberField("Height", component.height, { replace(component.copy(height = it), "size") })
                }
                SliderRow("Speed", component.speed, { replace(component.copy(speed = it), "speed") },
                    valueRange = 0.1f..3f)
                ToggleRow("Auto play", component.autoPlay, { replace(component.copy(autoPlay = it)) })
                ToggleRow("Loop", component.loop, { replace(component.copy(loop = it)) })
            }
            is Camera2D -> {
                SliderRow("Orthographic size", component.orthoSize,
                    { replace(component.copy(orthoSize = it), "ortho") }, valueRange = 60f..900f,
                    display = { it.toInt().toString() })
                SliderRow("Zoom", component.zoom, { replace(component.copy(zoom = it), "zoom") },
                    valueRange = 0.25f..3f)
                ColorRow("Background", component.backgroundColor, { replace(component.copy(backgroundColor = it), "bg") })
                ObjectPicker("Follow target", obj.id, component.followTargetId, objectList,
                    { replace(component.copy(followTargetId = it)) })
                SliderRow("Follow smoothing", component.followSmoothing,
                    { replace(component.copy(followSmoothing = it), "smooth") }, valueRange = 0f..20f)
            }
            is ParallaxLayer -> {
                SliderRow("Scroll factor", component.factor, { replace(component.copy(factor = it), "factor") },
                    valueRange = 0f..1f)
                ColorRow("Tint", component.color, { replace(component.copy(color = it), "color") })
                NumberField("Tile width", component.tileWidth, { replace(component.copy(tileWidth = it)) })
                AssetPicker("Texture", component.assetId, assets, listOf("sprite", "texture")) { id ->
                    replace(component.copy(assetId = id))
                }
            }
            is ParticleEmitter2D -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("Stream", component.mode == "stream") {
                        replace(component.copy(mode = if (it) "stream" else "burst"))
                    }
                    ToggleChip("Emitting", component.emitting) { replace(component.copy(emitting = it)) }
                }
                SliderRow("Rate", component.rate, { replace(component.copy(rate = it), "rate") },
                    valueRange = 1f..120f, display = { "${it.toInt()}/s" })
                SliderRow("Lifetime", component.lifetime, { replace(component.copy(lifetime = it), "life") },
                    valueRange = 0.1f..3f)
                SliderRow("Speed", component.speed, { replace(component.copy(speed = it), "speed") },
                    valueRange = 0f..600f)
                SliderRow("Start size", component.startSize, { replace(component.copy(startSize = it), "size") },
                    valueRange = 1f..40f)
                SliderRow("Direction", component.directionDeg,
                    { replace(component.copy(directionDeg = it), "dir") }, valueRange = -180f..180f,
                    display = { "${it.toInt()}°" })
                SliderRow("Spread", component.spreadDeg, { replace(component.copy(spreadDeg = it), "spread") },
                    valueRange = 0f..180f, display = { "${it.toInt()}°" })
                ColorRow("Start colour", component.startColor, { replace(component.copy(startColor = it), "c1") })
                ColorRow("End colour", component.endColor, { replace(component.copy(endColor = it), "c2") })
            }
            is TilemapRenderer -> {
                val layer = component.layers.firstOrNull()
                Text(
                    "Paint tiles in the viewport with the Paint tool. " +
                        "${layer?.cells?.size ?: 0} tiles on '${layer?.name ?: "layer"}'.",
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Tile W", component.tileWidth.toFloat(),
                        { replace(component.copy(tileWidth = it.toInt())) }, allowNegative = false)
                    NumberField("Tile H", component.tileHeight.toFloat(),
                        { replace(component.copy(tileHeight = it.toInt())) }, allowNegative = false)
                }
                ToggleRow("Show grid", component.showGrid, { replace(component.copy(showGrid = it)) })
                AssetPicker("Tile set", component.tileSetId, assets, listOf("spritesheet", "texture")) { id ->
                    replace(component.copy(tileSetId = id))
                }
            }
            is Rigidbody2D -> {
                DropdownField("Body type", component.bodyType.name,
                    BodyType.entries.map { it.name to it.name }) { name ->
                    replace(component.copy(bodyType = BodyType.valueOf(name)))
                }
                SliderRow("Mass", component.mass, { replace(component.copy(mass = it), "mass") },
                    valueRange = 0.1f..20f)
                SliderRow("Gravity scale", component.gravityScale,
                    { replace(component.copy(gravityScale = it), "grav") }, valueRange = -2f..3f)
                SliderRow("Friction", component.friction, { replace(component.copy(friction = it), "fric") })
                SliderRow("Restitution", component.restitution,
                    { replace(component.copy(restitution = it), "rest") })
                SliderRow("Linear damping", component.linearDamping,
                    { replace(component.copy(linearDamping = it), "damp") }, valueRange = 0f..2f)
                ToggleRow("Fixed rotation", component.fixedRotation,
                    { replace(component.copy(fixedRotation = it)) })
            }
            is Collider2D -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip("Box", component.shape == ColliderShape2D.Box) {
                        replace(component.copy(shape = ColliderShape2D.Box))
                    }
                    ToggleChip("Circle", component.shape == ColliderShape2D.Circle) {
                        replace(component.copy(shape = ColliderShape2D.Circle))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width", component.width, { replace(component.copy(width = it), "size") })
                    NumberField("Height", component.height, { replace(component.copy(height = it), "size") })
                }
                if (component.shape == ColliderShape2D.Circle) {
                    NumberField("Radius", component.radius, { replace(component.copy(radius = it), "size") })
                }
                Vec3Editor("Offset", Vec3(component.offset.x, component.offset.y, 0f),
                    { replace(component.copy(offset = Vec2(it.x, it.y)), "offset") }, showZ = false)
                ToggleRow("Is trigger", component.isTrigger, { replace(component.copy(isTrigger = it)) },
                    "Triggers report collisions without blocking movement")
            }
            is CharacterController2D -> {
                SliderRow("Move speed", component.moveSpeed,
                    { replace(component.copy(moveSpeed = it), "speed") }, valueRange = 40f..800f)
                SliderRow("Jump velocity", component.jumpVelocity,
                    { replace(component.copy(jumpVelocity = it), "jump") }, valueRange = 100f..1200f)
                SliderRow("Max fall speed", component.maxFallSpeed,
                    { replace(component.copy(maxFallSpeed = it), "fall") }, valueRange = 200f..2000f)
                SliderRow("Air control", component.airControl,
                    { replace(component.copy(airControl = it), "air") })
                SliderRow("Coyote time", component.coyoteTime,
                    { replace(component.copy(coyoteTime = it), "coyote") }, valueRange = 0f..0.4f)
                ToggleRow("Double jump", component.canDoubleJump,
                    { replace(component.copy(canDoubleJump = it)) })
            }
            is MeshRenderer -> {
                DropdownField("Mesh", component.mesh.name,
                    PrimitiveMesh.entries.map { it.name to it.name }) { name ->
                    replace(component.copy(mesh = PrimitiveMesh.valueOf(name)))
                }
                DropdownField("Material",
                    materials.firstOrNull { it.id == component.materialId }?.name ?: "Default",
                    listOf("" to "Default") + materials.map { it.id to it.name }) { id ->
                    replace(component.copy(materialId = id.ifBlank { null }))
                }
                ToggleRow("Cast shadow", component.castShadow, { replace(component.copy(castShadow = it)) })
                ToggleRow("Receive shadow", component.receiveShadow,
                    { replace(component.copy(receiveShadow = it)) })
                ToggleRow("Wireframe", component.wireframe, { replace(component.copy(wireframe = it)) })
            }
            is Light -> {
                DropdownField("Type", component.type,
                    listOf("directional" to "Directional", "point" to "Point", "spot" to "Spot")) { type ->
                    replace(component.copy(type = type))
                }
                ColorRow("Colour", component.color, { replace(component.copy(color = it), "color") })
                SliderRow("Intensity", component.intensity,
                    { replace(component.copy(intensity = it), "int") }, valueRange = 0f..5f)
                if (component.type != "directional") {
                    SliderRow("Range", component.range, { replace(component.copy(range = it), "range") },
                        valueRange = 1f..60f)
                }
                if (component.type == "spot") {
                    SliderRow("Spot angle", component.spotAngle,
                        { replace(component.copy(spotAngle = it), "angle") }, valueRange = 10f..120f)
                }
                ToggleRow("Cast shadows", component.castShadows,
                    { replace(component.copy(castShadows = it)) })
            }
            is Camera3D -> {
                SliderRow("Field of view", component.fieldOfView,
                    { replace(component.copy(fieldOfView = it), "fov") }, valueRange = 25f..110f)
                SliderRow("Near plane", component.near,
                    { replace(component.copy(near = it), "near") }, valueRange = 0.01f..2f)
                SliderRow("Far plane", component.far,
                    { replace(component.copy(far = it), "far") }, valueRange = 50f..1500f,
                    display = { it.toInt().toString() })
                ToggleRow("Orthographic", component.orthographic,
                    { replace(component.copy(orthographic = it)) })
                ColorRow("Clear colour", component.clearColor,
                    { replace(component.copy(clearColor = it), "clear") })
                ObjectPicker("Follow target", obj.id, component.followTargetId, objectList,
                    { replace(component.copy(followTargetId = it)) })
                SliderRow("Follow distance", component.followDistance,
                    { replace(component.copy(followDistance = it), "dist") }, valueRange = 1f..20f)
                SliderRow("Follow height", component.followHeight,
                    { replace(component.copy(followHeight = it), "height") }, valueRange = 0f..12f)
            }
            is Rigidbody3D -> {
                DropdownField("Body type", component.bodyType.name,
                    BodyType.entries.map { it.name to it.name }) { name ->
                    replace(component.copy(bodyType = BodyType.valueOf(name)))
                }
                SliderRow("Mass", component.mass, { replace(component.copy(mass = it), "mass") },
                    valueRange = 0.1f..50f)
                ToggleRow("Use gravity", component.useGravity,
                    { replace(component.copy(useGravity = it)) })
                SliderRow("Friction", component.friction, { replace(component.copy(friction = it), "fric") })
                SliderRow("Restitution", component.restitution,
                    { replace(component.copy(restitution = it), "rest") })
                SliderRow("Linear damping", component.linearDamping,
                    { replace(component.copy(linearDamping = it), "damp") }, valueRange = 0f..2f)
                ToggleRow("Freeze rotation", component.freezeRotation,
                    { replace(component.copy(freezeRotation = it)) })
            }
            is Collider3D -> {
                DropdownField("Shape", component.shape,
                    listOf("box" to "Box", "sphere" to "Sphere", "capsule" to "Capsule", "mesh" to "Mesh")) {
                    replace(component.copy(shape = it))
                }
                Vec3Editor("Size", component.size,
                    { replace(component.copy(size = it), "size") }, step = 0.1f)
                if (component.shape == "sphere" || component.shape == "capsule") {
                    SliderRow("Radius", component.radius,
                        { replace(component.copy(radius = it), "radius") }, valueRange = 0.05f..5f)
                }
                if (component.shape == "capsule") {
                    SliderRow("Height", component.height,
                        { replace(component.copy(height = it), "height") }, valueRange = 0.5f..6f)
                }
                Vec3Editor("Center", component.center,
                    { replace(component.copy(center = it), "center") }, step = 0.1f)
                ToggleRow("Is trigger", component.isTrigger, { replace(component.copy(isTrigger = it)) })
                ToggleRow("Static", component.isStatic, { replace(component.copy(isStatic = it)) },
                    "Static colliders never move and block dynamic bodies")
            }
            is CharacterController3D -> {
                DropdownField("Mode", component.mode,
                    listOf("firstPerson" to "First person", "thirdPerson" to "Third person")) {
                    replace(component.copy(mode = it))
                }
                SliderRow("Walk speed", component.walkSpeed,
                    { replace(component.copy(walkSpeed = it), "walk") }, valueRange = 1f..12f)
                SliderRow("Run multiplier", component.runMultiplier,
                    { replace(component.copy(runMultiplier = it), "run") }, valueRange = 1f..3f)
                SliderRow("Jump velocity", component.jumpVelocity,
                    { replace(component.copy(jumpVelocity = it), "jump") }, valueRange = 1f..14f)
                SliderRow("Gravity", component.gravity,
                    { replace(component.copy(gravity = it), "grav") }, valueRange = -40f..0f)
                SliderRow("Look sensitivity", component.mouseSensitivity,
                    { replace(component.copy(mouseSensitivity = it), "sens") }, valueRange = 0.5f..6f)
            }
            is Terrain -> {
                SliderRow("Size", component.size, { replace(component.copy(size = it), "size") },
                    valueRange = 10f..120f, display = { "${it.toInt()} m" })
                SliderRow("Max height", component.maxHeight,
                    { replace(component.copy(maxHeight = it), "height") }, valueRange = 0f..20f)
                DropdownField("Theme", component.theme,
                    listOf("grass" to "Grass", "sand" to "Sand", "rock" to "Rock")) { theme ->
                    replace(component.copy(theme = theme))
                }
                Text(
                    "Resolution ${component.resolution}×${component.resolution} · " +
                        "${component.heights.size} height samples",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            is Skybox -> {
                ColorRow("Top colour", component.topColor, { replace(component.copy(topColor = it), "top") })
                ColorRow("Bottom colour", component.bottomColor,
                    { replace(component.copy(bottomColor = it), "bottom") })
                SliderRow("Intensity", component.intensity,
                    { replace(component.copy(intensity = it), "int") }, valueRange = 0f..2f)
            }
            is ParticleEmitter3D -> {
                ToggleChip("Emitting", component.emitting) { replace(component.copy(emitting = it)) }
                SliderRow("Rate", component.rate, { replace(component.copy(rate = it), "rate") },
                    valueRange = 1f..100f, display = { "${it.toInt()}/s" })
                SliderRow("Lifetime", component.lifetime,
                    { replace(component.copy(lifetime = it), "life") }, valueRange = 0.2f..5f)
                SliderRow("Speed", component.speed, { replace(component.copy(speed = it), "speed") },
                    valueRange = 0f..15f)
                ColorRow("Start colour", component.startColor, { replace(component.copy(startColor = it), "c1") })
                ColorRow("End colour", component.endColor, { replace(component.copy(endColor = it), "c2") })
            }
            is UiCanvas -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField("Width", component.referenceWidth,
                        { replace(component.copy(referenceWidth = it)) }, allowNegative = false)
                    NumberField("Height", component.referenceHeight,
                        { replace(component.copy(referenceHeight = it)) }, allowNegative = false)
                }
                DropdownField("Scale mode", component.scaleMode, listOf(
                    "scaleWithScreen" to "Scale with screen", "stretch" to "Stretch", "fixed" to "Fixed"
                )) { replace(component.copy(scaleMode = it)) }
            }
            is UiText -> {
                StudioTextField(component.text, { replace(component.copy(text = it), "text") }, "Text",
                    singleLine = false)
                SliderRow("Font size", component.fontSize,
                    { replace(component.copy(fontSize = it), "size") }, valueRange = 8f..96f)
                ColorRow("Colour", component.color, { replace(component.copy(color = it), "color") })
                DropdownField("Align", component.align, listOf(
                    "left" to "Left", "center" to "Center", "right" to "Right"
                )) { replace(component.copy(align = it)) }
            }
            is UiButton -> {
                StudioTextField(component.label, { replace(component.copy(label = it), "label") }, "Label")
                SliderRow("Font size", component.fontSize,
                    { replace(component.copy(fontSize = it), "size") }, valueRange = 8f..72f)
                ColorRow("Background", component.background,
                    { replace(component.copy(background = it), "bg") })
                DropdownField("Action", component.action, listOf(
                    "none" to "None", "scene" to "Load scene", "quit" to "Quit to menu",
                    "script" to "Run script"
                )) { replace(component.copy(action = it)) }
                ComboBoxField("Target scene", component.sceneId, sceneList) { id ->
                    replace(component.copy(sceneId = id))
                }
                DropdownField("On-pressed script",
                    scripts.firstOrNull { it.id == component.onPressedScriptId }?.name ?: "None",
                    listOf("" to "None") + scripts.map { it.id to it.name }) { id ->
                    replace(component.copy(onPressedScriptId = id.ifBlank { null }))
                }
            }
            is UiJoystick -> {
                SliderRow("Radius", component.radius,
                    { replace(component.copy(radius = it), "radius") }, valueRange = 40f..260f)
                ColorRow("Tint", component.tint, { replace(component.copy(tint = it), "tint") })
            }
            is UiTouchButton -> {
                StudioTextField(component.label, { replace(component.copy(label = it), "label") }, "Label")
                StudioTextField(component.action, { replace(component.copy(action = it), "action") }, "Action name")
                SliderRow("Radius", component.radius,
                    { replace(component.copy(radius = it), "radius") }, valueRange = 24f..140f)
                DropdownField("Anchor", component.anchor, listOf(
                    "bottomRight" to "Bottom right", "bottomLeft" to "Bottom left",
                    "topRight" to "Top right", "topLeft" to "Top left"
                )) { replace(component.copy(anchor = it)) }
                ColorRow("Tint", component.tint, { replace(component.copy(tint = it), "tint") })
            }
            is AudioSource -> {
                AssetPicker("Clip", component.assetId, assets, listOf("sound", "music")) { id ->
                    replace(component.copy(assetId = id))
                }
                SliderRow("Volume", component.volume, { replace(component.copy(volume = it), "vol") })
                SliderRow("Pitch", component.pitch, { replace(component.copy(pitch = it), "pitch") },
                    valueRange = 0.5f..2f)
                ToggleRow("Loop", component.loop, { replace(component.copy(loop = it)) })
                ToggleRow("Play on awake", component.playOnAwake,
                    { replace(component.copy(playOnAwake = it)) })
                DropdownField("Bus", component.bus, listOf(
                    "sfx" to "SFX", "music" to "Music", "voice" to "Voice"
                )) { replace(component.copy(bus = it)) }
            }
            is ScriptComponent -> {
                if (component.scriptIds.isEmpty()) {
                    Text("No scripts attached.", style = MaterialTheme.typography.bodySmall)
                }
                component.scriptIds.forEach { id ->
                    val script = scripts.firstOrNull { it.id == id }
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            script?.name ?: "Missing script",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (script == null) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f).clickable { script?.let { onOpenScript(it.id) } }
                        )
                        TextButton(onClick = {
                            replace(component.copy(scriptIds = component.scriptIds - id))
                        }) { Text("Remove", fontSize = 11.sp) }
                    }
                }
                DropdownField(
                    "Attach script",
                    "Choose…",
                    scripts.filterNot { it.id in component.scriptIds }.map { it.id to it.name }
                ) { id -> replace(component.copy(scriptIds = component.scriptIds + id)) }
            }
            else -> {
                Text(
                    ComponentCodec.label(type),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}


@Composable
private fun TerrainSculptControls(
    obj: GameObject,
    onUpdate: (String?, (GameObject) -> GameObject) -> Unit
) {
    val terrain = obj.component<Terrain>() ?: return
    var radius by remember { mutableStateOf(3) }
    Text(
        "Raise or lower the ground around the origin. Heights are stored in the " +
            "project file so the terrain is editable and portable.",
        style = MaterialTheme.typography.bodySmall
    )
    SliderRow("Brush radius", radius.toFloat(), { radius = it.toInt().coerceAtLeast(1) },
        valueRange = 1f..10f, steps = 8, display = { "${it.toInt()}" })
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        com.ugse.studio.ui.SecondaryButton("Raise") {
            onUpdate("terrain-sculpt") { go ->
                val t = go.component<Terrain>() ?: return@onUpdate go
                go.replaceComponent(t, t.copy(heights = sculpt(t.heights, t.resolution, radius, 0.12f)))
            }
        }
        com.ugse.studio.ui.SecondaryButton("Lower") {
            onUpdate("terrain-sculpt") { go ->
                val t = go.component<Terrain>() ?: return@onUpdate go
                go.replaceComponent(t, t.copy(heights = sculpt(t.heights, t.resolution, radius, -0.12f)))
            }
        }
        com.ugse.studio.ui.SecondaryButton("Flatten") {
            onUpdate("terrain-sculpt") { go ->
                val t = go.component<Terrain>() ?: return@onUpdate go
                go.replaceComponent(t, t.copy(heights = List(t.resolution * t.resolution) { 0.35f }))
            }
        }
    }
    com.ugse.studio.ui.SecondaryButton("Regenerate noise") {
        onUpdate("terrain-noise") { go ->
            val t = go.component<Terrain>() ?: return@onUpdate go
            val heights = com.ugse.studio.model.Objects.generateHeights(
                t.resolution, (System.nanoTime() % 1000).toInt(), t.maxHeight
            )
            go.replaceComponent(t, t.copy(heights = heights))
        }
    }
}

private fun sculpt(heights: List<Float>, resolution: Int, radius: Int, delta: Float): List<Float> {
    if (heights.isEmpty()) return List(resolution * resolution) { 0.4f }
    val center = resolution / 2
    return heights.mapIndexed { index, h ->
        val x = index % resolution
        val y = index / resolution
        val distance = kotlin.math.hypot((x - center).toDouble(), (y - center).toDouble())
        if (distance <= radius) {
            val falloff = (1.0 - distance / (radius + 1)).toFloat()
            (h + delta * falloff).coerceIn(0f, 1f)
        } else h
    }
}

@Composable
private fun AssetPicker(
    label: String,
    current: String?,
    assets: List<AssetRef>,
    types: List<String>,
    onPick: (String?) -> Unit
) {
    val filtered = assets.filter { it.type in types }
    val currentName = filtered.firstOrNull { it.id == current }?.name ?: "None"
    DropdownField(label, currentName, listOf("" to "None") + filtered.map { it.id to it.name }) { id ->
        onPick(id.ifBlank { null })
    }
}

@Composable
private fun ObjectPicker(
    label: String,
    selfId: String,
    current: String?,
    options: List<Pair<String, String>>,
    onPick: (String?) -> Unit
) {
    DropdownField(label, options.firstOrNull { it.first == current }?.second ?: "None",
        listOf("" to "None") + options.filter { it.first != selfId }) { id ->
        onPick(id.ifBlank { null })
    }
}

@Composable
fun DropdownField(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    onPick: (String) -> Unit
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 38.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .clickable(enabled = options.isNotEmpty()) { open = true }
                    .padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (options.isEmpty()) UgseColors.TextFaint else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.ExpandMore, null, Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { (id, name) ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = { open = false; onPick(id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ComboBoxField(
    label: String,
    value: String?,
    options: List<Pair<String, String>>,
    onPick: (String?) -> Unit
) {
    DropdownField(label, options.firstOrNull { it.first == value }?.second ?: "None",
        listOf("" to "None") + options) { id -> onPick(id.ifBlank { null }) }
}
