package com.ugse.studio.ui.screens.editor

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.model.Camera2D
import com.ugse.studio.model.Collider2D
import com.ugse.studio.model.GameObject
import com.ugse.studio.engine.ObjectRuntime
import com.ugse.studio.model.ParallaxLayer
import com.ugse.studio.model.ParticleEmitter2D
import com.ugse.studio.model.Scene
import com.ugse.studio.model.SpriteRenderer
import com.ugse.studio.model.TileLayer
import com.ugse.studio.model.TilemapRenderer
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.UgseColors
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 2D authoring viewport drawn with Canvas.
 *
 * Why a Canvas and not the GL surface: the editor preview must be pixel-stable
 * while dragging, must keep sprites crisp under zoom, and must always match the
 * runtime's y-down world space exactly. The play path uses the real GL
 * renderer, so what you see here is the same coordinate system.
 */
@Composable
fun Scene2DViewport(
    scene: Scene,
    camera: GameObject?,
    selectedId: String?,
    gridSize: Float,
    snapToGrid: Boolean,
    showGrid: Boolean,
    tool: Editor2DTool,
    playMode: Boolean = false,
    onSelect: (String?) -> Unit,
    onMove: (id: String, dx: Float, dy: Float) -> Unit,
    onMoveEnd: () -> Unit,
    onPaintTile: (layerIndex: Int, x: Int, y: Int) -> Unit,
    onTileHover: (x: Int, y: Int) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    bitmaps: (String) -> android.graphics.Bitmap? = { null },
    hud: Map<String, String> = emptyMap(),
    fps: Float = 0f
) {
    var viewX by remember { mutableStateOf(0f) }
    var viewY by remember { mutableStateOf(0f) }
    var zoom by remember { mutableStateOf(1f) }
    var hover by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val cam = camera?.definition?.component<Camera2D>()
    // Follow the authored camera when the scene has one, otherwise free-pan.
    val camX = camera?.position?.x ?: viewX
    val camY = camera?.position?.y ?: viewY
    val ortho = cam?.orthoSize ?: 360f

    val drawable = remember(scene.objects, scene.id) {
        flatten(scene)
    }
    val selected = drawable.firstOrNull { it.definition.id == selectedId }

    BoxWithConstraints(
        modifier
            .background(Color(cam?.backgroundColor?.toArgbInt() ?: 0xFF101116.toInt()))
            .pointerInput(scene.id) {
                detectTransformGestures { _, pan, gestureZoom, _ ->
                    zoom = (zoom * gestureZoom).coerceIn(0.25f, 4f)
                    if (camera == null) {
                        viewX -= pan.x / zoom
                        viewY -= pan.y / zoom
                    }
                }
            }
            .pointerInput(scene.id, tool, zoom, camX, camY, snapToGrid, gridSize) {
                detectDragGestures(
                    onDragStart = { start ->
                        val world = screenToWorld(start, size.width, size.height, camX, camY, ortho, zoom)
                        if (tool == Editor2DTool.Move) {
                            val hit = hitTest(drawable, world, zoom)
                            if (hit != null && hit.definition.id != selectedId) onSelect(hit.definition.id)
                        }
                    },
                    onDrag = { change, drag ->
                        when (tool) {
                            Editor2DTool.Move -> {
                                val id = selectedId ?: return@detectDragGestures
                                onMove(id, drag.x / zoom, drag.y / zoom)
                            }
                            Editor2DTool.Paint, Editor2DTool.Erase -> {
                                val world = screenToWorld(change.position, size.width, size.height, camX, camY, ortho, zoom)
                                val tm = scene.objects.firstOrNull { it.component<TilemapRenderer>() != null }
                                val tile = tm?.component<TilemapRenderer>()
                                if (tm != null && tile != null) {
                                    val cellX = ((world.x - tm.position.x) / tile.tileWidth).toInt()
                                    val cellY = ((world.y - tm.position.y) / tile.tileHeight).toInt()
                                    if (hover != (cellX to cellY)) {
                                        hover = cellX to cellY
                                        onTileHover(cellX, cellY)
                                    }
                                    onPaintTile(0, cellX, cellY)
                                }
                            }
                            else -> {}
                        }
                    },
                    onDragEnd = { onMoveEnd() }
                )
            }
            .pointerInput(scene.id, tool, zoom, camX, camY) {
                detectTapGestures(
                    onTap = { position ->
                        val world = screenToWorld(position, size.width, size.height, camX, camY, ortho, zoom)
                        if (tool == Editor2DTool.Paint || tool == Editor2DTool.Erase) {
                            val tm = scene.objects.firstOrNull { it.component<TilemapRenderer>() != null }
                            val tile = tm?.component<TilemapRenderer>()
                            if (tm != null && tile != null) {
                                onPaintTile(0,
                                    ((world.x - tm.position.x) / tile.tileWidth).toInt(),
                                    ((world.y - tm.position.y) / tile.tileHeight).toInt())
                            }
                        } else {
                            onSelect(hitTest(drawable, world, zoom)?.definition?.id)
                        }
                    }
                )
            }
    ) {
        val viewportW = constraints.maxWidth.toFloat()
        val viewportH = constraints.maxHeight.toFloat()
        val scale = viewportH / (ortho * 2f) * zoom

        Canvas(Modifier.fillMaxSize()) {
            val originX = this.size.width / 2f - camX * scale
            val originY = this.size.height / 2f - camY * scale

            fun toScreen(x: Float, y: Float) = Offset(originX + x * scale, originY + y * scale)
            // Passed to DrawScope helpers as a plain lambda: a local fun has no
            // referenceable value of type (Float, Float) -> Offset here.
            val screen: (Float, Float) -> Offset = { x, y -> toScreen(x, y) }

            if (showGrid) {
                drawGrid(scale, originX, originY, gridSize)
            }

            // Object back-to-front: parallax, then sort order, then y (painter's algorithm).
            for (item in drawable.sortedWith(compareBy({ drawOrder(it) }, { it.position.y }))) {
                val def = item.definition
                if (!def.visible) continue
                val p = toScreen(item.position.x, item.position.y)
                val sprite = def.component<SpriteRenderer>()
                val animated = def.component<com.ugse.studio.model.AnimatedSprite>()
                val tilemap = def.component<TilemapRenderer>()
                val parallax = def.component<ParallaxLayer>()
                val emitter = def.component<ParticleEmitter2D>()
                val collider = def.component<Collider2D>()
                val w = (sprite?.width ?: animated?.width ?: 0f) * (def.scale.x)
                val h = (sprite?.height ?: animated?.height ?: 0f) * (def.scale.y)

                when {
                    tilemap != null -> drawTilemap(item, tilemap, screen, scale)
                    parallax != null -> {
                        val c = Color(parallax.color.toArgbInt())
                        drawRect(
                            c,
                            topLeft = Offset(0f, size.height / 2f - 80f * scale),
                            size = Size(size.width, 160f * scale)
                        )
                    }
                    emitter != null -> {
                        val c = Color(emitter.startColor.toArgbInt()).copy(alpha = 0.8f)
                        drawCircle(c, radius = 10f, center = p)
                        drawCircle(c.copy(alpha = 0.25f), radius = 22f, center = p)
                    }
                    sprite != null || animated != null -> {
                        val bmp = (sprite?.assetId)?.let { bitmaps(it) }
                        drawSprite(def, sprite, animated, bmp, p, w * scale, h * scale, scale)
                    }
                    else -> {
                        // Non-visual objects (cameras, markers) show as small icons.
                        drawCircle(UgseColors.TextFaint, 4f * scale.coerceAtLeast(0.5f), p)
                    }
                }

                if (collider != null && !playMode) {
                    val cw = collider.width * scale
                    val ch = collider.height * scale
                    val color = if (collider.isTrigger) UgseColors.Warning else UgseColors.Success
                    if (collider.shape == com.ugse.studio.model.ColliderShape2D.Circle) {
                        drawCircle(
                            color.copy(alpha = 0.5f),
                            radius = collider.radius * scale,
                            center = p,
                            style = Stroke(1.2f)
                        )
                    } else {
                        drawRect(
                            color.copy(alpha = 0.45f),
                            topLeft = Offset(p.x - cw / 2f, p.y - ch / 2f),
                            size = Size(cw, ch),
                            style = Stroke(1.2f)
                        )
                    }
                }

                if (def.component<com.ugse.studio.model.CharacterController2D>() != null && !playMode) {
                    drawCircle(UgseColors.Accent, 6f, Offset(p.x, p.y - h / 2f - 8f), style = Stroke(1.5f))
                }
                if (def.component<Camera2D>() != null) {
                    drawRect(
                        UgseColors.Accent.copy(alpha = 0.6f),
                        topLeft = Offset(p.x - 12f, p.y - 8f),
                        size = Size(24f, 16f),
                        style = Stroke(1.5f)
                    )
                }
                if (!playMode) {
                    drawLabel(def.name, Offset(p.x - w / 2f, p.y - h / 2f - 4f))
                }
            }

            if (selected != null) drawSelection(selected, screen, scale)

            if (tool == Editor2DTool.Paint) {
                hover?.let { (hx, hy) ->
                    val tm = scene.objects.firstOrNull { it.component<TilemapRenderer>() != null }
                    val tile = tm?.component<TilemapRenderer>()
                    if (tm != null && tile != null) {
                        val topLeft = toScreen(
                            tm.position.x + hx * tile.tileWidth,
                            tm.position.y + hy * tile.tileHeight
                        )
                        drawRect(
                            UgseColors.Accent.copy(alpha = 0.35f),
                            topLeft = topLeft,
                            size = Size(tile.tileWidth * scale, tile.tileHeight * scale),
                            style = Stroke(1.5f)
                        )
                    }
                }
            }
        }

        // HUD strings from scripts + FPS badge in play mode.
        if (playMode) {
            androidx.compose.foundation.layout.Column(
                Modifier.align(Alignment.TopStart)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.35f))
            ) {
                hud.entries.take(5).forEach { (name, text) ->
                    Text(
                        if (name.isBlank()) text else "$name: $text",
                        color = Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
            }
            if (fps > 0f) {
                Text(
                    "${fps.toInt()} fps",
                    color = UgseColors.Accent,
                    fontSize = 10.sp,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                )
            }
        }
    }
}

