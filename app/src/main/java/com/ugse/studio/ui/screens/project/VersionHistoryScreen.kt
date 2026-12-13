package com.ugse.studio.ui.screens.project

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.core.ProjectStore
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.ConfirmDialog
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Version history: every save writes a snapshot into the project's history
 * folder (capped at 25 versions). Restoring keeps the current state as a new
 * snapshot first, so a restore is itself undoable.
 */
@Composable
fun VersionHistoryScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val app = UgseApplication.instance
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state by editor.state.collectAsState()
    val project = state.project
    var versions by remember { mutableStateOf<List<ProjectStore.VersionInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var restoreTarget by remember { mutableStateOf<ProjectStore.VersionInfo?>(null) }

    fun refresh() {
        val id = project?.id ?: return
        scope.launch {
            loading = true
            versions = withContext(Dispatchers.IO) { app.projectStore.versions(id) }
            loading = false
        }
    }

    LaunchedEffect(project?.id) { refresh() }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Version history", style = MaterialTheme.typography.titleMedium)
                Text(project?.name ?: "No project", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = {
                editor.save()
                status = "Snapshot saved"
                refresh()
            }) { Text("Snapshot now", fontSize = 12.sp) }
        }
        StatusBar(status)

        when {
            project == null -> EmptyState("No project open", "Open a project to see its history.",
                Icons.Default.History)
            loading -> Column(Modifier.fillMaxSize(), Arrangement.Center) {
                Text("Loading snapshots…", style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(20.dp))
            }
            versions.isEmpty() -> EmptyState(
                "No snapshots yet",
                "Snapshots are written on every save. Create one now to start a history.",
                Icons.Default.History
            ) { PrimaryButton("Snapshot now") { editor.save(); refresh() } }
            else -> LazyColumn(
                Modifier.fillMaxSize().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(versions) { version ->
                    Panel(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(version.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "${version.label} · ${formatBytes(version.sizeBytes)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Badge(version.label.take(12).uppercase(),
                                if (version.label.contains("auto")) UgseColors.Accent else UgseColors.Sprite2D)
                            Spacer(Modifier.size(8.dp))
                            TextButton(onClick = { restoreTarget = version }) {
                                Icon(Icons.Default.Restore, null, Modifier.size(14.dp))
                                Spacer(Modifier.size(4.dp))
                                Text("Restore", fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    restoreTarget?.let { version ->
        ConfirmDialog(
            title = "Restore ${version.displayName}?",
            message = "Your current project is snapshotted first, so you can come back to it.",
            confirmText = "Restore",
            onDismiss = { restoreTarget = null },
            onConfirm = {
                project?.let { editor.restoreVersion(it.id, version) }
                restoreTarget = null
                status = "Restored ${version.displayName}"
                refresh()
            }
        )
    }
}
