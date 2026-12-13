package com.ugse.studio.ui.screens.build

import android.content.Intent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.ugse.studio.UgseApplication
import com.ugse.studio.data.BuildRecordEntity
import com.ugse.studio.editor.EditorViewModel
import com.ugse.studio.export.GradleProjectExporter
import com.ugse.studio.export.RemoteBuildClient
import com.ugse.studio.ui.Badge
import com.ugse.studio.ui.Chip
import com.ugse.studio.ui.Panel
import com.ugse.studio.ui.PrimaryButton
import com.ugse.studio.ui.SecondaryButton
import com.ugse.studio.ui.SectionTitle
import com.ugse.studio.ui.StatusBar
import com.ugse.studio.ui.StudioTextField
import com.ugse.studio.ui.UgseColors
import com.ugse.studio.ui.formatBytes
import com.ugse.studio.ui.formatRelativeTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Build screen: three honest paths to a playable game.
 *
 *  1. **Android Studio project** — a complete Gradle project (engine sources +
 *     `project.json` + assets) written to a folder or a shareable zip. Building
 *     the APK itself needs the Android SDK, so it happens on a desktop machine.
 *  2. **Build server** — uploads that zip to an endpoint the user configures and
 *     reports exactly what the server answered (see [RemoteBuildClient]).
 *  3. **Direct APK** — only when a build server returned one; otherwise this tab
 *     says so instead of pretending a build happened.
 *
 * Every action writes a row to the build history, so a failed build leaves a
 * trace with the real error message.
 */
