package com.ugse.studio.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.script.ScriptAnalyzer
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.EmptyState
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.TextInputDialog
import com.ugse.studio.ui.UgseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Code editor for UGSE Script. Diagnostics come from the real parser, so the
 * error/warning list is what the runtime would report at play time.
 */
@Composable
fun ScriptEditorScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val state by editor.state.collectAsState()
    val project = state.project
    val scripts = project?.scripts ?: emptyList()
    val script = scripts.firstOrNull { it.id == state.selectedScriptId } ?: scripts.firstOrNull()
    var status by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<String?>(null) }
    var showTemplates by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text(script?.name ?: "Script editor", style = MaterialTheme.typography.titleMedium)
                Text(
                    "UGSE Script · ${script?.source?.lines()?.size ?: 0} lines",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(onClick = { showTemplates = true }) {
                Text("Σ", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = { creating = true }) { Icon(Icons.Default.Add, "New script") }
            if (script != null) {
                IconButton(onClick = { deleting = script.id }) {
                    Icon(Icons.Default.Delete, "Delete script", Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.error)
                }
            }
        }

        if (scripts.size > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                scripts.forEach { file ->
                    Chip(file.name, selected = file.id == script?.id) { editor.selectScript(file.id) }
                }
            }
        }
        StatusBar(status)

        if (script == null) {
            EmptyState("No scripts", "Create a UGSE Script to add behaviour, or make a visual graph.",
                Icons.Default.Add) {
                PrimaryButton("New script") { creating = true }
            }
            return@Column
        }
        // Non-null handle for this scope: a smart cast on `script` does not reach
        // into the lambdas below.
        val openScript = script

        CodeEditor(
            scriptId = openScript.id,
            source = openScript.source,
            onSourceChange = { editor.updateScriptSource(openScript.id, it) },
            modifier = Modifier.weight(1f)
        )

        DiagnosticsPanel(openScript.source)
    }

    if (creating) {
        TextInputDialog(
            title = "New script",
            initial = "Behaviour",
            onDismiss = { creating = false },
            onConfirm = { name ->
                editor.addScript(name)
                creating = false
                status = "Created '$name'"
            }
        )
    }
    // Re-checked outside the Column, so the dialog has a non-null script.
    script?.let { openScript ->
      if (showTemplates) {
        AlertDialog(
            onDismissRequest = { showTemplates = false },
            title = { Text("Script templates") },
            text = {
                Column {
                    TEMPLATES.forEach { template ->
                        Text(
                            template.first,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.fillMaxWidth()
                                .clickable {
                                    template.second(openScript.id).let { body ->
                                        editor.updateScriptSource(openScript.id, body)
                                        status = "Inserted '${template.first}'"
                                    }
                                    showTemplates = false
                                }
                                .padding(vertical = 9.dp)
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTemplates = false }) { Text("Close") } },
            containerColor = MaterialTheme.colorScheme.surface
        )
      }
    }
    deleting?.let { id ->
        val name = scripts.firstOrNull { it.id == id }?.name ?: "script"
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete '$name'?") },
            text = { Text("Objects using it keep working but the script is removed everywhere.") },
            confirmButton = {
                TextButton(onClick = { editor.deleteScript(id); deleting = null; status = "Script deleted" }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
            containerColor = MaterialTheme.colorScheme.surface
        )
    }
}

@Composable
private fun CodeEditor(
    scriptId: String,
    source: String,
    onSourceChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    // TextFieldValue keeps the caret stable across recompositions triggered by
    // the ViewModel's state flow (which is what would otherwise reset it).
    var field by remember(scriptId) { mutableStateOf(TextFieldValue(source)) }
    if (field.text != source && !source.startsWith(field.text)) {
        // External change (undo/redo/template) - adopt it.
        field = TextFieldValue(source, androidx.compose.ui.text.TextRange(source.length))
    }
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()

    Row(modifier.fillMaxSize().padding(8.dp)) {
        // Line numbers
        Column(
            Modifier.width(34.dp).verticalScroll(vertical).padding(top = 8.dp),
            horizontalAlignment = Alignment.End
        ) {
            field.text.lineSequence().forEachIndexed { index, _ ->
                Text(
                    "${index + 1}",
                    color = UgseColors.TextFaint,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 18.sp
                )
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF0B0C10))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
                .padding(8.dp)
        ) {
            BasicTextField(
                value = field,
                onValueChange = { value ->
                    field = value
                    onSourceChange(value.text)
                },
                textStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Color(0xFFD8DEE9)
                ),
                cursorBrush = SolidColor(UgseColors.Accent),
                modifier = Modifier.fillMaxSize().verticalScroll(vertical).horizontalScroll(horizontal)
            )
        }
    }
}

