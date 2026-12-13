package com.ugse.studio.export

import com.ugse.studio.model.Project
import com.ugse.studio.model.ProjectKind
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Generates a complete, self-contained Android Studio project for a game.
 *
 * What is emitted:
 *  - Gradle wrapper config, settings/build scripts pinned to versions that exist
 *  - `app/build.gradle.kts` with signing + release build types
 *  - the manifest, launcher icon and theme
 *  - the engine runtime sources (copied from the studio's own bundled
 *    `player/engine.zip`, which the Gradle build regenerates from the live
 *    source tree so it can never drift)
 *  - the game data: `assets/project.json` plus every imported asset file
 *
 * The result builds with `./gradlew assembleDebug` on any machine with the
 * Android SDK. Nothing here pretends to have compiled anything; the built APK is
 * produced by Gradle, not by this class.
 */
class GradleProjectExporter(private val engineBundle: ByteArray?) {

    class Result(val outputDir: File, val filesWritten: Int, val bytesWritten: Long, val notes: List<String>)

    fun export(project: Project, projectDir: File, targetDir: File): Result {
        val notes = ArrayList<String>()
        if (targetDir.exists()) targetDir.deleteRecursively()
        if (!targetDir.mkdirs()) throw IOException("Cannot create ${targetDir.absolutePath}")

        var files = 0
        var bytes = 0L
        fun write(path: String, text: String) {
            val file = File(targetDir, path)
            file.parentFile?.mkdirs()
            val data = text.toByteArray(Charsets.UTF_8)
            file.writeBytes(data)
            files++
            bytes += data.size
        }

        fun copy(source: File, path: String) {
            val file = File(targetDir, path)
            file.parentFile?.mkdirs()
            source.copyTo(file, overwrite = true)
            files++
            bytes += file.length()
        }

        val pkg = sanitizePackage(project.settings.packageName)
        val moduleDir = "app/src/main/java/" + pkg.replace('.', '/')

        // ---- Gradle root -----------------------------------------------------
        write("settings.gradle.kts", """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "${gradleName(project.name)}"
            include(":app")
        """.trimIndent())

        write("build.gradle.kts", """
            plugins {
                id("com.android.application") version "8.5.2" apply false
                id("org.jetbrains.kotlin.android") version "2.0.20" apply false
                id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
            }
        """.trimIndent())

        write("gradle.properties", """
            org.gradle.jvmargs=-Xmx3g -Dfile.encoding=UTF-8
            android.useAndroidX=true
            android.nonTransitiveRClass=true
            kotlin.code.style=official
        """.trimIndent())

        write("gradle/wrapper/gradle-wrapper.properties", """
            distributionBase=GRADLE_USER_HOME
            distributionPath=wrapper/dists
            distributionUrl=https\://services.gradle.org/distributions/gradle-8.7-bin.zip
            zipStoreBase=GRADLE_USER_HOME
            zipStorePath=wrapper/dists
        """.trimIndent())
        notes.add("Run `gradle wrapper` once (or open in Android Studio) to add gradlew and the wrapper jar.")

        write(".gitignore", "*.iml\n.gradle/\nbuild/\nlocal.properties\n*.jks\n")

        write("README.md", """
            # ${project.name}

            Exported from Ultimate Game Studio Engine.

            ## Build

            1. Open this folder in Android Studio (or run `gradle wrapper` then `./gradlew`).
            2. Debug APK: `./gradlew :app:assembleDebug`
            3. Release: create `keystore.properties` (see below) and run `./gradlew :app:assembleRelease`

            ## Signing

            Create `keystore.properties` in this folder:

            ```
            storeFile=release.jks
            storePassword=...
            keyAlias=...
            keyPassword=...
            ```

            Without it a release build is unsigned (still installable for testing, not
            uploadable to Google Play).

            ## What is inside

            * `app/src/main/java/${pkg.replace('.', '/')}` - player activity
            * `app/src/main/java/com/ugse/studio/**` - the engine runtime (renderer, physics, scripts)
            * `app/src/main/assets/project.json` - your scenes, components and scripts
            * `app/src/main/assets/assets/**` - imported sprites, audio and models

            Edit the game in Ultimate Game Studio Engine and re-export to update it.
        """.trimIndent())

        // ---- App module ------------------------------------------------------
        write("app/build.gradle.kts", """
            import java.util.Properties

            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
                id("org.jetbrains.kotlin.plugin.compose")
            }

            val keystorePropsFile = rootProject.file("keystore.properties")
            val keystoreProps = Properties().apply {
                if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
            }

            android {
                namespace = "$pkg"
                compileSdk = 34

                defaultConfig {
                    applicationId = "$pkg"
                    minSdk = 26
                    targetSdk = 34
                    versionCode = ${project.settings.versionCode}
                    versionName = "${project.settings.versionName}"
                }

                signingConfigs {
                    if (keystoreProps.getProperty("storeFile") != null) {
                        create("release") {
                            storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                            storePassword = keystoreProps.getProperty("storePassword")
                            keyAlias = keystoreProps.getProperty("keyAlias")
                            keyPassword = keystoreProps.getProperty("keyPassword")
                        }
                    }
                }

                buildTypes {
                    debug { isMinifyEnabled = false }
                    release {
                        isMinifyEnabled = false
                        signingConfig = signingConfigs.findByName("release")
                    }
                }

                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlinOptions { jvmTarget = "17" }
                buildFeatures { compose = true }

                packaging {
                    resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
                }
            }

            dependencies {
                implementation("androidx.core:core-ktx:1.13.1")
                implementation("androidx.activity:activity-compose:1.9.1")
                implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
                val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
                implementation(composeBom)
                implementation("androidx.compose.ui:ui")
                implementation("androidx.compose.foundation:foundation")
                implementation("androidx.compose.material3:material3")
            }
        """.trimIndent())

        write("app/proguard-rules.pro", "-keep class com.ugse.studio.** { *; }\n")

        val orientation = when (project.settings.orientation) {
            "portrait" -> "portrait"
            "sensor" -> "fullSensor"
            else -> "landscape"
        }
        write("app/src/main/AndroidManifest.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">

                <uses-feature android:glEsVersion="0x00030000" android:required="true" />
                <uses-permission android:name="android.permission.VIBRATE" />

                <application
                    android:allowBackup="true"
                    android:icon="@mipmap/ic_launcher"
                    android:label="${xmlEscape(project.name)}"
                    android:supportsRtl="true"
                    android:theme="@style/Theme.UgsePlayer">

                    <activity
                        android:name=".PlayerActivity"
                        android:exported="true"
                        android:screenOrientation="$orientation"
                        android:configChanges="orientation|screenSize|keyboardHidden">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
        """.trimIndent())

        write("app/src/main/res/values/strings.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <string name="app_name">${xmlEscape(project.name)}</string>
            </resources>
        """.trimIndent())

        write("app/src/main/res/values/themes.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <style name="Theme.UgsePlayer" parent="android:Theme.Material.NoActionBar.Fullscreen">
                    <item name="android:windowBackground">#101116</item>
                </style>
            </resources>
        """.trimIndent())

        // Launcher icon: a simple adaptive icon so the project builds without art.
        write("app/src/main/res/values/colors.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <color name="ic_launcher_background">#6C63FF</color>
            </resources>
        """.trimIndent())
        write("app/src/main/res/drawable/ic_launcher_foreground.xml", """
            <vector xmlns:android="http://schemas.android.com/apk/res/android"
                android:width="108dp" android:height="108dp"
                android:viewportWidth="108" android:viewportHeight="108">
                <path android:fillColor="#FFFFFF"
                    android:pathData="M30,38 h48 v8 h-48 z M30,50 h48 v8 h-48 z M30,62 h30 v8 h-30 z" />
            </vector>
        """.trimIndent())
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@color/ic_launcher_background" />
                <foreground android:drawable="@drawable/ic_launcher_foreground" />
            </adaptive-icon>
        """.trimIndent())
        write("app/src/main/res/mipmap-anydpi-v26/ic_launcher_round.xml", """
            <?xml version="1.0" encoding="utf-8"?>
            <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                <background android:drawable="@color/ic_launcher_background" />
                <foreground android:drawable="@drawable/ic_launcher_foreground" />
            </adaptive-icon>
        """.trimIndent())

        // ---- Player activity ------------------------------------------------
        write("$moduleDir/PlayerActivity.kt", playerActivity(project, pkg))

        // ---- Engine sources -------------------------------------------------
        if (engineBundle != null && engineBundle.isNotEmpty()) {
            val extracted = extractEngine(engineBundle, File(targetDir, "app/src/main/java"))
            files += extracted.first
            bytes += extracted.second
            notes.add("Included ${extracted.first} engine source files.")
        } else {
            notes.add(
                "WARNING: the engine source bundle was not available, so only the player " +
                    "activity was written. Rebuild the studio (the Gradle task packages " +
                    "assets/player/engine.zip) and export again."
            )
        }

        // ---- Game data ------------------------------------------------------
        val json = File(projectDir, "project.json")
        if (!json.isFile) throw IOException("project.json is missing from the project bundle")
        copy(json, "app/src/main/assets/project.json")

        val assetsDir = File(projectDir, "assets")
        var assetCount = 0
        if (assetsDir.isDirectory) {
            assetsDir.listFiles()?.forEach { file ->
                if (!file.isFile) return@forEach
                copy(file, "app/src/main/assets/assets/${file.name}")
                assetCount++
            }
        }
        notes.add("Bundled $assetCount asset file(s).")

        return Result(targetDir, files, bytes, notes)
    }

    /** Unpacks the engine zip into `app/src/main/java`. Returns (files, bytes). */
    private fun extractEngine(zipBytes: ByteArray, destination: File): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        val root = destination.canonicalFile
        ZipInputStream(zipBytes.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                // Zip-slip guard: the entry must stay inside the destination.
                val target = File(root, name).canonicalFile
                if (!target.path.startsWith(root.path + File.separator) || entry.isDirectory) {
                    zip.closeEntry()
                    continue
                }
                target.parentFile?.mkdirs()
                target.outputStream().use { out ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = zip.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        bytes += read
                    }
                }
                count++
                zip.closeEntry()
            }
        }
        return count to bytes
    }

    /** Zips an exported project so it can be shared as a single file. */
    fun zipProject(dir: File, out: java.io.OutputStream) {
        ZipOutputStream(out.buffered()).use { zip ->
            dir.walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    val rel = file.relativeTo(dir).path.replace(File.separatorChar, '/')
                    zip.putNextEntry(ZipEntry(rel))
                    file.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
        }
    }

    private fun playerActivity(project: Project, pkg: String): String = """
        package $pkg

        import android.os.Bundle
        import androidx.activity.ComponentActivity
        import androidx.activity.compose.setContent
        import androidx.compose.foundation.layout.Box
        import androidx.compose.foundation.layout.fillMaxSize
        import androidx.compose.material3.MaterialTheme
        import androidx.compose.material3.Text
        import androidx.compose.runtime.*
        import androidx.compose.ui.Alignment
        import androidx.compose.ui.Modifier
        import androidx.compose.ui.text.font.FontFamily
        import androidx.compose.ui.unit.sp
        import androidx.compose.ui.viewinterop.AndroidView
        import com.ugse.studio.core.JsonParser
        import com.ugse.studio.core.ProjectCodec
        import com.ugse.studio.engine.World
        import com.ugse.studio.engine.android.UgseGlSurfaceView
        import com.ugse.studio.engine.gl.SceneRenderer
        import com.ugse.studio.model.Project
        import com.ugse.studio.runtime.GameSession
        import java.io.File

        /**
         * Generated player entry point. Loads `assets/project.json`, starts a
         * [GameSession] and renders it with the engine's OpenGL ES 3.0 surface.
         */
        class PlayerActivity : ComponentActivity() {

            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                val project = runCatching { loadProject() }.getOrElse { error ->
                    setContent { StartupError(error) }
                    return
                }
                setContent { GameRoot(project) }
            }

            private fun loadProject(): Project {
                val text = assets.open("project.json").bufferedReader().use { it.readText() }
                return ProjectCodec.fromJson(JsonParser.parse(text))
            }
        }

