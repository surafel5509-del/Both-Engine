package com.ugse.studio.ui.screens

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.data.ProjectEntity
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.ProjectKind
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.ConfirmDialog
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.ScreenHeader
import com.ugse.studio.ui.SearchField
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import com.ugse.studio.ui.formatRelativeTime
import com.ugse.studio.ui.rememberDocumentExport
import com.ugse.studio.ui.rememberDocumentImport
import com.ugse.studio.ui.SafFiles
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/**
 * Project manager: search, filter, rename, duplicate, favourite, export,
 * import and delete — every row action is wired to the real store.
 */
@Composable
fun ProjectBrowserScreen(
    editor: EditorViewModel,
    onOpen2D: (String) -> Unit,
    onOpen3D: (String) -> Unit,
    onBrowseTemplates: () -> Unit
) {
    val app = UgseApplication.instance
    val scope = rememberCoroutineScope()
    val projects by remember { app.database.projectDao().observeAll() }
        .collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("all") }
    var renameTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var exportTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberDocumentExport(
        defaultName = (exportTarget?.name ?: "project").let { "$it.ugsproj" },
        mimeType = "application/zip",
        write = { out ->
            val id = exportTarget?.id ?: error("No project selected")
            app.projectStore.snapshot(id, "manual-export")
            app.projectStore.exportZip(id, out)
        },
        onResult = { ok, error ->
            status = if (ok) "Project exported" else "Export failed: $error"
            exportTarget = null
        }
    )

    val importLauncher = rememberDocumentImport(
        mimeTypes = arrayOf("application/zip", "application/json", "application/octet-stream"),
        onPicked = { picked ->
            when (picked.file.name.substringAfterLast('.', "").lowercase()) {
                "json" -> editor.importProjectJson(picked.file)
                else -> editor.importProjectZip(picked.file)
            }
            status = "Importing ${picked.displayName}…"
        },
        onError = { status = it }
    )

    val visible = projects.filter { p ->
        val matchesQuery = query.isBlank() || p.name.contains(query, ignoreCase = true)
        val matchesFilter = when (filter) {
            "2d" -> p.kind == ProjectKind.TWO_D
            "3d" -> p.kind == ProjectKind.THREE_D
            "fav" -> p.favorite
            else -> true
        }
        matchesQuery && matchesFilter
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Projects", "${projects.size} on this device") {
            PrimaryButton("New", icon = Icons.Default.Add) { onBrowseTemplates() }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(Modifier.weight(1f)) {
                SearchField(query, { query = it }, "Search projects")
            }
            SecondaryButton("Import", icon = Icons.Default.Upload) {
                importLauncher()
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("all" to "All", "2d" to "2D", "3d" to "3D", "fav" to "Favourites").forEach { (key, label) ->
                Chip(label, selected = filter == key) { filter = key }
            }
        }
        Spacer(Modifier.height(6.dp))
        StatusBar(status)
        if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize()) {
                EmptyState(
                    "No matching projects",
                    if (projects.isEmpty()) "Create your first project or try one of the samples."
                    else "Nothing matches this search or filter.",
                    Icons.Default.Folder
                ) { PrimaryButton("Browse templates") { onBrowseTemplates() } }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visible, key = { it.id }) { project ->
                    ProjectCard(
                        project = project,
                        onOpen = {
                            // Mixed projects have both editors; the 3D one is the
                            // richer view and can be switched from the bottom bar.
                            if (ProjectKind.is3D(project.kind)) onOpen3D(project.id) else onOpen2D(project.id)
                        },
                        onFavourite = {
                            scope.launch {
                                app.database.projectDao().setFavorite(project.id, !project.favorite)
                            }
                        },
                        onRename = { renameTarget = project },
                        onDuplicate = {
                            editor.duplicateProject(project.id, "${project.name} copy")
                            status = "Duplicating…"
                        },
                        onExport = {
                            exportTarget = project
                            exportLauncher()
                        },
                        onDelete = { deleteTarget = project }
                    )
                }
            }
        }
    }

    renameTarget?.let { target ->
        TextInputDialog(
            title = "Rename project",
            initial = target.name,
            onDismiss = { renameTarget = null },
            onConfirm = { newName ->
                scope.launch {
                    runCatching {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            val project = app.projectStore.load(target.id)
                            val renamed = project.copy(name = newName, modified = System.currentTimeMillis())
                            app.projectStore.save(renamed)
                            app.database.projectDao().upsert(
                                target.copy(name = newName, modifiedAt = renamed.modified)
                            )
                        }
                    }
                    status = "Renamed to '$newName'"
                }
                renameTarget = null
            }
        )
    }

    deleteTarget?.let { target ->
        ConfirmDialog(
            title = "Delete '${target.name}'?",
            message = "The project folder and its assets are removed from this device. " +
                "Export a copy first if you want to keep it.",
            confirmText = "Delete",
            destructive = true,
            onDismiss = { deleteTarget = null },
            onConfirm = {
                editor.deleteProject(target.id)
                deleteTarget = null
                status = "Project deleted"
            }
        )
    }
}

@Composable
private fun ProjectCard(
    project: ProjectEntity,
    onOpen: () -> Unit,
    onFavourite: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    var menuOpen by remember { mutableStateOf(false) }
    val is3D = project.kind == ProjectKind.THREE_D
    Panel(Modifier.fillMaxWidth(), onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(
                    if (is3D) UgseColors.Model3D.copy(alpha = 0.18f) else UgseColors.Sprite2D.copy(alpha = 0.18f)
                ),
                contentAlignment = Alignment.Center
            ) {
                Text(if (is3D) "3D" else "2D", fontWeight = FontWeight.Bold, fontSize = 15.sp,
                    color = if (is3D) UgseColors.Model3D else UgseColors.Sprite2D)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    "${formatRelativeTime(project.modifiedAt)} · ${project.sceneCount} scenes · " +
                        "${project.assetCount} assets",
                    style = MaterialTheme.typography.bodySmall
                )
                if (project.totalBytes > 0) {
                    Text(formatBytes(project.totalBytes), style = MaterialTheme.typography.bodySmall,
                        color = UgseColors.TextFaint)
                }
            }
            IconButton(onClick = onFavourite) {
                Icon(
                    if (project.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                    contentDescription = "Favourite",
                    tint = if (project.favorite) UgseColors.Warning else UgseColors.TextFaint,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, "More", Modifier.size(18.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuOpen = false; onDuplicate() })
                    DropdownMenuItem(
                        text = { Text("Export .ugsproj") },
                        leadingIcon = { Icon(Icons.Default.Download, null, Modifier.size(16.dp)) },
                        onClick = { menuOpen = false; onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(Icons.Default.Delete, null, Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = { menuOpen = false; onDelete() }
                    )
                }
            }
        }
    }
}