enum class Editor2DTool { Select, Move, Paint, Erase, Pan }

private data class Drawable(val definition: GameObject, val position: Vec3)

/** Flattens the hierarchy into world positions using authored transforms. */
private fun flatten(scene: Scene): List<Drawable> {
    val byId = scene.objects.associateBy { it.id }
    fun world(go: GameObject): Vec3 {
        var p = go.position
        var parent = go.parentId?.let { byId[it] }
        var guard = 0
        while (parent != null && guard++ < 32) {
            p = p + parent.position
            parent = parent.parentId?.let { byId[it] }
        }
        return p
    }
    return scene.objects.filter { it.active }
        .filter { it.component<com.ugse.studio.model.UiComponent>() == null }
        .map { Drawable(it, world(it)) }
}

private fun screenToWorld(
    screen: Offset, width: Int, height: Int,
    camX: Float, camY: Float, ortho: Float, zoom: Float
): Vec3 {
    val scale = height / (ortho * 2f) * zoom
    return Vec3((screen.x - width / 2f) / scale + camX, (screen.y - height / 2f) / scale + camY, 0f)
}

private fun hitTest(items: List<Drawable>, world: Vec3, zoom: Float): Drawable? {
    // Topmost first: reverse of draw order.
    return items.sortedWith(compareBy({ drawOrder(it) }, { it.position.y })).reversed()
        .firstOrNull { item ->
            val sprite = item.definition.component<SpriteRenderer>()
            val animated = item.definition.component<com.ugse.studio.model.AnimatedSprite>()
            val collider = item.definition.component<Collider2D>()
            val halfW = ((sprite?.width ?: animated?.width ?: collider?.width ?: 24f) * item.definition.scale.x) / 2f
            val halfH = ((sprite?.height ?: animated?.height ?: collider?.height ?: 24f) * item.definition.scale.y) / 2f
            abs(world.x - item.position.x) <= halfW + 4f && abs(world.y - item.position.y) <= halfH + 4f
        }
}