@Composable
private fun DiagnosticsPanel(source: String) {
    val program = remember(source) { ScriptAnalyzer.compile(source) }
    val lines = remember(source) {
        source.lines()
    }
    val warnings = program.diagnostics
    val functions = program.functions.map { it.name }
    Column(
        Modifier.fillMaxWidth().height(170.dp).background(MaterialTheme.colorScheme.surface)
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Diagnostics", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            val errors = warnings.count { it.severity == com.ugse.studio.script.DiagnosticSeverity.Error }
            if (warnings.isEmpty()) Badge("NO ISSUES", UgseColors.Success)
            else if (errors > 0) Badge("$errors ERROR(S)", UgseColors.Error)
            else Badge("${warnings.size} WARNING(S)", UgseColors.Warning)
            Spacer(Modifier.width(8.dp))
            Badge("${functions.size} fn", UgseColors.Accent)
            Spacer(Modifier.width(6.dp))
            Badge("${lines.size} ln", UgseColors.TextMuted)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
            if (warnings.isEmpty()) {
                Text(
                    "The parser, type linter and event handlers are all happy. " +
                        "Events found: " + program.functions.map { it.name }
                            .filter { it.startsWith("on") }.joinToString(", ").ifBlank { "none" },
                    style = MaterialTheme.typography.bodySmall
                )
            }
            warnings.forEach { diagnostic ->
                Text(
                    "line ${diagnostic.line}: ${diagnostic.message}",
                    color = if (diagnostic.severity == com.ugse.studio.script.DiagnosticSeverity.Error)
                        UgseColors.Error else UgseColors.Warning,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private val TEMPLATES: List<Pair<String, (String) -> String>> = listOf(
    "Movement + jump (2D)" to { id ->
        """
        // Reads the joystick/keys and moves the character controller.
        var speed = 320

        fun onUpdate(dt) {
            var direction = axis()
            var body = self.velocity
            self.velocity = [direction * speed, body[1], body[2]]
            if (keyPressed("jump") and grounded()) {
                self.velocity = [self.velocity[0], -520, 0]
            }
        }
        """.trimIndent()
    },
    "Spin object" to { _ ->
        """
        fun onUpdate(dt) {
            self.rotation = [self.rotation[0], self.rotation[1] + 90 * dt, self.rotation[2]]
        }
        """.trimIndent()
    },
    "Collect on trigger" to { _ ->
        """
        var collected = 0

        fun onCollision(other, tag) {
            if (tag == "Player") {
                collected = collected + 1
                setText("Hud", "Collected " + collected)
                playSound("pickup")
                destroy(self)
            }
        }
        """.trimIndent()
    },
    "Camera follow" to { _ ->
        """
        var target = "Player"
        var smoothing = 4

        fun onUpdate(dt) {
            var player = find(target)
            if (player != null) {
                self.x = lerp(self.x, player.x, smoothing * dt)
                self.y = lerp(self.y, player.y, smoothing * dt)
            }
        }
        """.trimIndent()
    },
    "Health + damage (3D)" to { _ ->
        """
        var health = 100

        fun onCollision(other, tag) {
            if (tag == "Enemy") {
                health = health - 10
                setText("Health", "HP " + health)
                if (health <= 0) {
                    setText("Health", "Game over")
                    loadScene("GameOver")
                }
            }
        }
        """.trimIndent()
    },
    "Spawner" to { _ ->
        """
        var interval = 1.5
        var timer = 0

        fun onUpdate(dt) {
            timer = timer + dt
            if (timer > interval) {
                timer = 0
                spawn("Enemy", random(-4, 4), 1, random(-4, 4))
            }
        }
        """.trimIndent()
    }
)
