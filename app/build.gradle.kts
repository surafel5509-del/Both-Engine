import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

// ---------------------------------------------------------------------------
// Release signing.
// Create a keystore once (see docs/BUILD_AND_SIGNING.md) and put the values in
// the root `keystore.properties` file. It is git-ignored on purpose.
// ---------------------------------------------------------------------------
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) keystorePropsFile.inputStream().use { load(it) }
}

android {
    namespace = "com.ugse.studio"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.ugse.studio"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables { useSupportLibrary = true }

        // The on-device build/export pipeline reads these so a generated
        // Gradle project never gets out of sync with the running app.
        buildConfigField("int", "TOOLCHAIN_VERSION_CODE", "1")
        buildConfigField("String", "TOOLCHAIN_VERSION_NAME", "\"1.0.0\"")
        // Export pipeline defaults to a Gradle project (always works offline).
        // A remote build server can be configured on the Build screen.
        buildConfigField(
            "String",
            "DEFAULT_BUILD_SERVER",
            "\"\"" // replace with your CI endpoint if you host one
        )
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            isMinifyEnabled = false
            buildConfigField("boolean", "ENGINE_DEBUG", "true")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "ENGINE_DEBUG", "false")
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug") // still installable, clearly unsigned for Play
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf("-opt-in=kotlin.RequiresOptIn")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/LICENSE*")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // 16 KB page-size and low-end device friendly defaults.
    androidResources {
        noCompress += listOf("glb", "gltf", "obj", "bin", "ugsproj", "kt")
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// ---------------------------------------------------------------------------
// Engine source bundle for the export pipeline.
//
// "Generate Android Studio project" needs the engine runtime as source. Packing
// the live source tree into assets/player/engine.zip at build time means an
// exported project always contains exactly the engine that produced it.
// ---------------------------------------------------------------------------
val engineSourceRoot = layout.projectDirectory.dir("src/main/java/com/ugse/studio")

val packageEngineSources by tasks.registering(Zip::class) {
    description = "Packs the engine runtime sources for the export pipeline"
    group = "build"
    archiveFileName.set("engine.zip")
    destinationDirectory.set(layout.projectDirectory.dir("src/main/assets/player"))
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
    from(engineSourceRoot) {
        include(
            "core/Json.kt", "core/ProjectCodec.kt", "core/ProjectStore.kt",
            "model/Common.kt", "model/Project.kt", "model/Components.kt",
            "model/ComponentCodec.kt", "model/Assets.kt", "model/ObjectFactory.kt",
            "engine/Math.kt", "engine/World.kt", "engine/Physics.kt",
            "engine/gl/GlCore.kt", "engine/gl/Shaders.kt", "engine/gl/SceneRenderer.kt",
            "engine/android/UgseAudioEngine.kt", "engine/android/UgseGlSurfaceView.kt",
            "script/Language.kt", "script/Value.kt", "script/Interpreter.kt",
            "script/Builtins.kt", "script/GraphRuntime.kt", "script/GraphCompiler.kt",
            "script/ScriptRuntime.kt",
            "runtime/GameSession.kt"
        )
    }
}

// Run it before the APK is assembled so the shipped bundle is never stale.
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(packageEngineSources) }

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.4")
    implementation("androidx.activity:activity-compose:1.9.1")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.7.7")

    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")

    implementation("androidx.datastore:datastore-preferences:1.1.1")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.1")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
