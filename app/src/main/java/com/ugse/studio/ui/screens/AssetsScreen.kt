package com.ugse.studio.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.AssetRef
import com.ugse.studio.model.AssetType
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.ConfirmDialog
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.ScreenHeader
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.SearchField
import com.ugse.studio.ui.SafFiles
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import com.ugse.studio.ui.rememberDocumentExport
import com.ugse.studio.ui.rememberDocumentImport
import java.io.File

/**
 * Asset manager: real import from SAF into the project bundle, thumbnail
 * previews decoded from the stored file, rename, delete, share/export and the
 * audio previewer. When no project is open the screen explains why it is empty.
 */
@Composable
fun AssetsScreen(editor: EditorViewModel, onOpenStore: () -> Unit) {
    val app = UgseApplication.instance
    val state by editor.state.collectAsState()
    val project = state.project
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var importingType by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<AssetRef?>(null) }
    var deleteTarget by remember { mutableStateOf<AssetRef?>(null) }
    var previewTarget by remember { mutableStateOf<AssetRef?>(null) }
    var exportTarget by remember { mutableStateOf<AssetRef?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberDocumentImport(
        mimeTypes = arrayOf("*/*"),
        onPicked = { picked ->
            val proj = project
            if (proj == null) {
                status = "Open a project first"
            } else {
                val type = importingType ?: SafFiles.guessAssetType(picked.displayName)
                editor.importAsset(proj.id, picked.file, picked.displayName, type) { ref ->
                    status = if (ref != null) "Imported ${ref.name}" else "Import failed"
                    picked.file.delete()
                }
            }
        },
        onError = { status = it }
    )

    val exportLauncher = rememberDocumentExport(
        defaultName = exportTarget?.name ?: "asset",
        mimeType = "application/octet-stream",
        write = { out ->
            val proj = project ?: error("No project")
            val asset = exportTarget ?: error("No asset")
            val file = app.projectStore.assetPath(proj.id, asset.path) ?: error("Asset file missing")
            file.inputStream().use { it.copyTo(out) }
        },
        onResult = { ok, error ->
            status = if (ok) "Asset exported" else "Export failed: $error"
            exportTarget = null
        }
    )

    val assets = project?.assets ?: emptyList()
    val visible = assets.filter { asset ->
        val matchesQuery = query.isBlank() || asset.name.contains(query, ignoreCase = true)
        val matchesFilter = when (filter) {
            "image" -> asset.type in setOf(AssetType.Sprite, AssetType.Texture, AssetType.SpriteSheet)
            "audio" -> asset.type in setOf(AssetType.Sound, AssetType.Music)
            "model" -> asset.type == AssetType.Model3D
            "other" -> asset.type in setOf(AssetType.Other, AssetType.Script, AssetType.Font)
            else -> true
        }
        matchesQuery && matchesFilter
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(
            "Assets",
            project?.let { "${it.assets.size} in '${it.name}' · ${formatBytes(it.assets.sumOf { a -> a.sizeBytes })}" }
                ?: "No project open"
        ) {
            SecondaryButton("Store") { onOpenStore() }
        }

        if (project == null) {
            EmptyState(
                "No project open",
                "Open a project to manage its sprites, audio, models and scripts.",
                Icons.Outlined.Category
            )
            return@Column
        }

        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { SearchField(query, { query = it }, "Search assets") }
            SecondaryButton("Import", icon = Icons.Default.Upload) {
                importingType = null
                importLauncher()
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(listOf(
                "all" to "All ${assets.size}",
                "image" to "Images ${assets.count { it.type in setOf(AssetType.Sprite, AssetType.Texture, AssetType.SpriteSheet) }}",
                "audio" to "Audio ${assets.count { it.type in setOf(AssetType.Sound, AssetType.Music) }}",
                "model" to "Models ${assets.count { it.type == AssetType.Model3D }}",
                "other" to "Other ${assets.count { it.type in setOf(AssetType.Other, AssetType.Script, AssetType.Font) }}"
            )) { (key, label) -> Chip(label, selected = filter == key) { filter = key } }
        }
        StatusBar(status)
        Spacer(Modifier.height(6.dp))

        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize()) {
                EmptyState(
                    if (assets.isEmpty()) "No assets yet" else "No matches",
                    if (assets.isEmpty()) "Import a PNG, an OGG/WAV or a model to use it in your scenes."
                    else "Try a different search or category.",
                    Icons.Default.Image
                ) {
                    PrimaryButton("Import a file", icon = Icons.Default.Upload) {
                        importingType = null
                        importLauncher()
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                contentPadding = PaddingValues(20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(visible, key = { it.id }) { asset ->
                    AssetCard(
                        asset = asset,
                        projectId = project.id,
                        onOpen = { previewTarget = asset },
                        onRename = { renameTarget = asset },
                        onDelete = { deleteTarget = asset },
                        onExport = { exportTarget = asset; exportLauncher() },
                        onReplace = { importingType = asset.type; importLauncher() }
                    )
                }
            }
        }
    }

    renameTarget?.let { asset ->
        TextInputDialog(
            title = "Rename asset",
            initial = asset.name,
            onDismiss = { renameTarget = null },
            onConfirm = { name -> editor.renameAsset(asset.id, name); renameTarget = null }
        )
    }

    deleteTarget?.let { asset ->
        ConfirmDialog(
            title = "Delete '${asset.name}'?",
            message = "Objects using this asset will fall back to their placeholder look.",
            confirmText = "Delete",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = { editor.deleteAsset(asset.id); deleteTarget = null; status = "Asset deleted" }
        )
    }

    // `project` is nullable state and is re-read inside lambdas, so the dialog
    // reads it defensively rather than assuming the earlier null check holds here.
    previewTarget?.let { asset ->
        project?.let { openProject ->
            AssetPreviewDialog(asset, openProject.id, onDismiss = { previewTarget = null })
        }
    }
}

@Composable
private fun AssetCard(
    asset: AssetRef,
    projectId: String,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onReplace: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val accent = UgseColors.forAssetType(asset.type)
    Panel(Modifier.fillMaxWidth(), padding = PaddingValues(0.dp), onClick = onOpen) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(90.dp)
                .background(accent.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (asset.type in setOf(AssetType.Sprite, AssetType.Texture, AssetType.SpriteSheet)) {
                AssetThumbnail(projectId, asset, Modifier.fillMaxSize())
            } else {
                Icon(
                    when (asset.type) {
                        AssetType.Sound, AssetType.Music -> Icons.Default.MusicNote
                        AssetType.Model3D -> Icons.Default.ViewInAr
                        else -> Icons.Default.Audiotrack
                    },
                    null, Modifier.size(28.dp), tint = accent
                )
            }
            Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.TopEnd) {
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Default.MoreVert, "Options", Modifier.size(16.dp))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Rename") }, onClick = { menu = false; onRename() })
                        DropdownMenuItem(text = { Text("Replace file") }, onClick = { menu = false; onReplace() })
                        DropdownMenuItem(
                            text = { Text("Export copy") },
                            leadingIcon = { Icon(Icons.Default.Share, null, Modifier.size(16.dp)) },
                            onClick = { menu = false; onExport() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onDelete() }
                        )
                    }
                }
            }
        }
        Column(Modifier.padding(8.dp)) {
            Text(asset.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(asset.type, accent)
                Spacer(Modifier.width(6.dp))
                Text(formatBytes(asset.sizeBytes), style = MaterialTheme.typography.bodySmall, fontSize = 10.sp)
            }
        }
    }
}

