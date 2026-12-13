# User guide

## Screens

The bottom bar is the spine of the app: **Home · Projects · 2D · 3D · Assets · Settings**.
The 2D/3D tabs are enabled only when the open project matches that dimension.

### Home

Recent projects, the six samples, quick actions (new project, assets, build) and
live engine facts (renderer, physics step, storage used, network: none).

**New project** opens the template chooser: 6 starters (empty 2D/3D, platformer,
top-down, 3D sandbox, FPS) and 6 samples.

### Projects

Search, filter (all / 2D / 3D / favourites), then per project: open, favourite,
rename, duplicate, export `.ugsproj`, delete. **Import** accepts a `.ugsproj`
zip or a bare `project.json`.

### 2D editor

```
Top bar     project · scene · undo/redo · save · Play / Pause / Stop · Build
Viewport    Canvas with grid, colliders, gizmos
Toolbar     Select · Move · Paint · Erase · Pan
Dock tabs   Hierarchy · Inspector · Console · Scene
```

* **Select** — tap an object.
* **Move** — drag the selected object; snapping follows the grid setting.
* **Paint / Erase** — paint tiles on the first Tilemap in the scene. Painting
  strokes collapse into one undo step.
* Pinch to zoom, drag to pan (when the scene has no Camera2D).
* **Play** swaps in the real GL renderer and runs scripts, physics, audio and
  touch input. **Stop** restores the authored project untouched (script text
  updates are runtime-only, never written into the level).
* Add HUD widgets from the object palette: **Canvas**, **Text**, **Button**,
  **Virtual joystick**, **Touch button**. The joystick and touch buttons keep a
  fixed thumb size on any screen; drag the stick to move, tap the button to jump.

### 3D editor

The viewport *is* the engine renderer (same code path as the game).

* One-finger drag orbits, pinch zooms, tap picks an object (raycast).
* Toolbar: Select · Move · Rotate · Scale · Light.
* **Transform pad** (bottom): ±X/±Y/±Z steps for the active tool plus reset
  rotation/scale — precise on touch where a free gizmo drag is fiddly.
* Quality chips: Low (no shadows/sky), Medium (shadows), High (shadows + sky +
  full particles). Switching rebuilds the renderer live.
* **Play** runs the scene with the game camera, scripts and physics.

### Inspector

Per-component editors for all 25 component types: sprite (asset, tint, opacity,
size, sort order, flips), animated sprite (clip, speed, loop), camera 2D/3D
(ortho size, follow target, FOV), parallax, particles (rate, lifetime, colours),
tilemap (tile size, grid, tileset), rigid bodies (mass, gravity scale, friction,
damping), colliders (shape, size, trigger, static), character controllers
(speeds, jump, coyote time, double jump), mesh renderer (primitive, material,
shadows, wireframe), light (type, colour, intensity, range, spot angle), terrain
(theme + sculpting: raise/lower/flatten/regenerate), skybox, UI canvas/text/
button/joystick/touch button, audio source (clip, volume, pitch, loop, bus) and
scripts (attach/detach, jump to editor).

Sliders coalesce: dragging one slider is a single undo step.

### Animation studio

Clips are either **sprite** (frame list + FPS) or **transform** (keyframed
position/rotation/scale tracks). The timeline scrubs, plays, and shows the active
sprite frame; keys can be added at the playhead and dragged in time.

### Script editor

UGSE Script with line numbers, a live **Diagnostics** panel (parser + linter +
detected event handlers), six insertable templates, and script management
(create, rename, delete, attach from the inspector).

### Visual graph editor

Infinite canvas with grid, node palette by category, tap-to-connect ports, node
property editing, `</>` compiled-code viewer and **Validate**.

### Assets

Import from the system picker (images, audio, models, fonts), preview thumbnails
decoded from the stored file, audio preview, rename, replace, export a copy,
delete. Category filters and per-asset size.

### Build & export

1. **Generate project** — writes a complete Gradle project and zips it. **Save
   zip** hands it to the system picker.
2. **Upload & build** — sends that zip to a build server URL you enter and
   downloads the APK it returns. The server log is shown verbatim; a failure is
   reported as a failure.

Build history records every export/build with type, variant, duration, output
path and message.

### Settings

Autosave interval, undo depth, grid size, code font size, snapping, FPS overlay,
3D grid, delete confirmation, render quality, template gallery, developer tools
(script REPL + builtin reference + project format), storage size, cache clearing,
preference reset, privacy statement and engine facts.

## Samples

| Sample | What to try |
| --- | --- |
| 2D Platformer | Run, jump, collect coins; check `PlayerController` and `Coin` scripts |
| 2D Racing | Endless lane racer; edit the car's speed in `RaceCar` |
| 2D Shooter | Drag to move, tap to fire; bullets are spawned by script |
| 3D First Person | Walk the pillared arena; swap the character mode in the inspector |
| 3D Racing | Chase camera over terrain; the car is driven by a graph-friendly script |
| 3D Adventure | Collect six glowing crystals; add a seventh and tag it `Crystal` |

Each sample is a normal project: open it, change it, delete objects, publish your
own version with **Build → Generate project**.

## Keyboard (physical keyboard / Chromebook)

| Key | Action |
| --- | --- |
| `W A S D` / arrows | Movement axis |
| `Space` | Jump |
| `J` / tap | Fire / primary action |
| `Esc` | Stop play mode |

## Data and privacy

Projects live in app-private storage (`filesDir/projects/<id>`). Nothing is
uploaded anywhere. Exports are written only where you point the system picker,
and the sole outbound request is a build-server upload to the URL you enter.
Deleting a project removes its folder, history and assets.
