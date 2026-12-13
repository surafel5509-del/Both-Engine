# UGSE Script reference

UGSE Script is the scripting language built into the studio. It is interpreted
on device by `script/Interpreter.kt`; the visual graph editor compiles to the same
language (`script/GraphCompiler.kt`), so graphs and scripts share one runtime.

> The language is intentionally small and safe: no file system, no network, no
> JVM interop. A game can never escape the sandbox.

## Quick example

```ugs
// Collectible coin (2D)
var collected = 0

fun onStart() {
    setText("Hud", "Coins: 0")
}

fun onUpdate(dt) {
    var self_x = self.position[0]
    self.rotation = [0, 0, self.rotation[2] + 90 * dt]
}

fun onCollision(other, tag) {
    if (tag == "Player") {
        collected = collected + 1
        setText("Hud", "Coins: " + collected)
        playSound("coin_pickup")
        haptic(30)
        destroy(self)
    }
}
```

## Syntax

### Values and variables

```ugs
var lives = 3          // mutable
val speed = 220.0      // constant
var name = "player"
var ready = true
var nothing = null
var path = [1, 2, 3]   // list literal
```

Numbers are doubles. Assigning a new type to a `var` is allowed
(`var x = 1  x = 2.5`), which is what makes quick prototyping feel light.

### Operators

| Category | Operators |
| --- | --- |
| Arithmetic | `+ - * / %` |
| Comparison | `== != < <= > >=` |
| Logic | `and or not` (also `&& \|\| !`) |
| Assignment | `= += -= *= /=` |
| Grouping | `( )` |
| Indexing | `list[0]`, `self.position[1]` |
| Ternary | `health <= 0 ? "dead" : "alive"` |

`/ 0` returns `NaN` instead of crashing.

### Control flow

```ugs
if (score > 10) { print("nice") } else { print("keep going") }

while (timer > 0) { timer = timer - deltaTime() }

for (i in 0..5) { spawn("Enemy", i * 2, 0) }

for (i in 0 until 5 step 1) { }   // same thing, explicit
```

### Functions

```ugs
fun onStart() { }
fun onUpdate(dt) { }
fun onCollision(other, tag) { }
fun onButton(action) { }
fun onKey(key) { }
fun onTouch(x, y) { }
fun onDestroy() { }

// Your own helpers with optional defaults
fun damage(amount, critical = false) {
    health = health - (critical ? amount * 2 : amount)
}
```

Event handlers are discovered by name. A script with no `onUpdate` still runs
`onStart`, and top-level statements execute once when the object spawns.

### Objects

Objects are handles with properties and methods. `self` is the object the script
is attached to.

```ugs
self.position            // [x, y, z]
self.rotation            // [x, y, z] degrees
self.scale               // [x, y, z]
self.velocity            // [x, y, z]
self.name, self.tag, self.active, self.visible

self.position = [100, 200, 0]
self.rotation = [0, 0, 45]
self.set("active", false)
self.setText("Hud", "Hi")        // works on any object
self.destroy()
```

Any builtin below can also be called as a method on an object handle
(`self.moveAxis("horizontal", 220)`), because the object is passed as the first
argument.

## Builtins

### Console

| Function | Notes |
| --- | --- |
| `print(...)`, `log(...)`, `warn(...)` | Values go to the in-editor console |

### Time

| Function | Notes |
| --- | --- |
| `deltaTime()` | Seconds since the previous frame |
| `time()` | Seconds since the scene started |
| `frameCount()` | Frames since the scene started |

### Math

`abs`, `min`, `max`, `clamp(v, lo, hi)`, `floor`, `ceil`, `round`, `sqrt`,
`pow(base, exp)`, `sin`, `cos`, `tan` (radians), `atan2(y, x)`,
`lerp(a, b, t)`, `random(min?, max?)`, `randomInt(min, max)`, `sign`, `distance(a, b)`,
`deg2rad`, `rad2deg`.

### Objects

