package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.data.PreferencesRepository
import com.ugse.studio.data.StudioPreferences
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.ConfirmDialog
import com.ugse.studio.ui.DividerLine
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.ScreenHeader
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.SliderRow
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.ToggleRow
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(
    prefs: PreferencesRepository,
    onOpenTools: () -> Unit,
    onOpenTemplates: () -> Unit
) {
    val app = UgseApplication.instance
    val scope = rememberCoroutineScope()
    val loaded by prefs.preferences.collectAsState(initial = null)
    val settings: StudioPreferences = loaded ?: StudioPreferences()
    var status by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    var storageBytes by remember { mutableStateOf<Long?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        storageBytes = withContext(Dispatchers.IO) { app.projectStore.totalSizeBytes() }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Settings", "Studio preferences (saved with DataStore)")
        StatusBar(status)

        SectionTitle("Editing", Modifier.padding(horizontal = 20.dp))
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            SliderRow(
                "Autosave interval",
                settings.autosaveSeconds.toFloat(),
                { value -> scope.launch { prefs.setAutosaveSeconds(value.toInt()) } },
                valueRange = 5f..120f,
                steps = 22,
                display = { "${it.toInt()} s" }
            )
            SliderRow(
                "Undo depth",
                settings.undoLimit.toFloat(),
                { value -> scope.launch { prefs.setUndoLimit(value.toInt()) } },
                valueRange = 10f..200f,
                steps = 18,
                display = { "${it.toInt()} steps" }
            )
            SliderRow(
                "Grid size (2D)",
                settings.gridSize2d,
                { value -> scope.launch { prefs.setGridSize(value) } },
                valueRange = 8f..128f,
                display = { "${it.toInt()} px" }
            )
            SliderRow(
                "Code font size",
                settings.codeFontSize.toFloat(),
                { value -> scope.launch { prefs.setCodeFontSize(value.toInt()) } },
                valueRange = 10f..22f,
                steps = 11,
                display = { "${it.toInt()} sp" }
            )
            ToggleRow("Snap to grid", settings.snapEnabled,
                { scope.launch { prefs.setSnapEnabled(it) } })
            ToggleRow("Show FPS & stats", settings.showFps,
                { scope.launch { prefs.setShowFps(it) } })
            ToggleRow("Show 3D grid", settings.showGrid3d,
                { scope.launch { prefs.setShowGrid3d(it) } })
            ToggleRow("Confirm before deleting", settings.confirmDeletes,
                { scope.launch { prefs.setConfirmDeletes(it) } })
        }

        SectionTitle("Render quality", Modifier.padding(horizontal = 20.dp))
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("low" to "Low", "medium" to "Medium", "high" to "High").forEach { (key, label) ->
                    Chip(label, selected = settings.editorQuality == key) {
                        scope.launch { prefs.setEditorQuality(key) }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Low: no shadows or skybox · Medium: shadows, no post-processing · " +
                    "High: shadows, skybox, particles at full rate.",
                style = MaterialTheme.typography.bodySmall
            )
        }

        SectionTitle("Workspace", Modifier.padding(horizontal = 20.dp))
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth(), padding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            SettingsLink("Template & sample gallery", Icons.Default.GridView, onOpenTemplates)
            DividerLine()
            SettingsLink("Developer tools (script REPL, diagnostics)", Icons.Default.Build, onOpenTools)
            DividerLine()
            SettingsLink("Project storage: ${storageBytes?.let { formatBytes(it) } ?: "measuring…"}",
                Icons.Default.Memory, {
                    scope.launch {
                        storageBytes = withContext(Dispatchers.IO) {
                            app.projectStore.totalSizeBytes()
                        }
                        status = "Storage size refreshed"
                    }
                })
            DividerLine()
            SettingsLink("Clear import cache", Icons.Default.DeleteSweep, {
                scope.launch {
                    val freed = withContext(Dispatchers.IO) {
                        val dir = java.io.File(app.cacheDir, "imports")
                        val size = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                        dir.deleteRecursively()
                        size
                    }
                    status = "Cleared ${formatBytes(freed)} of temporary imports"
                }
            })
            DividerLine()
            SettingsLink("Reset all preferences", Icons.Default.Lock, { confirmReset = true },
                tint = MaterialTheme.colorScheme.error)
        }

        SectionTitle("Privacy", Modifier.padding(horizontal = 20.dp))
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            Row {
                Icon(Icons.Default.Lock, null, Modifier.size(16.dp), tint = UgseColors.Success)
                Spacer(Modifier.width(8.dp))
                Text(
                    "The studio has no accounts, analytics or telemetry. Every project is " +
                        "stored in app-private storage; files only move when you pick or export them. " +
                        "The only optional network call is a build-server request, and it uses " +
                        "the URL you enter yourself on the Build screen.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        SectionTitle("About", Modifier.padding(horizontal = 20.dp))
        Panel(Modifier.padding(horizontal = 20.dp).fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Info, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Ultimate Game Studio Engine ${com.ugse.studio.BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleSmall)
                    Text("2D & 3D engine · OpenGL ES 3.0 · UGSE Script runtime",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Renderer: batched sprite quads, PBR-ish mesh shading, shadow map, " +
                    "sky gradient, particle systems.\n" +
                    "Physics: fixed 60 Hz step, box/circle 2D and box/sphere/capsule 3D, " +
                    "triggers, raycasts, characters.\n" +
                    "Scripting: UGSE Script (interpreter, sandboxed with an instruction budget) " +
                    "and visual graphs compiled to the same runtime.",
                style = MaterialTheme.typography.bodySmall,
                lineHeight = 17.sp
            )
        }
        Spacer(Modifier.height(30.dp))
    }

    if (confirmReset) {
        ConfirmDialog(
            title = "Reset preferences?",
            message = "Editor settings return to defaults. Projects and assets are untouched.",
            confirmText = "Reset",
            destructive = true,
            onDismiss = { confirmReset = false },
            onConfirm = {
                scope.launch {
                    prefs.reset()
                    status = "Preferences reset"
                }
                confirmReset = false
            }
        )
    }
}

@Composable
private fun SettingsRow(title: String, subtitle: String, trailing: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        trailing()
    }
}

@Composable
private fun SettingsLink(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    tint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint)
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.bodyMedium, color = tint, modifier = Modifier.weight(1f))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