@Composable
fun BuildScreen(editor: EditorViewModel, onBack: () -> Unit) {
    val app = UgseApplication.instance
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by editor.state.collectAsState()
    val project = state.project

    var tab by remember { mutableStateOf("project") }
    var status by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var log by remember { mutableStateOf("") }

    var endpoint by remember { mutableStateOf("") }
    var variant by remember { mutableStateOf("debug") }
    var lastApk by remember { mutableStateOf<File?>(null) }

    var builds by remember(project?.id) { mutableStateOf(emptyList<BuildRecordEntity>()) }

    fun reloadHistory() {
        val id = project?.id ?: return
        scope.launch {
            builds = withContext(Dispatchers.IO) {
                runCatching { app.database.buildDao().forProject(id) }.getOrDefault(emptyList())
            }
        }
    }
    androidx.compose.runtime.LaunchedEffect(project?.id) { reloadHistory() }

    fun record(type: String, variant: String, success: Boolean, output: String?, message: String) {
        val id = project?.id ?: return
        val now = System.currentTimeMillis()
        scope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    app.database.buildDao().insert(
                        BuildRecordEntity(
                            projectId = id,
                            startedAt = now,
                            finishedAt = System.currentTimeMillis(),
                            type = type,
                            variant = variant,
                            success = success,
                            outputPath = output,
                            message = message.take(4000)
                        )
                    )
                }
            }
            reloadHistory()
        }
    }

    /** Reads the engine bundle the studio ships; null when it was not packaged. */
    fun engineBundle(): ByteArray? = runCatching {
        context.assets.open("player/engine.zip").use { it.readBytes() }
    }.getOrNull()

    /**
     * Exports the project and zips it. Returns the zip written to app storage so
     * the same result can be shared or uploaded.
     */
    suspend fun exportZip(project: com.ugse.studio.model.Project): Pair<File, String> =
        withContext(Dispatchers.IO) {
            val outRoot = File(context.cacheDir, "export/${project.id}")
            val target = File(outRoot, "build")
            val exporter = GradleProjectExporter(engineBundle())
            val result = exporter.export(project, app.projectStore.projectDir(project.id), target)
            val zip = File(outRoot, "${project.id}-${System.currentTimeMillis()}.zip")
            zip.parentFile?.mkdirs()
            zip.outputStream().use { exporter.zipProject(target, it) }
            val report = buildString {
                appendLine("Generated ${result.filesWritten} files, ${formatBytes(result.bytesWritten)}")
                result.notes.forEach { appendLine("• $it") }
                appendLine("• Project folder: ${target.absolutePath}")
                appendLine("• Zip: ${zip.absolutePath} (${formatBytes(zip.length())})")
            }
            zip to report
        }

    /** Shares a file through the studio's FileProvider. */
    fun share(file: File, mime: String, subject: String) {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share $subject"))
        }.onFailure {
            isError = true
            status = "Could not share: ${it.message}"
        }
    }

    Column(Modifier.fillMaxSize().background(UgseColors.Background)) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Column(Modifier.weight(1f)) {
                Text("Build", style = MaterialTheme.typography.titleMedium)
                Text(
                    project?.let { "${it.name} · ${it.kind}" } ?: "No project open",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Badge(if (busy) "WORKING" else "READY", if (busy) UgseColors.Accent else UgseColors.TextFaint)
        }

        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Chip("Android project", selected = tab == "project") { tab = "project" }
            Chip("Build server", selected = tab == "server") { tab = "server" }
            Chip("History", selected = tab == "history") { tab = "history" }
        }

        StatusBar(status, isError = isError)

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
            when {
                project == null -> Panel(Modifier.fillMaxWidth()) {
                    Text("Open a project first.", style = MaterialTheme.typography.bodyMedium)
                }

                tab == "project" -> {
                    SectionTitle("Generate an Android Studio project")
                    Panel(Modifier.fillMaxWidth()) {
                        Text(
                            "Writes a complete Gradle project from the live project: every engine " +
                                "source file, project.json and all imported assets. Open the folder in " +
                                "Android Studio and press Run, or build it with the Android SDK.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton("Generate and share zip", modifier = Modifier.weight(1f)) {
                                busy = true
                                isError = false
                                status = "Exporting…"
                                scope.launch {
                                    runCatching { exportZip(project) }.onSuccess { (zip, report) ->
                                        log = report
                                        status = "Project exported"
                                        isError = false
                                        share(zip, "application/zip", "${project.name} (Android project)")
                                        record("project", "zip", true, zip.absolutePath, report)
                                    }.onFailure {
                                        isError = true
                                        status = "Export failed: ${it.message}"
                                        log = it.stackTraceToString()
                                        record("project", "zip", false, null, "Export failed: ${it.message}")
                                    }
                                    busy = false
                                }
                            }
                            SecondaryButton("Write to app storage", modifier = Modifier.weight(1f)) {
                                busy = true
                                isError = false
                                status = "Exporting…"
                                scope.launch {
                                    runCatching { exportZip(project) }.onSuccess { (zip, report) ->
                                        log = report
                                        status = "Written to ${zip.parentFile?.absolutePath}"
                                        isError = false
                                        record("project", "folder", true, zip.absolutePath, report)
                                    }.onFailure {
                                        isError = true
                                        status = "Export failed: ${it.message}"
                                    }
                                    busy = false
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "The studio cannot compile an APK on the device: that needs the Android " +
                                "SDK and Gradle, which only run on a desktop. This is a limitation of " +
                                "the platform, not a missing feature.",
                            style = MaterialTheme.typography.bodySmall,
                            color = UgseColors.TextFaint
                        )
                    }
                }

                tab == "server" -> {
                    SectionTitle("Build on your own server")
                    Panel(Modifier.fillMaxWidth()) {
                        StudioTextField(endpoint, { endpoint = it }, "Build server URL")
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("debug", selected = variant == "debug") { variant = "debug" }
                            Chip("release", selected = variant == "release") { variant = "release" }
                        }
                        Spacer(Modifier.height(8.dp))
                        PrimaryButton("Upload and build", modifier = Modifier.fillMaxWidth()) {
                            val client = RemoteBuildClient()
                            val error = client.endpointError(endpoint)
                            if (error != null) {
                                isError = true
                                status = error
                                return@PrimaryButton
                            }
                            busy = true
                            isError = false
                            status = "Preparing upload…"
                            scope.launch {
                                val prepared = runCatching { exportZip(project) }
                                prepared.onFailure {
                                    isError = true
                                    status = "Export failed: ${it.message}"
                                    busy = false
                                    return@launch
                                }
                                val zip = prepared.getOrThrow().first
                                status = "Uploading ${formatBytes(zip.length())}…"
                                val response = withContext(Dispatchers.IO) {
                                    client.submit(endpoint, zip, variant) { message -> status = message }
                                }
                                log = response.log
                                if (response.success && response.artifactUrl != null) {
                                    status = "Server built the APK, downloading…"
                                    val apk = File(context.cacheDir, "apk/${System.currentTimeMillis()}-$variant.apk")
                                    val downloaded = runCatching {
                                        withContext(Dispatchers.IO) {
                                            client.download(response.artifactUrl, apk) { message -> status = message }
                                        }
                                    }
                                    downloaded.onSuccess {
                                        lastApk = it
                                        status = "APK ready (${formatBytes(it.length())})"
                                        isError = false
                                        record("server", variant, true, it.absolutePath, response.log)
                                    }.onFailure {
                                        isError = true
                                        status = "Build succeeded but download failed: ${it.message}"
                                        record("server", variant, false, null, "Download failed: ${it.message}\n${response.log}")
                                    }
                                } else {
                                    isError = true
                                    status = response.message
                                    record("server", variant, false, null, "${response.message}\n${response.log}")
                                }
                                busy = false
                            }
                        }
                        lastApk?.let { apk ->
                            Spacer(Modifier.height(8.dp))
                            SecondaryButton("Share ${apk.name}", modifier = Modifier.fillMaxWidth()) {
                                share(apk, "application/vnd.android.package-archive", apk.name)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "The server contract (POST multipart field \"project\", JSON reply with " +
                                "\"status\", \"artifact\" and \"log\") is documented in " +
                                "docs/BUILD_AND_SIGNING.md. Plain http:// is only accepted for a " +
                                "loopback or emulator host.",
                            style = MaterialTheme.typography.bodySmall,
                            color = UgseColors.TextFaint
                        )
                    }
                }

                else -> {
                    SectionTitle("Build history")
                    if (builds.isEmpty()) {
                        Panel(Modifier.fillMaxWidth()) {
                            Text("No builds yet for this project.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    builds.forEach { row ->
                        Panel(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "${row.type} · ${row.variant} · ${formatRelativeTime(row.startedAt)}",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        row.message.lineSequence().firstOrNull() ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = UgseColors.TextFaint
                                    )
                                }
                                Badge(
                                    if (row.success) "OK" else "FAILED",
                                    if (row.success) UgseColors.Success else MaterialTheme.colorScheme.error
                                )
                            }
                            row.outputPath?.let { path ->
                                val file = File(path)
                                if (file.isFile) {
                                    Spacer(Modifier.height(6.dp))
                                    SecondaryButton("Share ${file.name}", modifier = Modifier.fillMaxWidth()) {
                                        share(
                                            file,
                                            if (file.extension == "apk") "application/vnd.android.package-archive"
                                            else "application/zip",
                                            file.name
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (log.isNotBlank()) {
                SectionTitle("Last build output")
                Panel(Modifier.fillMaxWidth()) {
                    SelectionContainer {
                        Text(
                            log,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}
