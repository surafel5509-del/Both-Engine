package com.ugse.studio.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.ByteArrayOutputStream

/**
 * Deterministic content generation for the free library.
 *
 * Everything is drawn on device with the platform Canvas: no downloads, no
 * licensing questions, no network permission. The same input always produces the
 * same bitmap, so reinstalling a pack does not duplicate files.
 */
object ContentPacks {

    /** Returns (fileName, png bytes) pairs for a pack. */
    fun generate(pack: Catalog.Pack, store: com.ugse.studio.core.ProjectStore, projectId: String): List<Pair<String, ByteArray>> {
        val out = ArrayList<Pair<String, ByteArray>>()
        when (pack.id) {
            "pack-neon-sprites" -> {
                val palette = intArrayOf(
                    0xFF6C63FF.toInt(), 0xFF00D9FF.toInt(), 0xFF2ECC71.toInt(),
                    0xFFF39C12.toInt(), 0xFFE74C3C.toInt(), 0xFF9B59B6.toInt()
                )
                val names = listOf("hero", "slime", "bat", "coin", "crate", "spike")
                names.forEachIndexed { index, name ->
                    val colour = palette[index % palette.size]
                    out.add("neon-$name.png" to render(64, 64) { canvas ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            this.color = colour
                            style = Paint.Style.FILL
                        }
                        canvas.drawRoundRect(RectF(6f, 6f, 58f, 58f), 12f, 12f, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 3f
                        paint.color = Color.argb(200, 255, 255, 255)
                        canvas.drawRoundRect(RectF(6f, 6f, 58f, 58f), 12f, 12f, paint)
                        // Simple face so the sprites read as characters.
                        paint.style = Paint.Style.FILL
                        paint.color = Color.argb(230, 20, 24, 32)
                        canvas.drawCircle(24f, 30f, 4f, paint)
                        canvas.drawCircle(40f, 30f, 4f, paint)
                        canvas.drawRoundRect(RectF(24f, 44f, 40f, 48f), 2f, 2f, paint)
                    })
                }
                // A second colour variant per name doubles the usable set.
                names.forEachIndexed { index, name ->
                    val colour = palette[(index + 3) % palette.size]
                    out.add("neon-$name-alt.png" to render(64, 64) { canvas ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = colour }
                        canvas.drawCircle(32f, 32f, 26f, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 3f
                        paint.color = Color.WHITE
                        canvas.drawCircle(32f, 32f, 26f, paint)
                    })
                }
            }
            "pack-pixel-platforms" -> {
                val tiles = listOf(
                    "grass" to Color.rgb(46, 204, 113),
                    "dirt" to Color.rgb(121, 85, 61),
                    "stone" to Color.rgb(127, 140, 141),
                    "metal" to Color.rgb(149, 165, 166),
                    "ice" to Color.rgb(133, 193, 233),
                    "lava" to Color.rgb(231, 76, 60)
                )
                tiles.forEach { (name, colour) ->
                    out.add("tile-$name.png" to render(32, 32) { canvas ->
                        val paint = Paint().apply { this.color = colour }
                        canvas.drawRect(0f, 0f, 32f, 32f, paint)
                        paint.color = Color.argb(60, 255, 255, 255)
                        canvas.drawRect(0f, 0f, 32f, 3f, paint)
                        paint.color = Color.argb(60, 0, 0, 0)
                        canvas.drawRect(0f, 29f, 32f, 32f, paint)
                    })
                }
            }
            "pack-ui-kit" -> {
                val items = listOf(
                    "button-primary" to Color.rgb(108, 99, 255),
                    "button-danger" to Color.rgb(231, 76, 60),
                    "button-success" to Color.rgb(46, 204, 113),
                    "bar-background" to Color.rgb(27, 29, 39),
                    "bar-fill" to Color.rgb(0, 217, 255),
                    "panel" to Color.rgb(35, 38, 51),
                    "joystick-base" to Color.argb(80, 255, 255, 255),
                    "joystick-knob" to Color.argb(200, 108, 99, 255)
                )
                items.forEach { (name, colour) ->
                    out.add("ui-$name.png" to render(128, 64) { canvas ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = colour }
                        canvas.drawRoundRect(RectF(2f, 2f, 126f, 62f), 14f, 14f, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 2f
                        paint.color = Color.argb(120, 255, 255, 255)
                        canvas.drawRoundRect(RectF(2f, 2f, 126f, 62f), 14f, 14f, paint)
                    })
                }
            }
            "pack-space-shooter" -> {
                val items = listOf(
                    "ship" to Color.rgb(0, 217, 255), "enemy-a" to Color.rgb(231, 76, 60),
                    "enemy-b" to Color.rgb(155, 89, 182), "bullet" to Color.rgb(255, 255, 255),
                    "explosion" to Color.rgb(243, 156, 18)
                )
                items.forEach { (name, colour) ->
                    out.add("space-$name.png" to render(64, 64) { canvas ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = colour }
                        val path = android.graphics.Path().apply {
                            moveTo(32f, 4f); lineTo(56f, 58f); lineTo(32f, 46f)
                            lineTo(8f, 58f); close()
                        }
                        canvas.drawPath(path, paint)
                    })
                }
                repeat(5) { index ->
                    out.add("space-star-$index.png" to render(16, 16) { canvas ->
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(180 + index * 12, 255, 255, 255)
                        }
                        canvas.drawCircle(8f, 8f, 1.5f + index * 0.4f, paint)
                    })
                }
            }
            "pack-gradient-skyboxes" -> {
                val gradients = listOf(
                    "dusk" to (intArrayOf(Color.rgb(40, 24, 72), Color.rgb(214, 93, 177))),
                    "dawn" to (intArrayOf(Color.rgb(60, 40, 90), Color.rgb(255, 176, 120))),
                    "night" to (intArrayOf(Color.rgb(6, 10, 26), Color.rgb(28, 46, 92))),
                    "desert" to (intArrayOf(Color.rgb(80, 60, 40), Color.rgb(240, 200, 140))),
                    "forest" to (intArrayOf(Color.rgb(12, 40, 28), Color.rgb(120, 190, 130))),
                    "arctic" to (intArrayOf(Color.rgb(30, 50, 70), Color.rgb(200, 230, 250)))
                )
                gradients.forEach { (name, colours) ->
                    out.add("skybox-$name.png" to render(256, 256) { canvas ->
                        val paint = Paint()
                        paint.shader = android.graphics.LinearGradient(
                            0f, 0f, 0f, 256f, colours[0], colours[1],
                            android.graphics.Shader.TileMode.CLAMP
                        )
                        canvas.drawRect(0f, 0f, 256f, 256f, paint)
                    })
                }
            }
            "pack-tone-audio" -> {
                // Tone clips are synthesised as 16-bit PCM WAV so they are real,
                // playable audio rather than placeholder files.
                val tones = listOf(
                    "tone-pickup" to (880.0 to 0.18),
                    "tone-jump" to (440.0 to 0.14),
                    "tone-hit" to (160.0 to 0.22),
                    "tone-win" to (660.0 to 0.5),
                    "tone-lose" to (220.0 to 0.45)
                )
                tones.forEach { (name, spec) ->
                    out.add("$name.wav" to toneWav(spec.first, spec.second))
                }
            }
        }
        return out
    }

    private fun render(width: Int, height: Int, draw: (Canvas) -> Unit): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)
        draw(canvas)
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        bitmap.recycle()
        return stream.toByteArray()
    }

    /** 44.1 kHz mono 16-bit PCM with a short fade so the clip does not click. */
    private fun toneWav(frequency: Double, seconds: Double): ByteArray {
        val sampleRate = 44_100
        val samples = (sampleRate * seconds).toInt()
        val data = ByteArray(samples * 2)
        val fade = (sampleRate * 0.01).toInt().coerceAtLeast(1)
        for (i in 0 until samples) {
            val envelope = when {
                i < fade -> i.toDouble() / fade
                i > samples - fade -> (samples - i).toDouble() / fade
                else -> 1.0
            }
            val value = (kotlin.math.sin(2 * Math.PI * frequency * i / sampleRate) * 0.35 * envelope * 32767)
                .toInt().coerceIn(-32768, 32767)
            data[i * 2] = (value and 0xFF).toByte()
            data[i * 2 + 1] = ((value shr 8) and 0xFF).toByte()
        }
        val header = ByteArray(44)
        fun putString(offset: Int, text: String) {
            text.forEachIndexed { index, c -> header[offset + index] = c.code.toByte() }
        }
        fun putInt(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
            header[offset + 2] = ((value shr 16) and 0xFF).toByte()
            header[offset + 3] = ((value shr 24) and 0xFF).toByte()
        }
        fun putShort(offset: Int, value: Int) {
            header[offset] = (value and 0xFF).toByte()
            header[offset + 1] = ((value shr 8) and 0xFF).toByte()
        }
        putString(0, "RIFF")
        putInt(4, 36 + data.size)
        putString(8, "WAVE")
        putString(12, "fmt ")
        putInt(16, 16)
        putShort(20, 1)          // PCM
        putShort(22, 1)          // mono
        putInt(24, sampleRate)
        putInt(28, sampleRate * 2)
        putShort(32, 2)          // block align
        putShort(34, 16)         // bits per sample
        putString(36, "data")
        putInt(40, data.size)
        return header + data
    }
}