        @Composable
        private fun StartupError(error: Throwable) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    "Could not start the game:\n" + (error.message ?: error::class.java.simpleName),
                    color = MaterialTheme.colorScheme.error,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp
                )
            }
        }

        @Composable
        private fun GameRoot(project: Project) {
            val context = androidx.compose.ui.platform.LocalContext.current
            val session = remember(project.id) {
                GameSession(
                    context = context,
                    store = BundledAssetStore(context),
                    project = project,
                    sceneId = project.startScene?.id,
                    mode = World.Mode.Play,
                    listener = object : GameSession.Listener {
                        override fun onLog(level: String, message: String) {
                            android.util.Log.println(
                                if (level == "error") android.util.Log.ERROR else android.util.Log.INFO,
                                "UgsePlayer",
                                message
                            )
                        }
                        override fun onSceneChange(sceneId: String) {}
                        override fun onQuit() { (context as? android.app.Activity)?.finish() }
                        override fun onHudText(objectName: String, text: String) {}
                        override fun onScreenShake(strength: Float, duration: Float) {}
                        override fun onHaptic(millis: Int) {}
                    }
                )
            }
            DisposableEffect(project.id) {
                session.start()
                onDispose { session.stop() }
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    UgseGlSurfaceView(ctx).apply {
                        setEGLContextClientVersion(3)
                        quality = SceneRenderer.RenderQuality.MEDIUM
                        assetProvider = session.assetProvider
                        callbacks = object : UgseGlSurfaceView.Callbacks {
                            override fun onFrameStats(fps: Float, frameMs: Float, drawCalls: Int, objects: Int) {}
                            override fun onSceneRequested(sceneId: String) {}
                            override fun onLog(level: String, message: String) {}
                            override fun onTouchPicked(worldX: Float, worldY: Float, objectId: String?) {}
                            override fun onTextChanged(objectName: String, text: String) {}
                            override fun onHaptic(millis: Int) {}
                            override fun onScreenShake(strength: Float, duration: Float) {}
                            override fun onQuitRequested() {}
                        }
                        frameHook = { _, _ -> session.endFrame() }
                        setWorldSafe(session.world)
                    }
                }
            )
        }
    )
}

