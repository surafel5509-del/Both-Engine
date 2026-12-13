# Ultimate Game Studio Engine

A complete 2D/3D game studio that runs **on Android**. Design scenes, wire up
behaviour with a real scripting language or visual graphs, simulate physics,
press play, and export a project you can build into an APK.

Kotlin · Jetpack Compose · Material 3 · OpenGL ES 3.0 · Room · DataStore · SAF.

```
┌──────────────┬──────────────────────────────────────────────┬──────────────┐
│  Hierarchy   │                 Viewport                     │  Inspector   │
│  Scene tree  │   Canvas 2D  ·  OpenGL ES 3D  ·  Play mode    │  Components  │
├──────────────┴──────────────────────────────────────────────┴──────────────┤
│ Console · Diagnostics · Scene list · Build & export                        │
└────────────────────────────────────────────────────────────────────────────┘
```

## Status: what is real and what is not

Honesty first — this project is large, so here is exactly what works.

| Area | State |
| --- | --- |
| Project format, save/load, undo/redo, autosave snapshots, zip import/export | **Working**, covered by tests |
| 2D scene editor (select/move/snap/paint tiles), hierarchy, inspector | **Working** |
| 3D editor (GL viewport, orbit/zoom, transform pad, PBR-ish shading, shadows, skybox, terrain) | **Working** |
| Physics 2D (AABB/circle, triggers, raycasts, character controller) | **Working** |
| Physics 3D (boxes/spheres/capsules, static level geometry, characters, raycasts) | **Working** |
| UGSE Script language (lexer, parser, interpreter, ~55 builtins) | **Working**, sandboxed with an instruction budget |
| Visual graphs (60+ nodes) that execute and compile to UGSE Script | **Working** |
| Animation studio (sprite + transform clips, timeline scrubbing) | **Working** |
| Audio (SFX/music, mixer buses, generated tone preview) | **Working** |
| In-game UI (text, buttons, joystick, touch buttons) | **Working** |
| 6 editable samples + 6 starter templates | **Working**, all playable |
| Export a buildable Android Studio project | **Working** (real Gradle project, engine sources included) |
| Build an APK/AAB on the device | **Not possible without an Android SDK/JDK toolchain on the phone.** The studio exports the project and can send it to a build server *you* configure — it never fakes a build. See [docs/BUILD_AND_SIGNING.md](docs/BUILD_AND_SIGNING.md). |
| Paid asset store | **Deliberately absent.** Free, locally generated packs only; no payment provider is integrated, so nothing is for sale. |

## Requirements

* Android 8.0+ (API 26) device or emulator, OpenGL ES 3.0
* For building from source: JDK 17, Android SDK 34

## Install (from source)

```bash
git clone <this repo> && cd Both-Engine
# Point Gradle at your SDK (or open the folder in Android Studio)
echo "sdk.dir=/path/to/Android/Sdk" > local.properties
./gradlew :app:installDebug     # or :app:assembleDebug
```

The Gradle wrapper is not committed (see [docs/BUILD_AND_SIGNING.md](docs/BUILD_AND_SIGNING.md));
run `gradle wrapper` once or open the project in Android Studio.

## Verify without Gradle

The engine core is plain Kotlin: no Android classes. That makes it testable on
any machine with a JDK.

```bash
tools/bootstrap_toolchain.sh    # downloads a JDK + kotlinc (one time)
tools/run_checks.sh             # static audit + 107 behaviour checks
tools/audit_sources.py          # on its own: broken imports / renamed parameters
```

`tools/run_checks.sh` also fails if a `.kt`/`.xml` source file is matched by
`.gitignore` (that silently hid `ui/screens/build/BuildScreen.kt` once, so a fresh
clone did not compile), so "green" means "the tree you push is the tree that was
checked".

`tools/audit_sources.py` is a conservative static audit of all 60 Kotlin files.
It is not a compiler, but it catches the two mistakes that otherwise only show
up after a full Android build: imports of symbols nobody declares, and calls
passing a named argument the target does not have.

Expected: `107 passed, 0 failed`. These checks exercise the JSON codec, project
format round-tripping, the project store (including zip-slip and size limits),
2D/3D physics, the script language, the graph runtime/compiler, in-game UI text
binding and canvas scaling, scene switching, input dispatch (`onKey`, `onTouch`,
`onButton`, one script instance per frame, `onStart` once per play), project
export (including zip-slip rejection), every template and every sample game.

Unit tests via Gradle: `./gradlew :app:testDebugUnitTest` runs the same suite
through `EngineUnitTest`. Instrumented UI smoke test:
`./gradlew :app:connectedDebugAndroidTest`.

## First five minutes

1. Launch → **Start creating**.
2. Home → **Samples** → tap **Sample: 2D Platformer** → it opens in the 2D editor.
3. Press **Play** in the top bar. Use the on-screen joystick and the **A** button
   (a hardware keyboard works too: WASD/arrows move, space jumps, keys reach
   `onKey`).
4. Press **Stop**, tap an object in the hierarchy, edit components in the inspector.
5. **Build** (top bar) → **Generate project** → **Save zip** to share it, or
   configure a build server to receive an APK.

## Where things live

```
app/src/main/java/com/ugse/studio/
  core/      JSON, project codec, project store (atomic save, history, zip)
  model/     project/asset/component data, component codec, object factory
  engine/    world, fixed-step physics 2D/3D, math
  engine/gl/ OpenGL ES 3.0 renderer (sprites, meshes, shadows, sky, particles, UI)
  engine/android/  GL surface view, audio engine, haptics
  script/    UGSE Script (lexer, parser, interpreter, builtins), graphs
  runtime/   GameSession: wires world + scripts + audio + input for play mode
  editor/    EditorViewModel (undo/redo), templates, sample games
  export/    Gradle project exporter, remote build client
  data/      Room index, DataStore preferences
  ui/        Compose theme, shared widgets, screens
tools/       headless test runner, toolchain bootstrap, engine packager
docs/        build/signing, scripting reference, architecture, importing projects
```

## Documentation

* [docs/BUILD_AND_SIGNING.md](docs/BUILD_AND_SIGNING.md) — building the studio, signing releases, the build-server contract
* [docs/SCRIPTING.md](docs/SCRIPTING.md) — UGSE Script syntax, every builtin, graph node catalogue
* [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — module layout, threading rules, project format, safety limits
* [docs/USER_GUIDE.md](docs/USER_GUIDE.md) — screen-by-screen guide, samples, shortcuts

## License

Released under the MIT license; see [LICENSE](LICENSE).
