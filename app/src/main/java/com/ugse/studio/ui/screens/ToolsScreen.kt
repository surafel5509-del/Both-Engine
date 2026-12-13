package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.UgseApplication
import com.ugse.studio.engine.World
import com.ugse.studio.script.Builtins
import com.ugse.studio.script.ScriptRuntime
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.UgseColors

/**
 * Developer tools: a REPL that runs UGSE Script expressions against the loaded
 * project's active scene, plus the builtin reference. The REPL uses the same
 * interpreter and budget as the game, so the result is production behaviour.
 */
@Composable
fun ToolsScreen(onBack: () -> Unit) {
    val app = UgseApplication.instance
    val project = app.projectStore.listProjectIds()
        .firstNotNullOfOrNull { runCatching { app.projectStore.load(it) }.getOrNull() }
    val history = remember { mutableStateListOf<Pair<String, String>>() }
    var input by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("repl") }


    // A real world + runtime so the REPL can query and mutate live objects.
    val liveWorld: World? = remember(project?.id) {
        project?.let { World(it, it.startScene?.id ?: "", World.Mode.EditorPreview) }
    }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Developer tools", style = MaterialTheme.typography.titleMedium)
                Text(
                    project?.let { "${it.name} · scene '${liveWorld?.scene?.name}'" } ?: "No project",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Badge("UGSE SCRIPT", UgseColors.Accent)
        }

        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("REPL", selected = tab == "repl") { tab = "repl" }
            Chip("Builtin reference", selected = tab == "ref") { tab = "ref" }
            Chip("Save format", selected = tab == "format") { tab = "format" }
        }

        if (tab == "repl") {
            // `liveWorld` is nullable at the declaration site only; after this
            // guard the REPL always has a concrete world to run against.
            if (liveWorld == null) {
                Text("Open a project first: the REPL runs against your active scene.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(20.dp))
                return@Column
            }
            val activeWorld: World = liveWorld
            val host = remember(activeWorld) {
                object : com.ugse.studio.script.ScriptHost {
                    override val world: World = activeWorld
                    override fun selfObject() = world.objects.firstOrNull()
                    override fun log(level: String, message: String) {
                        history.add("log[$level]" to message)
                    }
                    override fun resolveAsset(name: String): String? =
                        world.projectSnapshot.assets.firstOrNull { it.name == name }?.id
                    override fun playSound(assetId: String, volume: Float, loop: Boolean) {
                        history.add("audio" to "play $assetId")
                    }
                    override fun stopAudio(assetId: String?) {}
                    override fun loadScene(nameOrId: String) { history.add("scene" to nameOrId) }
                    override fun restartScene() {}
                    override fun requestText(objectName: String, text: String) {
                        history.add("text" to "$objectName = $text")
                    }
                    override fun haptic(millis: Int) {}
                    override fun quitToMenu() {}
                    override fun setScreenShake(strength: Float, duration: Float) {}
                }
            }
            val scripts = remember(liveWorld) { ScriptRuntime(liveWorld, host) }

            Column(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .background(Color(0xFF0B0C10))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        "Connected to '${liveWorld.scene.name}' (${liveWorld.objects.size} objects). " +
                            "Try: self.name, find(\"Player\"), self.position[0]",
                        color = UgseColors.TextFaint, fontSize = 10.sp, fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.height(6.dp))
                    history.forEach { (prompt, result) ->
                        Text("> $prompt", color = UgseColors.Accent, fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace)
                        Text(result, color = UgseColors.Text, fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(4.dp))
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.weight(1f).background(Color(0xFF0B0C10))
                            .padding(horizontal = 10.dp, vertical = 10.dp)
                    ) {
                        BasicTextField(
                            value = input,
                            onValueChange = { input = it },
                            textStyle = TextStyle(
                                fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                                color = UgseColors.Text
                            ),
                            cursorBrush = SolidColor(UgseColors.Accent),
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (input.isEmpty()) {
                            Text("print(self.name)", color = UgseColors.TextFaint, fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace)
                        }
                    }
                    IconButton(
                        onClick = {
                            val expression = input.trim()
                            if (expression.isEmpty()) return@IconButton
                            val result = scripts.evalExpression(expression)
                            if (result != null) history.add("$expression" to result.asString())
                            input = ""
                        }
                    ) { Icon(Icons.AutoMirrored.Filled.Send, "Run", tint = MaterialTheme.colorScheme.primary) }
                }
            }
        } else if (tab == "ref") {
            LazyColumn(Modifier.fillMaxSize().padding(12.dp)) {
                items(Builtins.reference) { (signature, description, example) ->
                    Panel(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        Text(signature, style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace, color = UgseColors.Accent)
                        Text(description, style = MaterialTheme.typography.bodySmall)
                        Text("e.g. $example", style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace, color = UgseColors.TextFaint)
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                SectionTitle("Project bundle format")
                Panel(Modifier.fillMaxWidth()) {
                    Text(
                        """
                        <project id>/
                          project.json        scene graph, components, scripts, graphs
                          history/            timestamped snapshots (max 25)
                          assets/             imported binary files, content-addressed by id
                          thumbnail.png       dashboard preview

                        project.json is a versioned UTF-8 JSON document. Unknown fields and
                        unknown components are preserved verbatim, so a project written by a
                        newer studio version still opens here without losing data.

                        Export produces a .ugsproj zip of exactly this tree. Import
                        rejects absolute paths, '..' traversal and archives larger
                        than 256 MB.
                        """.trimIndent(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 17.sp
                    )
                }
                if (project != null) {
                    SectionTitle("Current project")
                    Panel(Modifier.fillMaxWidth()) {
                        Text(
                            "id=${project.id}\nname=${project.name}\nkind=${project.kind}\n" +
                                "scenes=${project.scenes.size} assets=${project.assets.size} " +
                                "scripts=${project.scripts.size} graphs=${project.graphs.size}\n" +
                                "formatVersion=${project.formatVersion}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}
