package com.ugse.studio.core

import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.Ids
import com.ugse.studio.model.Project
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * File layout of a project bundle (documented in docs/PROJECT_FORMAT.md):
 *
 * ```
 * <root>/<projectId>/
 *   project.json          canonical project description (UTF-8, pretty JSON)
 *   assets/<id>.<ext>     binary assets, referenced by AssetRef.path
 *   thumbnail.png         dashboard thumbnail (optional)
 *   history/              timestamped snapshots, newest last (max HISTORY_LIMIT)
 *   backup/project.json   last known good copy written before destructive ops
 *   meta.json             studio-only bookkeeping (never needed by a game)
 * ```
 *
 * All writes go through a temp file + atomic rename so a crash mid-save can never
 * leave a half-written project. Every user-supplied identifier is validated
 * before it is used as a path component.
 */
class ProjectStore(val root: File) {

    companion object {
        const val HISTORY_LIMIT = 25
        const val BACKUP_DIR = "backup"
        const val HISTORY_DIR = "history"
        const val ASSETS_DIR = "assets"
        const val PROJECT_FILE = Project.MANIFEST_NAME

        // Hard caps that keep a malicious or corrupt import from filling storage.
        const val MAX_PROJECT_BYTES = 48L * 1024 * 1024
        const val MAX_ASSET_BYTES = 128L * 1024 * 1024
        const val MAX_HISTORY_FILE_BYTES = 16L * 1024 * 1024

        private val SAFE_ID = Regex("^[A-Za-z0-9._-]{1,80}$")

        fun isValidId(id: String): Boolean =
            SAFE_ID.matches(id) && !id.startsWith(".") && !id.contains("..")
    }

    init {
        if (!root.exists()) root.mkdirs()
    }

    // ------------------------------------------------------------------ paths

    fun projectDir(projectId: String): File {
        require(isValidId(projectId)) { "Invalid project id '$projectId'" }
        return File(root, projectId)
    }

    fun projectFile(projectId: String) = File(projectDir(projectId), PROJECT_FILE)

    fun assetFile(projectId: String, assetId: String, ext: String = ""): File {
        require(isValidId(assetId)) { "Invalid asset id '$assetId'" }
        val dir = File(projectDir(projectId), ASSETS_DIR).apply { mkdirs() }
        val suffix = if (ext.isBlank()) "" else "." + safeExtension(ext)
        return File(dir, assetId + suffix)
    }

    private fun safeExtension(ext: String): String {
        val clean = ext.lowercase().removePrefix(".").filter { it.isLetterOrDigit() }.take(8)
        return if (clean.isEmpty()) "bin" else clean
    }

    // ------------------------------------------------------------------- load

    fun exists(projectId: String): Boolean =
        isValidId(projectId) && projectFile(projectId).isFile

    fun load(projectId: String): Project {
        val file = projectFile(projectId)
        if (!file.isFile) throw IOException("Project '$projectId' was not found")
        if (file.length() > MAX_PROJECT_BYTES) throw IOException("Project file is too large (${file.length()} bytes)")
        return try {
            ProjectCodec.parse(file.readText(Charsets.UTF_8))
        } catch (e: Exception) {
            // Fall back to the backup written before the last destructive save.
            val backup = File(projectDir(projectId), "$BACKUP_DIR/$PROJECT_FILE")
            if (backup.isFile) {
                try {
                    ProjectCodec.parse(backup.readText(Charsets.UTF_8))
                } catch (inner: Exception) {
                    throw IOException("Project file is corrupt and the backup could not be read", inner)
                }
            } else {
                throw IOException("Project file is corrupt: ${e.message}", e)
            }
        }
    }

    /** Ids of every project bundle currently on disk, newest first (by save time). */
    fun listProjectIds(): List<String> = (root.listFiles() ?: emptyArray())
        .filter { it.isDirectory && isValidId(it.name) && File(it, PROJECT_FILE).isFile }
        .sortedByDescending { projectFile(it.name).lastModified() }
        .map { it.name }

    // ------------------------------------------------------------------- save

    /**
     * Writes the project atomically. When [keepHistory] is true the previous
     * version is copied into `history/` first (called on significant edits, not
     * on every autosave).
     */
    fun save(project: Project, keepHistory: Boolean = false): Project {
        val dir = projectDir(project.id).apply { mkdirs() }
        val target = File(dir, PROJECT_FILE)
        val updated = project.touch()

        if (keepHistory && target.isFile) {
            snapshotInternal(dir, project.id, "edit")
        }
        // Backup the last good file before overwriting.
        if (target.isFile) {
            val backupDir = File(dir, BACKUP_DIR).apply { mkdirs() }
            copyFile(target, File(backupDir, PROJECT_FILE))
        }

        val text = ProjectCodec.write(updated)
        atomicWrite(target, text.toByteArray(Charsets.UTF_8))
        writeMeta(dir, updated)
        return updated
    }