/**
 * Assets in an exported game live inside the APK, not in app-private storage.
 *
 * [GameSession] resolves every sprite, model and sound through
 * [ProjectStore.assetPath], so pointing that one method at `assets/assets/<file>`
 * is enough to make the whole engine (textures, audio, models) read the bundled
 * files instead of looking for a project folder that does not exist on device.
 */
private class BundledAssetStore(private val context: android.content.Context) :
    com.ugse.studio.core.ProjectStore(File(context.filesDir, "runtime")) {

    /** Copies a bundled asset into the cache dir once, then reuses the copy. */
    override fun assetPath(projectId: String, path: String): File? {
        if (path.isBlank() || path.startsWith("/") || path.contains("..")) return null
        val target = File(File(context.cacheDir, "bundled"), path.replace('/', '_'))
        if (target.isFile && target.length() > 0) return target
        target.parentFile?.mkdirs()
        return runCatching {
            context.assets.open("assets/" + path).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target
        }.getOrNull()
    }
}
    """.trimIndent()

    private fun sanitizePackage(raw: String): String {
        val parts = raw.trim().split('.').filter { it.isNotBlank() }
        val cleaned = parts.map { part ->
            part.lowercase().replace(Regex("[^a-z0-9_]"), "").ifBlank { "game" }
                .let { if (it.first().isDigit()) "g$it" else it }
        }
        return if (cleaned.size >= 2) cleaned.joinToString(".") else "com.ugse.game.generated"
    }

    private fun gradleName(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "UgseGame" }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
