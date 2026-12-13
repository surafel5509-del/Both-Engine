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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ugse.studio.UgseApplication
import com.ugse.studio.data.ProjectEntity
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.GradientBanner
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.Routes
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.ScreenHeader
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatRelativeTime


/**
 * Landing dashboard: recent projects, quick launch of the six samples, engine
 * status and the shortcuts that matter most (new project, build, store).
 */
@Composable
fun DashboardScreen(
    editor: EditorViewModel,
    /** (projectId, ProjectKind) - the host opens the matching editor. */
    onOpenProject: (String, String) -> Unit,
    onNavigate: (String) -> Unit
) {
    val app = UgseApplication.instance
    val projectsFlow = remember { app.database.projectDao().observeAll() }
    val projects by projectsFlow.collectAsState(initial = emptyList())
    val state by editor.state.collectAsState()
    var creating by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item {
            ScreenHeader(
                title = "Studio",
                subtitle = "Ultimate Game Studio Engine · ${projects.size} project(s)"
            ) {
                Badge("v${com.ugse.studio.BuildConfig.VERSION_NAME}", MaterialTheme.colorScheme.primary)
            }
        }

        item {
            GradientBanner(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                Column(Modifier.padding(20.dp)) {
                    Text("Build a game today", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Six playable samples ship with the studio. Open one, change it, press play.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("New project", icon = Icons.Default.Add) { creating = true }
                        SecondaryButton("Samples", icon = Icons.Default.PlayArrow) {
                            onNavigate(Routes.TEMPLATES)
                        }
                    }
                }
            }
        }

        item {
            SectionTitle("Quick actions", Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickAction("Projects", Icons.Default.Folder, Modifier.weight(1f)) {
                    onNavigate(Routes.PROJECTS)
                }
                QuickAction("Assets", Icons.Default.Build, Modifier.weight(1f)) {
                    onNavigate(Routes.ASSETS)
                }
                QuickAction("Build", Icons.Default.ArrowForward, Modifier.weight(1f)) {
                    onNavigate(Routes.BUILD)
                }
            }
        }

        if (state.project != null) {
            item {
                val project = state.project!!
                SectionTitle("Continue where you left off", Modifier.padding(horizontal = 20.dp))
                Panel(
                    Modifier.padding(horizontal = 20.dp).fillMaxWidth(),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(project.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${project.scenes.size} scenes · ${project.assets.size} assets · " +
                                    project.kind,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        SecondaryButton("Open") {
                            onNavigate(
                                if (project.kind == com.ugse.studio.model.ProjectKind.THREE_D)
                                    Routes.EDITOR_3D else Routes.EDITOR_2D
                            )
                        }
                    }
                }
            }
        }

        item {
            SectionTitle("Recent projects", Modifier.padding(horizontal = 20.dp)) {
                if (projects.isNotEmpty()) {
                    Text(
                        "See all",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable { onNavigate(Routes.PROJECTS) }
                    )
                }
            }
        }

        if (projects.isEmpty()) {
            item {
                Box(Modifier.fillMaxWidth().height(220.dp)) {
                    EmptyState(
                        title = "No projects yet",
                        message = "Create a blank project or start from one of the samples.",
                        icon = Icons.Default.Folder
                    ) {
                        PrimaryButton("Browse samples") { onNavigate(Routes.TEMPLATES) }
                    }
                }
            }
        } else {
            items(projects.take(4)) { project ->
                ProjectRow(project) { onOpenProject(project.id, project.kind) }
            }
        }

        item {
            SectionTitle("Samples", Modifier.padding(horizontal = 20.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(com.ugse.studio.editor.Templates.samples) { template ->
                    SampleCard(template) {
                        val project = editor.createProject(template.name, template.kind, template.id)
                        onOpenProject(project.id, project.kind)
                    }
                }
            }
        }

        item {
            SectionTitle("Engine", Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp))
            Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
                EngineStatusRows()
            }
        }
    }

    if (creating) {
        val starters = com.ugse.studio.editor.Templates.starters
        CreateProjectSheet(
            starters = starters,
            onDismiss = { creating = false },
            onCreate = { name, templateId, kind ->
                creating = false
                val project = editor.createProject(name, kind, templateId)
                onOpenProject(project.id, project.kind)
            }
        )
    }
}

@Composable
private fun CreateProjectSheet(
    starters: List<com.ugse.studio.editor.Templates.TemplateInfo>,
    onDismiss: () -> Unit,
    onCreate: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(starters.firstOrNull()?.id ?: "empty-2d") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New project") },
        text = {
            Column {
                com.ugse.studio.ui.StudioTextField(
                    value = name, onValueChange = { name = it }, label = "Project name"
                )
                Spacer(Modifier.height(12.dp))
                starters.forEach { template ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected == template.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                                else Color.Transparent
                            )
                            .clickable { selected = template.id }
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(template.emoji, fontSize = 18.sp)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(template.name, style = MaterialTheme.typography.titleSmall)
                            Text(template.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = {
                    val template = starters.first { it.id == selected }
                    onCreate(name.ifBlank { template.name }, template.id, template.kind)
                }
            ) { Text("Create") }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        containerColor = MaterialTheme.colorScheme.surface
    )
}

@Composable
private fun EngineStatusRows() {
    val app = UgseApplication.instance
    var sizeBytes by remember { mutableStateOf<Long?>(null) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        sizeBytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.projectStore.totalSizeBytes()
        }
    }
    val storage = sizeBytes?.let { com.ugse.studio.ui.formatBytes(it) } ?: "measuring…"
    InfoLine("Renderer", "OpenGL ES 3.0 · PBR + shadow map")
    InfoLine("Physics", "2D fixed-step (60 Hz) · 3D kinematic + dynamic")
    InfoLine("Scripting", "UGSE Script runtime + visual graphs")
    InfoLine("Project storage", storage)
    InfoLine("Network", "None — the studio never uploads anything")
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(120.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun QuickAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
                        modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable { onClick() }
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun ProjectRow(project: ProjectEntity, onOpen: () -> Unit) {
    Panel(
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp).fillMaxWidth(),
        onClick = onOpen
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(
                    if (project.kind == com.ugse.studio.model.ProjectKind.THREE_D)
                        UgseColors.Model3D.copy(alpha = 0.2f) else UgseColors.Sprite2D.copy(alpha = 0.2f)
                ),
                contentAlignment = Alignment.Center
            ) {
                Text(if (project.kind == com.ugse.studio.model.ProjectKind.THREE_D) "3D" else "2D",
                    fontWeight = FontWeight.Bold,
                    color = if (project.kind == com.ugse.studio.model.ProjectKind.THREE_D)
                        UgseColors.Model3D else UgseColors.Sprite2D)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleSmall)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Schedule, null, Modifier.size(11.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "${formatRelativeTime(project.modifiedAt)} · ${project.sceneCount} scenes · " +
                            "${project.assetCount} assets",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            if (project.favorite) {
                Badge("★", UgseColors.Warning)
            }
        }
    }
}

@Composable
private fun SampleCard(template: com.ugse.studio.editor.Templates.TemplateInfo, onCreate: () -> Unit) {
    Column(
        Modifier
            .width(190.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(template.accent).copy(alpha = 0.35f), MaterialTheme.colorScheme.surface)
                )
            )
            .clickable { onCreate() }
            .padding(14.dp)
    ) {
        Text(template.emoji, fontSize = 24.sp)
        Spacer(Modifier.height(8.dp))
        Text(template.name.removePrefix("Sample: "), style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            template.description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.PlayArrow, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(4.dp))
            Text("Play it", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary)
        }
    }
}
