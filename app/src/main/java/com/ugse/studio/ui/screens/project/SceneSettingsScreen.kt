package com.ugse.studio.ui.screens.project

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.model.Vec2
import com.ugse.studio.model.Vec3
import com.ugse.studio.ui.ColorRow
import com.ugse.studio.ui.InfoRow
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.SliderRow
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.StudioTextField
import com.ugse.studio.ui.ToggleRow
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import com.ugse.studio.ui.screens.editor.DropdownField

/**
 * Project + scene settings that actually affect the runtime: gravity, ambient
 * light, render scale, audio mixer levels, orientation and identity (package
 * name, versions) used by the export pipeline.
 */
@Composable
fun SceneSettingsScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val state by editor.state.collectAsState()
    val project = state.project
    var status by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Project & scene settings", style = MaterialTheme.typography.titleMedium)
                Text(project?.name ?: "No project", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (project == null) return@Column
        StatusBar(status)

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
            SectionTitle("Identity (used by exports)")
            Panel(Modifier.fillMaxWidth()) {
                StudioTextField(
                    project.name,
                    { name -> editor.mutate { it.copy(name = name) } },
                    "Project name"
                )
                Spacer(Modifier.height(8.dp))
                StudioTextField(
                    project.settings.packageName,
                    { value -> editor.updateSettings { it.copy(packageName = value.trim()) } },
                    "Package name"
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioTextField(
                        project.settings.versionName,
                        { value -> editor.updateSettings { it.copy(versionName = value.trim()) } },
                        "Version name",
                        modifier = Modifier.weight(1f)
                    )
                    com.ugse.studio.ui.NumberField(
                        "Version code",
                        project.settings.versionCode.toFloat(),
                        { value -> editor.updateSettings { it.copy(versionCode = value.toInt()) } },
                        allowNegative = false
                    )
                }
                val valid = project.settings.packageName.matches(Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$"))
                Text(
                    if (valid) "Valid Android package name"
                    else "Package must be lowercase, dot separated (e.g. com.studio.mygame)",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (valid) UgseColors.Success else UgseColors.Warning
                )
                Spacer(Modifier.height(6.dp))
                DropdownField(
                    "Orientation",
                    project.settings.orientation.replaceFirstChar { it.uppercase() },
                    listOf("landscape" to "Landscape", "portrait" to "Portrait", "sensor" to "Sensor")
                ) { value -> editor.updateSettings { it.copy(orientation = value) } }
                InfoRow("Scenes", "${project.scenes.size}")
                InfoRow("Assets", "${project.assets.size}")
                InfoRow("Scripts / graphs", "${project.scripts.size} / ${project.graphs.size}")
                InfoRow("Animation clips", "${project.clips.size}")
                InfoRow("Materials", "${project.materials.size}")
            }

            SectionTitle("Rendering")
            Panel(Modifier.fillMaxWidth()) {
                SliderRow(
                    "Render scale", project.settings.renderScale,
                    { value -> editor.updateSettings("renderScale") { it.copy(renderScale = value) } },
                    valueRange = 0.5f..1f, display = { "${(it * 100).toInt()}%" }
                )
                SliderRow(
                    "Target FPS", project.settings.targetFps.toFloat(),
                    { value -> editor.updateSettings { it.copy(targetFps = value.toInt()) } },
                    valueRange = 30f..120f, steps = 8, display = { "${it.toInt()}" }
                )
                DropdownField(
                    "Shadow quality",
                    project.settings.shadowQuality.replaceFirstChar { it.uppercase() },
                    listOf("off" to "Off", "low" to "Low", "medium" to "Medium", "high" to "High")
                ) { value -> editor.updateSettings { it.copy(shadowQuality = value) } }
                ToggleRow("V-sync", project.settings.vsync,
                    { value -> editor.updateSettings { it.copy(vsync = value) } })
                ToggleRow("Debug draw (colliders in play mode)", project.settings.debugDraw,
                    { value -> editor.updateSettings { it.copy(debugDraw = value) } })
                ColorRow("Splash / clear colour", project.settings.splashColor,
                    { value -> editor.updateSettings("splash") { it.copy(splashColor = value) } })
            }

            SectionTitle("Physics (project defaults)")
            Panel(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gravity 2D", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(110.dp))
                    com.ugse.studio.ui.NumberField("X", project.settings.gravity2d.x,
                        { value -> editor.updateSettings("g2x") {
                            it.copy(gravity2d = Vec2(value, it.gravity2d.y))
                        } })
                    com.ugse.studio.ui.NumberField("Y", project.settings.gravity2d.y,
                        { value -> editor.updateSettings("g2y") {
                            it.copy(gravity2d = Vec2(it.gravity2d.x, value))
                        } })
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Gravity 3D", style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.width(110.dp))
                    com.ugse.studio.ui.NumberField("X", project.settings.gravity3d.x,
                        { value -> editor.updateSettings("g3x") {
                            it.copy(gravity3d = Vec3(value, it.gravity3d.y, it.gravity3d.z))
                        } })
                    com.ugse.studio.ui.NumberField("Y", project.settings.gravity3d.y,
                        { value -> editor.updateSettings("g3y") {
                            it.copy(gravity3d = Vec3(it.gravity3d.x, value, it.gravity3d.z))
                        } })
                    com.ugse.studio.ui.NumberField("Z", project.settings.gravity3d.z,
                        { value -> editor.updateSettings("g3z") {
                            it.copy(gravity3d = Vec3(it.gravity3d.x, it.gravity3d.y, value))
                        } })
                }
                Text(
                    "2D is y-down (positive gravity pulls down the screen). " +
                        "3D uses a standard y-up world with the ground at y=0.",
                    style = MaterialTheme.typography.bodySmall
                )
            }

            SectionTitle("Audio mixer")
            Panel(Modifier.fillMaxWidth()) {
                SliderRow("Master", project.settings.audioMasterVolume,
                    { value -> editor.updateSettings("master") { it.copy(audioMasterVolume = value) } })
                SliderRow("Music", project.settings.audioMusicVolume,
                    { value -> editor.updateSettings("music") { it.copy(audioMusicVolume = value) } })
                SliderRow("SFX", project.settings.audioSfxVolume,
                    { value -> editor.updateSettings("sfx") { it.copy(audioSfxVolume = value) } })
            }

            val scene = state.activeScene
            if (scene != null) {
                SectionTitle("Scene '${scene.name}'")
                Panel(Modifier.fillMaxWidth()) {
                    StudioTextField(scene.name, { name -> editor.renameScene(scene.id, name) }, "Scene name")
                    Spacer(Modifier.height(8.dp))
                    DropdownField("Dimension", scene.dimension.uppercase(),
                        listOf("2d" to "2D", "3d" to "3D")) { value ->
                        editor.updateSceneSettings(scene.id) { it.copy(dimension = value) }
                    }
                    SliderRow("Ambient intensity", scene.ambientIntensity,
                        { value -> editor.updateSceneSettings(scene.id, "amb") {
                            it.copy(ambientIntensity = value)
                        } })
                    ColorRow("Ambient colour", scene.ambientColor,
                        { value -> editor.updateSceneSettings(scene.id, "ambc") {
                            it.copy(ambientColor = value)
                        } })
                    ToggleRow("Post-processing: bloom", scene.postProcessing.bloom,
                        { value -> editor.updateSceneSettings(scene.id) {
                            it.copy(postProcessing = it.postProcessing.copy(bloom = value))
                        } })
                    SliderRow("Bloom intensity", scene.postProcessing.bloomIntensity,
                        { value -> editor.updateSceneSettings(scene.id, "bloom") {
                            it.copy(postProcessing = it.postProcessing.copy(bloomIntensity = value))
                        } })
                    ToggleRow("Post-processing: vignette", scene.postProcessing.vignette,
                        { value -> editor.updateSceneSettings(scene.id) {
                            it.copy(postProcessing = it.postProcessing.copy(vignette = value))
                        } })
                    SliderRow("Vignette intensity", scene.postProcessing.vignetteIntensity,
                        { value -> editor.updateSceneSettings(scene.id, "vig") {
                            it.copy(postProcessing = it.postProcessing.copy(vignetteIntensity = value))
                        } })
                    ToggleRow("Post-processing: colour grading", scene.postProcessing.colorGrading,
                        { value -> editor.updateSceneSettings(scene.id) {
                            it.copy(postProcessing = it.postProcessing.copy(colorGrading = value))
                        } })
                    SliderRow("Exposure", scene.postProcessing.exposure,
                        { value -> editor.updateSceneSettings(scene.id, "exp") {
                            it.copy(postProcessing = it.postProcessing.copy(exposure = value))
                        } }, valueRange = 0.2f..2f)
                    ToggleRow("Fog", scene.postProcessing.fog,
                        { value -> editor.updateSceneSettings(scene.id) {
                            it.copy(postProcessing = it.postProcessing.copy(fog = value))
                        } })
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Scene gravity Y", modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium)
                        com.ugse.studio.ui.NumberField(
                            "Y",
                            scene.gravity2d?.y ?: project.settings.gravity2d.y,
                            { value -> editor.updateSceneSettings(scene.id, "sg") {
                                it.copy(gravity2d = Vec2(it.gravity2d?.x ?: 0f, value))
                            } }
                        )
                    }
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Scene objects", style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f))
                        Text("${scene.objects.count { it.active }} active / ${scene.objects.size}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Spacer(Modifier.height(30.dp))
        }
    }
}
