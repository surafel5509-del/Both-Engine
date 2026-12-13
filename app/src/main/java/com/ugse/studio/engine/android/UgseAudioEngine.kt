package com.ugse.studio.engine.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.LruCache
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.engine.AudioSink
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.AssetType
import com.ugse.studio.model.Material
import com.ugse.studio.model.Project
import com.ugse.studio.model.Vec3
import java.io.File

/**
 * Decodes project assets for playback: bitmaps (with downscale + LRU cache so
 * low-end phones do not allocate a 4k texture), audio via SoundPool/MediaPlayer,
 * and material lookup.
 */
class ProjectAssetProvider(
    private val context: Context,
    private val store: ProjectStore,
    private var project: Project
) : com.ugse.studio.engine.gl.SceneRenderer.AssetProvider {

    @Volatile private var projectId: String = project.id

    fun updateProject(project: Project) {
        this.project = project
        this.projectId = project.id
    }

    /**
     * Resolves asset id -> bitmap. Lets the editor's Canvas viewport reuse the
     * same decoding and LRU cache the GL renderer uses.
     */
    operator fun invoke(assetId: String): android.graphics.Bitmap? = bitmap(assetId)

    // LruCache sizes are in kilobytes here: 24 * 1024 KB = 24 MB of decoded
    // bitmaps, which comfortably covers a level's sprites on a mid-range device.
    private val bitmapCache = object : LruCache<String, Bitmap>(24 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    override fun bitmap(assetId: String, maxSize: Int): Bitmap? {
        bitmapCache.get(assetId)?.let { return it }
        val asset = project.asset(assetId) ?: return null
        val file = store.assetPath(projectId, asset.path) ?: return null
        if (!file.isFile) return null
        val bitmap = decodeScaled(file, maxSize) ?: return null
        bitmapCache.put(assetId, bitmap)
        return bitmap
    }

    /** Decodes without loading the full-size bitmap into memory first. */
    fun decodeScaled(file: File, maxSize: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            var w = bounds.outWidth
            var h = bounds.outHeight
            while (w / 2 >= maxSize || h / 2 >= maxSize) {
                sample *= 2; w /= 2; h /= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (e: OutOfMemoryError) {
            bitmapCache.evictAll()
            null
        } catch (e: Exception) {
            null
        }
    }

    fun assetSize(assetId: String): Pair<Int, Int>? {
        val asset = project.asset(assetId) ?: return null
        val file = store.assetPath(projectId, asset.path) ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return if (bounds.outWidth > 0) bounds.outWidth to bounds.outHeight else null
    }

    override fun material(id: String?): Material? = project.material(id)

    override fun findMaterialIn(world: com.ugse.studio.engine.World, id: String?): Material =
        project.material(id) ?: project.defaultMaterial()

    fun clearCache() {
        bitmapCache.evictAll()
    }
}

/**
 * Audio engine: SoundPool for short overlapping SFX, MediaPlayer for music and
 * long clips, per-bus volumes matching the Audio Studio mixer, and optional
 * distance attenuation for spatial sources.
 */
class UgseAudioEngine(private val context: Context) : AudioSink {

    private class LoadedSound(val soundId: Int, val assetId: String)

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(16)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    private val loaded = HashMap<String, LoadedSound>()
    private val streams = HashMap<String, Int>() // assetId -> streamId
    private var musicPlayer: MediaPlayer? = null
    private var musicAsset: String? = null
    private val busVolumes = HashMap<String, Float>().apply {
        put("master", 1f); put("sfx", 1f); put("music", 0.8f); put("voice", 1f)
    }
    private var fileResolver: ((String) -> File?)? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun setFileResolver(resolver: (String) -> File?) {
        fileResolver = resolver
        loaded.values.forEach { soundPool.unload(it.soundId) }
        loaded.clear()
    }

    override fun play(
        assetId: String,
        volume: Float,
        pitch: Float,
        loop: Boolean,
        spatial: Boolean,
        position: Vec3,
        bus: String
    ) {
        val type = assetType(assetId)
        if (bus == "music" || type == AssetType.Music) {
            playMusic(assetId, volume, loop)
            return
        }
        val file = fileResolver?.invoke(assetId) ?: return
        if (!file.isFile) return
        val sound = loaded[assetId] ?: run {
            val id = soundPool.load(file.absolutePath, 1)
            LoadedSound(id, assetId).also { loaded[assetId] = it }
        }
        val effectiveVolume = (volume * busVolume(bus)).coerceIn(0f, 2f)
        val stream = soundPool.play(
            sound.soundId,
            effectiveVolume,
            effectiveVolume,
            if (loop) 0 else 1,
            if (loop) -1 else 0,
            pitch.coerceIn(0.5f, 2f)
        )
        if (loop) streams[assetId] = stream
    }

    private fun playMusic(assetId: String, volume: Float, loop: Boolean) {
        if (musicAsset == assetId && musicPlayer?.isPlaying == true) return
        stopMusic()
        val file = fileResolver?.invoke(assetId) ?: return
        if (!file.isFile) return
        try {
            val player = MediaPlayer()
            player.setDataSource(file.absolutePath)
            player.isLooping = loop
            player.setVolume(volume * busVolume("music"), volume * busVolume("music"))
            player.setOnPreparedListener { it.start() }
            player.setOnErrorListener { _, _, _ -> true }
            player.prepareAsync()
            musicPlayer = player
            musicAsset = assetId
        } catch (e: Exception) {
            musicPlayer?.release()
            musicPlayer = null
            musicAsset = null
        }
    }

    private fun stopMusic() {
        musicPlayer?.let {
            try { it.stop() } catch (e: IllegalStateException) { /* already stopped */ }
            it.release()
        }
        musicPlayer = null
        musicAsset = null
    }

    override fun stop(assetId: String) {
        streams.remove(assetId)?.let { soundPool.stop(it) }
        loaded[assetId]?.let { soundPool.stop(it.soundId) }
        if (musicAsset == assetId) stopMusic()
    }

    override fun stopAll() {
        soundPool.autoPause()
        streams.clear()
        stopMusic()
    }

    override fun setBusVolume(bus: String, volume: Float) {
        busVolumes[bus] = volume.coerceIn(0f, 1f)
        musicPlayer?.setVolume(volume * busVolume("music") * busVolume("master"),
            volume * busVolume("music") * busVolume("master"))
    }

    fun configureMixer(master: Float, music: Float, sfx: Float, voice: Float) {
        busVolumes["master"] = master.coerceIn(0f, 1f)
        busVolumes["music"] = music.coerceIn(0f, 1f)
        busVolumes["sfx"] = sfx.coerceIn(0f, 1f)
        busVolumes["voice"] = voice.coerceIn(0f, 1f)
        musicPlayer?.setVolume(busVolumes["music"]!! * busVolumes["master"]!!,
            busVolumes["music"]!! * busVolumes["master"]!!)
    }

    fun busVolume(bus: String): Float = (busVolumes[bus] ?: 1f) * (busVolumes["master"] ?: 1f)

    override fun isPlaying(assetId: String): Boolean {
        if (musicAsset == assetId) return musicPlayer?.isPlaying == true
        return streams.containsKey(assetId)
    }

    fun release() {
        stopAll()
        loaded.values.forEach { soundPool.unload(it.soundId) }
        loaded.clear()
        soundPool.release()
    }

    private fun assetType(assetId: String): String = "sound"

    /** Preview a single sound file (Asset Manager / Audio Studio). */
    fun preview(file: File, volume: Float = 1f) {
        val id = soundPool.load(file.absolutePath, 1)
        soundPool.setOnLoadCompleteListener { pool, soundId, status ->
            if (status == 0) pool.play(soundId, volume, volume, 1, 0, 1f)
        }
    }
}

/** Haptics + system UI helpers used by scripts (`haptic()`, `screenShake`). */
class HapticFeedback(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    fun buzz(millis: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(millis.toLong().coerceIn(10, 400), 120))
            } else {
                @Suppress("DEPRECATION")
                v.vibrate(millis.toLong().coerceIn(10, 400))
            }
        } catch (e: Exception) {
            // Some devices disable haptics; gameplay must not break.
        }
    }
}