/** Decodes the stored asset file to a preview bitmap, cached per path. */
@Composable
fun AssetThumbnail(projectId: String, asset: AssetRef, modifier: Modifier = Modifier) {
    val app = UgseApplication.instance
    val bitmap = remember(projectId, asset.id, asset.path) {
        runCatching {
            val file: File = app.projectStore.assetPath(projectId, asset.path) ?: return@runCatching null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            var sample = 1
            while (options.outWidth / sample > 256 || options.outHeight / sample > 256) sample *= 2
            BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap.asImageBitmap(),
            contentDescription = asset.name,
            modifier = modifier.padding(6.dp),
            contentScale = ContentScale.Fit
        )
    } else {
        Icon(Icons.Default.Image, null, Modifier.size(28.dp), tint = UgseColors.TextFaint)
    }
}

@Composable
private fun AssetPreviewDialog(asset: AssetRef, projectId: String, onDismiss: () -> Unit) {
    val app = UgseApplication.instance
    val context = LocalContext.current
    val audio = remember { com.ugse.studio.engine.android.UgseAudioEngine(context) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { audio.release() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(asset.name, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                if (asset.type in setOf(AssetType.Sprite, AssetType.Texture, AssetType.SpriteSheet)) {
                    Box(
                        Modifier.fillMaxWidth().height(220.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AssetThumbnail(projectId, asset, Modifier.fillMaxSize())
                    }
                }
                Spacer(Modifier.height(10.dp))
                com.ugse.studio.ui.InfoRow("Type", asset.type)
                com.ugse.studio.ui.InfoRow("Size", formatBytes(asset.sizeBytes))
                com.ugse.studio.ui.InfoRow("Path", asset.path)
                if (asset.type in setOf(AssetType.Sound, AssetType.Music)) {
                    Spacer(Modifier.height(10.dp))
                    SecondaryButton("Play preview", icon = Icons.Default.Audiotrack) {
                        val file = app.projectStore.assetPath(projectId, asset.path)
                        if (file != null) audio.preview(file)
                    }
                }
                asset.meta.forEach { (key, value) ->
                    com.ugse.studio.ui.InfoRow(key, value)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        containerColor = MaterialTheme.colorScheme.surface
    )
}
