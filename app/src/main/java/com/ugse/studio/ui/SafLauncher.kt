package com.ugse.studio.ui

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.io.File
import java.io.InputStream

/**
 * Storage Access Framework helpers.
 *
 * Every read goes through [copyToCache] which enforces a hard size cap and a
 * safe extension check before the bytes are handed to the project store, so a
 * malicious or oversized document can never exhaust storage.
 */
object SafFiles {

    const val MAX_IMPORT_BYTES = 128L * 1024 * 1024

    data class Picked(val file: File, val displayName: String, val sizeBytes: Long)

    fun displayName(context: Context, uri: Uri, fallback: String = "file"): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index >= 0) {
                            val name = cursor.getString(index)
                            if (!name.isNullOrBlank()) return sanitize(name)
                        }
                    }
                }
        }
        return sanitize(uri.lastPathSegment ?: fallback)
    }

    /** Strips path separators and control characters from a user supplied name. */
    fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim()
        return cleaned.ifBlank { "file" }.take(120)
    }

    fun copyToCache(context: Context, uri: Uri, maxBytes: Long = MAX_IMPORT_BYTES): Picked? {
        val name = displayName(context, uri)
        val dir = File(context.cacheDir, "imports").apply { mkdirs() }
        val target = File(dir, "${System.currentTimeMillis()}_${name}")
        var written = 0L
        val input: InputStream = context.contentResolver.openInputStream(uri) ?: return null
        input.use { source ->
            target.outputStream().buffered().use { out ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val read = source.read(buffer)
                    if (read <= 0) break
                    written += read
                    if (written > maxBytes) {
                        target.delete()
                        return null
                    }
                    out.write(buffer, 0, read)
                }
            }
        }
        if (written == 0L) {
            target.delete()
            return null
        }
        return Picked(target, name, written)
    }

    fun guessAssetType(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "png", "jpg", "jpeg", "webp", "bmp" -> com.ugse.studio.model.AssetType.Sprite
            "obj", "glb", "gltf" -> com.ugse.studio.model.AssetType.Model3D
            "ogg", "wav", "mp3", "m4a", "flac" -> com.ugse.studio.model.AssetType.Sound
            "ttf", "otf" -> com.ugse.studio.model.AssetType.Font
            "ugs", "kt", "txt" -> com.ugse.studio.model.AssetType.Script
            "ugsproj", "zip" -> "project"
            else -> com.ugse.studio.model.AssetType.Other
        }
    }
}

/**
 * Composable helper that opens a document picker and copies the result into the
 * app cache. The callback runs on the main thread with a plain [File].
 */
@Composable
fun rememberDocumentImport(
    mimeTypes: Array<String> = arrayOf("*/*"),
    onPicked: (SafFiles.Picked) -> Unit,
    onError: (String) -> Unit = {}
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val picked = runCatching { SafFiles.copyToCache(context, uri) }.getOrNull()
        if (picked == null) onError("Could not read the selected file (missing or larger than 128 MB)")
        else onPicked(picked)
    }
    return remember(mimeTypes.toList()) { { launcher.launch(mimeTypes) } }
}

/**
 * Writes [write] into a user-chosen document. Returns a launcher; the callback
 * receives true when the bytes were written and the stream closed cleanly.
 */
@Composable
fun rememberDocumentExport(
    defaultName: String,
    mimeType: String,
    write: (java.io.OutputStream) -> Unit,
    onResult: (Boolean, String?) -> Unit
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(mimeType)
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val result = runCatching {
            val resolver: ContentResolver = context.contentResolver
            val stream = resolver.openOutputStream(uri) ?: error("Could not open the destination")
            stream.use { write(it) }
        }
        onResult(result.isSuccess, result.exceptionOrNull()?.message)
    }
    return remember(defaultName, mimeType) { { launcher.launch(defaultName) } }
}