private fun drawOrder(item: Drawable): Int {
    val sprite = item.definition.component<SpriteRenderer>()
    val animated = item.definition.component<com.ugse.studio.model.AnimatedSprite>()
    val parallax = item.definition.component<ParallaxLayer>()
    val emitter = item.definition.component<ParticleEmitter2D>()
    return when {
        parallax != null -> -1000
        emitter != null -> sprite?.sortingOrder ?: (animated?.sortingOrder ?: -1)
        else -> sprite?.sortingOrder ?: animated?.sortingOrder ?: 0
    }
}

private fun DrawScope.drawGrid(scale: Float, originX: Float, originY: Float, gridSize: Float) {
    val step = (gridSize * scale).coerceAtLeast(6f)
    if (step < 6f) return
    val color = UgseColors.Border.copy(alpha = 0.45f)
    var x = originX % step
    while (x < size.width) {
        drawLine(color, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = originY % step
    while (y < size.height) {
        drawLine(color, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
    // Axes
    if (originX in 0f..size.width) {
        drawLine(UgseColors.Accent.copy(alpha = 0.35f), Offset(originX, 0f), Offset(originX, size.height), 1.4f)
    }
    if (originY in 0f..size.height) {
        drawLine(UgseColors.Error.copy(alpha = 0.3f), Offset(0f, originY), Offset(size.width, originY), 1.4f)
    }
}

private fun DrawScope.drawSprite(
    def: GameObject,
    sprite: SpriteRenderer?,
    animated: com.ugse.studio.model.AnimatedSprite?,
    bitmap: android.graphics.Bitmap?,
    center: Offset,
    width: Float,
    height: Float,
    scale: Float
) {
    val color = Color((sprite?.color ?: animated?.color ?: com.ugse.studio.model.Rgba.White).toArgbInt())
    val rotation = def.rotation.z
    val opacity = sprite?.opacity ?: 1f
    withTransform({
        translate(center.x, center.y)
        rotate(rotation)
        scale(
            if (sprite?.flipX == true) -1f else 1f,
            if (sprite?.flipY == true) -1f else 1f
        )
    }) {
        if (bitmap != null) {
            drawImage(
                image = bitmap.asImageBitmap(),
                dstOffset = androidx.compose.ui.unit.IntOffset(
                    (-width / 2f).toInt(), (-height / 2f).toInt()
                ),
                dstSize = androidx.compose.ui.unit.IntSize(
                    width.toInt().coerceAtLeast(1), height.toInt().coerceAtLeast(1)
                ),
                alpha = opacity,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                    color, androidx.compose.ui.graphics.BlendMode.Modulate
                )
            )
        } else {
            drawRoundRect(
                color = color.copy(alpha = color.alpha * opacity),
                topLeft = Offset(-width / 2f, -height / 2f),
                size = Size(width, height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * scale.coerceAtLeast(0.4f))
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.25f),
                topLeft = Offset(-width / 2f, -height / 2f),
                size = Size(width, height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * scale.coerceAtLeast(0.4f)),
                style = Stroke(1f)
            )
        }
    }
}

private fun DrawScope.drawTilemap(
    item: Drawable,
    tilemap: TilemapRenderer,
    toScreen: (Float, Float) -> Offset,
    scale: Float
) {
    val tw = tilemap.tileWidth * scale
    val th = tilemap.tileHeight * scale
    for (layer in tilemap.layers) {
        if (!layer.visible) continue
        for ((key, tileId) in layer.cells) {
            if (tileId <= 0) continue
            val parts = key.split(',')
            if (parts.size != 2) continue
            val cx = parts[0].toIntOrNull() ?: continue
            val cy = parts[1].toIntOrNull() ?: continue
            val topLeft = toScreen(
                item.position.x + cx * tilemap.tileWidth,
                item.position.y + cy * tilemap.tileHeight
            )
            drawRect(tileColor(tileId), topLeft = topLeft, size = Size(tw + 0.5f, th + 0.5f))
            drawRect(
                Color.Black.copy(alpha = 0.22f), topLeft = topLeft, size = Size(tw + 0.5f, th + 0.5f),
                style = Stroke(0.7f)
            )
        }
        if (tilemap.showGrid) {
            val extentX = (layer.cells.keys.maxOfOrNull { it.substringBefore(',').toIntOrNull() ?: 0 } ?: 0) + 1
            val extentY = (layer.cells.keys.maxOfOrNull { it.substringAfter(',').toIntOrNull() ?: 0 } ?: 0) + 1
            for (i in 0..extentX) {
                val top = toScreen(item.position.x + i * tilemap.tileWidth, item.position.y)
                val bottom = toScreen(item.position.x + i * tilemap.tileWidth,
                    item.position.y + extentY * tilemap.tileHeight)
                drawLine(UgseColors.Border.copy(alpha = 0.35f), top, bottom, 0.7f)
            }
            for (j in 0..extentY) {
                val left = toScreen(item.position.x, item.position.y + j * tilemap.tileHeight)
                val right = toScreen(item.position.x + extentX * tilemap.tileWidth,
                    item.position.y + j * tilemap.tileHeight)
                drawLine(UgseColors.Border.copy(alpha = 0.35f), left, right, 0.7f)
            }
        }
    }
}

/** Six tile palettes matching the renderer's tile colours. */
fun tileColor(tileId: Int): Color = when (tileId % 6) {
    1 -> Color(0xFF2ECC71)
    2 -> Color(0xFF27AE60)
    3 -> Color(0xFF3498DB)
    4 -> Color(0xFFE67E22)
    5 -> Color(0xFF9B59B6)
    else -> Color(0xFF7F8C8D)
}

private fun DrawScope.drawSelection(
    item: Drawable,
    toScreen: (Float, Float) -> Offset,
    scale: Float
) {
    val def = item.definition
    val sprite = def.component<SpriteRenderer>()
    val animated = def.component<com.ugse.studio.model.AnimatedSprite>()
    val collider = def.component<Collider2D>()
    val w = ((sprite?.width ?: animated?.width ?: collider?.width ?: 24f) * def.scale.x) * scale
    val h = ((sprite?.height ?: animated?.height ?: collider?.height ?: 24f) * def.scale.y) * scale
    val center = toScreen(item.position.x, item.position.y)
    val topLeft = Offset(center.x - w / 2f, center.y - h / 2f)
    drawRect(UgseColors.Accent, topLeft, Size(w, h), style = Stroke(1.6f))
    // Corner handles
    val handle = 4f
    listOf(
        topLeft,
        Offset(topLeft.x + w, topLeft.y),
        Offset(topLeft.x, topLeft.y + h),
        Offset(topLeft.x + w, topLeft.y + h)
    ).forEach { corner ->
        drawRect(UgseColors.Accent, Offset(corner.x - handle, corner.y - handle), Size(handle * 2, handle * 2))
    }
    // Rotation handle above the object
    drawLine(UgseColors.Accent, Offset(center.x, topLeft.y), Offset(center.x, topLeft.y - 18f), 1.2f)
    drawCircle(UgseColors.Accent, 4f, Offset(center.x, topLeft.y - 18f))
}

/**
 * Object labels. Compose's Canvas cannot draw text, so the label goes through
 * the platform canvas - the same approach the graph editor uses for node text.
 */
private fun DrawScope.drawLabel(text: String, at: Offset) {
    drawContext.canvas.nativeCanvas.drawText(
        text,
        at.x,
        at.y,
        android.graphics.Paint().apply {
            color = 0xFF9BA3B4.toInt()
            textSize = 9f
            isAntiAlias = true
        }
    )
}