| Function | Notes |
| --- | --- |
| `find(name)` | First object whose name matches |
| `findTag(tag)` | First object with a tag |
| `findAll(query)` | All objects whose name contains `query` |
| `spawn(name, x, y, z?)` | Instantiate a copy of an existing object |
| `destroy(obj?)` | Remove an object (defaults to `self`) |
| `setPosition(x, y, z?)`, `getPosition(obj?)` | World position |
| `setRotation(x, y, z?)`, `setScale(x, y, z?)` | Euler degrees / scale |
| `translate(dx, dy, dz?)` | Relative move |
| `lookAt(target)` | Rotate towards an object or `[x, y, z]` |
| `setTag(tag, obj?)`, `setActive(bool, obj?)`, `setVisible(bool, obj?)` | Flags |
| `setState(key, value, obj?)`, `getState(key, obj?)` | Per-object scratch values |
| `setText(objectName, text)` | Bind a new string to a UI Text object (rendered immediately, the authored text is untouched so Stop restores it) |

### Physics

| Function | Notes |
| --- | --- |
| `setVelocity(x, y, z?)` | Works on a 2D or 3D rigid body |
| `getVelocity(obj?)` | Current velocity as `[x, y, z]` |
| `applyForce(x, y, z?)` | Impulse |
| `jump(force?)` | Character jump; in 2D negative Y is up |
| `moveAxis(axis, speed?)` | Move along the input axis (`horizontal`, `vertical`) |
| `isGrounded(obj?)` | Character controller grounded flag |
| `raycast(x, y, dx, dy, max?)` | First object hit (2D) |

### Input

| Function | Notes |
| --- | --- |
| `axis(name?)` | `-1..1`; `horizontal` (default) or `vertical` |
| `keyDown(key)` | Held this frame |
| `keyPressed(key)` | Pressed this frame |
| `buttonHeld(action)` | Virtual button held |
| `touchDown()`, `touchCount()` | Touch state |

**When handlers fire.** `onStart` runs once when play begins (or when a scene is
loaded and its scripts recompile). `onUpdate` runs every frame. `onKey`,
`onTouch` and `onButton` are raised by the engine after the frame's physics step:
`onKey` for each key pressed this frame (keyboard or virtual), `onTouch` once per
tap with the screen coordinates, and `onButton` once per virtual button press —
delivered to the button's own script and to every other script that defines
`onButton`. A press is never delivered twice to the same script.

Key names are lowercase: `a`–`z`, `0`–`9`, `space`, `left`/`right`/`up`/`down`,
`enter`, `tab`, `shift`, `escape`. A gamepad's A button arrives as `jump` and B
as `action`. Arrow keys and `w`/`a`/`s`/`d` also drive the movement axis when no
finger is on the screen, so the same scene plays with a keyboard.

### Audio

`playSound(assetName, volume?)`, `playMusic(assetName, volume?)`,
`stopAudio(assetName?)`. Names are asset names in the project, not file paths.

### Animation, scenes, UI

| Function | Notes |
| --- | --- |
| `playAnimation(clipName, loop?)` | Sprite or transform clip |
| `stopAnimation(obj?)` | |
| `loadScene(nameOrId)` | Switch scene |
| `restartScene()` | Reload the current scene |
| `quit()` | Ask the host to exit play mode |
| `haptic(ms?)` | Short vibration |
| `screenShake(strength?, duration?)` | Camera shake request |
| `particles(x?, y?)` | Emit particles at a point |

## Budgets and errors

Each event call may execute at most **200 000 instructions**, **100 000 loop
iterations** and **64 nested calls**. Exceeding a budget logs an error and stops
that call; the game keeps running. Errors are reported with line and column in
the editor's Diagnostics panel before you ever press Play.

## Visual graphs

Graphs run through `GraphRuntime` when a graph-only object has no script, and
compile to UGSE Script for inspection with the `</>` button. Node categories:

* **Events** — On Start, On Update, On Touch, On Collision, On Key, On Button, Every N Seconds
* **Actions** — Move, Move By Input, Jump, Rotate, Look At, Set Scale/Visible/Active, Destroy, Spawn, Apply Force, Set Velocity, Play Sound/Music, Stop Audio, Play Animation, Animate To, Load Scene, Restart Scene, Haptic, Set UI Text
* **Math** — Add, Subtract, Multiply, Divide, Clamp, Random, Distance, Object Position, Dot Product
* **Logic** — If, Compare, Gate (once), Repeat N Times, While, Delay
* **Variables** — Set Variable, Get Variable, Add To Variable, Set Text Variable
* **Game** — Find Object, Set Tag, Camera Follow, Log Message

Connect an output port to an input port: tap the output, then the input. Cycles
are rejected at run time with a clear console message rather than hanging the
frame.