    /** Saves a copy of the current file for version history (capped, oldest pruned). */
    fun snapshot(projectId: String, label: String = "snapshot"): File? {
        val dir = projectDir(projectId)
        return snapshotInternal(dir, projectId, label)
    }

    private fun snapshotInternal(dir: File, projectId: String, label: String): File? {
        val source = File(dir, PROJECT_FILE)
        if (!source.isFile) return null
        val historyDir = File(dir, HISTORY_DIR).apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        val safeLabel = label.filter { it.isLetterOrDigit() || it == '-' || it == '_' }.take(24).ifEmpty { "snapshot" }
        val dest = File(historyDir, "${stamp}_${safeLabel}.json")
        copyFile(source, dest)
        val files = (historyDir.listFiles() ?: emptyArray()).sortedBy { it.name }
        if (files.size > HISTORY_LIMIT) {
            files.take(files.size - HISTORY_LIMIT).forEach { it.delete() }
        }
        return dest
    }

    data class VersionInfo(val file: File, val timestamp: Long, val label: String) {
        val displayName: String
            get() = java.text.SimpleDateFormat("MMM d, HH:mm:ss", java.util.Locale.getDefault())
                .format(java.util.Date(timestamp))
        val sizeBytes: Long get() = file.length()
    }

    fun versions(projectId: String): List<VersionInfo> {
        val dir = File(projectDir(projectId), HISTORY_DIR)
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension == "json" }
            .map { f ->
                val name = f.nameWithoutExtension
                val parts = name.split('_', limit = 2)
                VersionInfo(f, parts.getOrNull(0)?.toLongOrNull() ?: f.lastModified(), parts.getOrNull(1) ?: "edit")
            }
            .sortedByDescending { it.timestamp }
    }

    fun restoreVersion(projectId: String, version: VersionInfo): Project {
        if (version.file.length() > MAX_HISTORY_FILE_BYTES) throw IOException("Version file too large")
        val restored = ProjectCodec.parse(version.file.readText(Charsets.UTF_8))
        // Keep the current state in history before replacing it.
        snapshot(projectId, "before-restore")
        save(restored.copy(id = projectId), keepHistory = false)
        return restored.copy(id = projectId)
    }

    // ---------------------------------------------------------------- delete

    fun delete(projectId: String) {
        val dir = projectDir(projectId)
        if (dir.exists()) dir.deleteRecursively()
    }

    /** Copies a project bundle to a new id (used by Duplicate). */
    fun duplicate(projectId: String, newName: String): Project {
        val source = load(projectId)
        val newId = Ids.next("project")
        val copy = source.copy(
            id = newId,
            name = newName,
            created = System.currentTimeMillis(),
            modified = System.currentTimeMillis()
        )
        val destDir = projectDir(newId).apply { mkdirs() }
        // Copy asset binaries.
        val srcAssets = File(projectDir(projectId), ASSETS_DIR)
        if (srcAssets.isDirectory) {
            val destAssets = File(destDir, ASSETS_DIR).apply { mkdirs() }
            srcAssets.listFiles()?.forEach { copyFile(it, File(destAssets, it.name)) }
        }
        File(projectDir(projectId), "thumbnail.png").takeIf { it.isFile }?.let {
            copyFile(it, File(destDir, "thumbnail.png"))
        }
        return save(copy)
    }

    // ---------------------------------------------------------------- assets

    /**
     * Copies [input] into the project bundle, validating type and size. Returns
     * the AssetRef to store in the project; the caller updates the project.
     */
    fun importAsset(
        projectId: String,
        input: InputStream,
        fileName: String,
        type: String,
        maxBytes: Long = MAX_ASSET_BYTES
    ): AssetRef {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val assetId = Ids.next("asset")
        val dest = assetFile(projectId, assetId, ext)
        var written = 0L
        dest.outputStream().buffered().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                written += read
                if (written > maxBytes) {
                    out.close()
                    dest.delete()
                    throw IOException("Asset is larger than the ${maxBytes / (1024 * 1024)} MB limit")
                }
                out.write(buffer, 0, read)
            }
        }
        return AssetRef(
            id = assetId,
            name = fileName,
            type = type,
            path = "$ASSETS_DIR/${dest.name}",
            sizeBytes = written,
            imported = System.currentTimeMillis(),
            meta = mapOf("originalExtension" to ext)
        )
    }

    /**
     * Resolves an asset's relative path to a readable file.
     *
     * `open` so a host whose assets live elsewhere (the exported game player
     * reads them out of the APK) can substitute its own resolution while every
     * other store behaviour stays intact.
     */
    open fun assetPath(projectId: String, path: String): File? {
        // Reject absolute paths and traversal outside the bundle.
        if (path.isBlank() || path.startsWith("/") || path.contains("..")) return null
        val file = File(projectDir(projectId), path)
        val canonical = try {
            file.canonicalFile
        } catch (e: IOException) {
            return null
        }
        val rootCanonical = projectDir(projectId).canonicalFile
        return if (canonical.path.startsWith(rootCanonical.path + File.separator)) canonical.takeIf { it.isFile } else null
    }

    // ------------------------------------------------------------- thumbnails

    fun writeThumbnail(projectId: String, png: ByteArray) {
        val dir = projectDir(projectId).apply { mkdirs() }
        atomicWrite(File(dir, "thumbnail.png"), png)
    }

    fun thumbnail(projectId: String): File? =
        if (isValidId(projectId)) File(projectDir(projectId), "thumbnail.png").takeIf { it.isFile } else null

    // ----------------------------------------------------------- export/import

    /** Packs the whole bundle into a zip stream (exports + backup). */
    fun exportZip(projectId: String, out: java.io.OutputStream) {
        val dir = projectDir(projectId)
        ZipOutputStream(out.buffered()).use { zip ->
            dir.walkTopDown()
                .filter { it.isFile && it.parentFile?.name != BACKUP_DIR }
                .forEach { f ->
                    val rel = f.relativeTo(dir).path.replace(File.separatorChar, '/')
                    zip.putNextEntry(ZipEntry(rel))
                    f.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
    }

    /**
     * Imports a `.ugsproj` zip or a bare project.json. Entries are sanitized:
     * absolute paths and `..` are rejected, and the total extracted size is
     * capped.
     */
    fun importZip(input: InputStream, renameTo: String? = null): Project {
        val tempId = Ids.next("import")
        val dir = projectDir(tempId).apply { mkdirs() }
        var total = 0L
        try {
            ZipInputStream(input.buffered()).use { zip ->
                var entry = zip.nextEntry
                var manifest: Project? = null
                while (entry != null) {
                    val name = entry.name.replace('\\', '/')
                    if (entry.isDirectory) {
                        entry = zip.nextEntry; continue
                    }
                    if (name.startsWith("/") || name.contains("..")) {
                        throw IOException("Refusing unsafe path in archive: $name")
                    }
                    val outFile = File(dir, name)
                    if (!outFile.canonicalPath.startsWith(dir.canonicalPath + File.separator)) {
                        throw IOException("Refusing path outside the project folder: $name")
                    }
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = zip.read(buf)
                            if (read <= 0) break
                            total += read
                            if (total > MAX_ASSET_BYTES * 2) throw IOException("Archive is too large")
                            out.write(buf, 0, read)
                        }
                    }
                    if (name.endsWith(PROJECT_FILE)) {
                        manifest = ProjectCodec.parse(outFile.readText(Charsets.UTF_8))
                    }
                    entry = zip.nextEntry
                }
                val parsed = manifest ?: throw IOException("Archive does not contain $PROJECT_FILE")
                val newId = Ids.next("project")
                val target = projectDir(newId).apply { mkdirs() }
                dir.copyRecursively(target, overwrite = true)
                dir.deleteRecursively()
                val imported = parsed.copy(
                    id = newId,
                    name = renameTo ?: parsed.name,
                    modified = System.currentTimeMillis()
                )
                return save(imported)
            }
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        }
    }

    // ------------------------------------------------------------------- meta

    private fun writeMeta(dir: File, project: Project) {
        val meta = JsonWriter.obj(
            "lastSaved" to JsonNumber(System.currentTimeMillis().toDouble()),
            "studioFormat" to JsonNumber(Project.FORMAT_VERSION.toDouble()),
            "kind" to JsonString(project.kind)
        )
        runCatching { atomicWrite(File(dir, "meta.json"), meta.toJson(true).toByteArray(Charsets.UTF_8)) }
    }

    fun totalSizeBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    // ---------------------------------------------------------------- helpers

    private fun atomicWrite(target: File, bytes: ByteArray) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.flush()
            (out as? java.io.FileOutputStream)?.fd?.sync()
        }
        if (target.exists() && !target.delete()) {
            // Windows-style rename semantics; on Android delete+rename always works.
            tmp.delete()
            throw IOException("Could not replace ${target.name}")
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun copyFile(from: File, to: File) {
        if (from.canonicalPath == to.canonicalPath) return
        to.parentFile?.mkdirs()
        from.inputStream().use { input -> to.outputStream().use { input.copyTo(it) } }
    }
}
