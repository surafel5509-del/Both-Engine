# Architecture

## Design rules

1. **The engine core must not depend on Android.** Everything in `core/`,
   `model/`, `engine/`, `engine/gl/`, `script/` and `export/` is plain Kotlin
   (only `engine/gl` touches `android.graphics.Bitmap` for texture uploads). That
   is what lets the behaviour suite run on a desktop JVM with no emulator.
2. **One source of truth per concern.**
   * Project content → `project.json` in the project bundle.
   * Project index (for the dashboard) → Room (`projects` table).
   * User settings → DataStore.
   * Editor session state → `EditorViewModel.UiState`.
3. **No dead UI.** Every control is bound to a real function of the store, the
   world or the renderer. When something cannot work offline (an APK build), the
   UI says so instead of pretending.
4. **Nothing leaves the device.** The only optional network call is a build
   server request to a URL the user typed.

## Module map

| Package | Responsibility |
| --- | --- |
| `core` | `Json` (hand-written parser/writer), `ProjectCodec` (project ⇄ JSON), `ProjectStore` (atomic writes, history snapshots, zip import/export with path and size guards) |
| `model` | Immutable data: `Project`, `Scene`, `GameObject` + 25 component types, `AssetRef`, `Material`, `ScriptFile`, `VisualGraph`, `AnimationClip`, `NodeCatalog`, `ComponentCodec`, `Objects` factory |
| `engine` | `World` (fixed 60 Hz step, event bus, spawn/destroy queue), `Physics2D`, `Physics3D`, `MathUtil`/`Mat4`/`Aabb`/`Ray`, `InputState`, `FrameStats` |
| `engine.gl` | `SceneRenderer` (shadow pass, mesh pass, sprite pass, particles, UI pass, editor overlay), `GlCore` (mesh/shader/texture caches), `Shaders` |
| `engine.android` | `UgseGlSurfaceView` (GL thread, input queue, picking), `ProjectAssetProvider` (bitmap LRU), `UgseAudioEngine` (SoundPool + MediaPlayer, buses), `HapticFeedback` |
| `script` | `Lexer`/`Parser`/`Program` (UGSE Script), `ScriptInstance` interpreter, `Builtins`, `GraphRuntime` + `GraphCompiler` |
| `runtime` | `GameSession` — the play-mode glue: world, scripts, audio, HUD text, scene switching |
| `editor` | `EditorViewModel` (snapshot undo/redo with coalescing), `Templates` (starters + samples), `SampleGames` |
| `export` | `GradleProjectExporter` (complete Android Studio project), `RemoteBuildClient` (real HTTP upload/download) |
| `data` | `StudioDatabase` (Room), `PreferencesRepository` (DataStore) |
| `ui` | Compose theme, shared widgets, one file per screen |

## Threading

| Thread | Owns |
| --- | --- |
| Main / UI | Compose, `EditorViewModel` state, project mutations |
| IO (coroutines) | Project load/save, asset copies, zip, export, HTTP |
| GL thread | `World` simulation and rendering **in play mode**, GL resources |

Input crossing into the GL thread is queued (`pendingTouches`) and drained at the
start of the frame, so the hot path has no locks. The editor's 2D canvas does not
use the GL thread at all — it draws with Compose Canvas from immutable project
snapshots, which keeps dragging stable.

## Simulation model

* Fixed step of 1/60 s with an accumulator; `MAX_DELTA` clamps long frames so a
  stalled device cannot tunnel objects through walls.
* Order per frame: scripts `onUpdate` → physics steps → particles → animation →
  apply spawns/destroys → camera follow → stats.
* 2D is **y-down** (screen-like): gravity is positive Y, a jump is negative Y.
  3D is y-up with the ground plane at y = 0.
* `World.Mode.EditorPreview` runs no scripts and no gravity, so the editor never
  "plays" while you are editing.

## Project format

```
<projectId>/
  project.json          versioned UTF-8 JSON (formatVersion, scenes, components, scripts, graphs, clips, settings)
  history/              <timestamp>_<label>.json snapshots (max 25)
  assets/               imported binaries, named by asset id
  thumbnail.png         dashboard preview
```

* Unknown top-level fields and unknown component types are preserved verbatim
  (`UnknownComponent.raw`), so a project written by a newer studio still opens and
  saves without data loss.
* Saves are atomic: write to `*.tmp`, fsync, rename, keep the previous file as a
  history snapshot.
* Import hardening: entries must stay inside the target directory (zip-slip is
  rejected), total extracted size is capped at 256 MB, individual assets at
  128 MB, project JSON at 48 MB.

## Script safety

UGSE Script is interpreted, not compiled to JVM bytecode, so a game can never
execute arbitrary native code. A `ScriptInstance` enforces:

* 200 000 instructions per event call,
* 100 000 loop iterations,
* 64 levels of call depth.

Exceeding a budget logs an error in the console and stops that call — the game
keeps running instead of freezing. Division by zero yields `NaN` rather than
throwing.

## Rendering

Passes per frame: shadow map (2048², quality dependent) → sky gradient → meshes
(directional/point/spot lights, PBR-ish metallic/roughness term) → 3D particles →
2D sprites (orthographic, y-down) → 2D particles → screen-space UI → editor
overlay (grid, selection outline, colliders).

Asset bitmaps come from `ProjectAssetProvider`, which decodes with
`inSampleSize` to stay under a texture budget and keeps a 24 MB LRU cache.
Exported games substitute a `ProjectStore` whose `assetPath` copies files out of
the APK's `assets/` (see `export/GradleProjectExporter.kt`), so the same engine
code runs in the studio and in a shipped game.

### In-game UI

UI objects are drawn last, in surface pixels, with depth testing off:

* `UiCanvas` picks the mapping — `scaleWithScreen` (default: uniform fit,
  letterboxed), `stretch` (per-axis) or `fixed` (1 authoritative pixel = 1 px).
* `UiText` / `UiButton` positions are authored in the 1280×720 reference space;
  their bitmaps are rasterised at the *on-screen* size so text stays crisp.
* `UiJoystick` and `UiTouchButton` deliberately ignore the canvas mapping: they
  are thumb controls, anchored to physical screen corners at their authored
  radius (clamped so they always fit). Input hit-testing in
  `UgseGlSurfaceView` uses the same radii and margins as the renderer, so what
  you see is exactly what you can press.
* Scripts and graphs write `setText(...)` onto `ObjectRuntime.runtimeText`
  instead of mutating the project, so stopping play mode restores the level.
