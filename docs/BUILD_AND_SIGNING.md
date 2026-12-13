# Building, exporting and signing

## 1. Build the studio

```bash
# JDK 17 and Android SDK 34 required
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew :app:assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:installDebug         # install on a connected device
./gradlew :app:testDebugUnitTest    # engine behaviour suite (JVM)
./gradlew :app:connectedDebugAndroidTest   # UI smoke test (device/emulator)
```

The Gradle **wrapper is not committed** (binary jars are not stored in this
repository). Either open the folder in Android Studio, which generates it, or run
once:

```bash
gradle wrapper --gradle-version 8.7
```

`local.properties` and `keystore.properties` are git-ignored on purpose.

### Engine source bundle

`tools/package_engine.sh` packs the runtime sources into
`app/src/main/assets/player/engine.zip`. The Gradle task `packageEngineSources`
regenerates it before every build (`preBuild` dependency), so the bundle an
exported game receives is always the engine that produced it. If you build with a
different toolchain, run the script manually before exporting.

## 2. Sign a release

```bash
keytool -genkeypair -v -keystore release.jks -keyalg RSA \
        -keysize 2048 -validity 10000 -alias release
```

Create `keystore.properties` in the repository root (never commit it):

```properties
storeFile=release.jks
storePassword=********
keyAlias=release
keyPassword=********
```

Then:

```bash
./gradlew :app:assembleRelease   # signed APK
./gradlew :app:bundleRelease     # AAB for Google Play
```

Without `keystore.properties` the release build is unsigned (installable for
local testing, not uploadable).

## 2b. Build the APK on GitHub Actions

`.github/workflows/build-apk.yml` builds, tests and publishes the app on every push
to `main`/`master`/`arena/27b59deb-both-engine`:

| Job | What it does |
| --- | --- |
| Engine checks | Installs a Kotlin compiler, runs `tools/run_checks.sh` and `tools/audit_sources.py`. An empty directory must yield zero findings; this job gates the build. |
| Build APK | `setup-gradle` + JDK 17 + SDK 34, then `assembleDebug`, `testDebugUnitTest`, and (optionally) `assembleRelease`. Uploads the APKs, the unit-test report and the check logs. |

If `assembleDebug` fails, the job posts the compiler errors (up to 120
deduplicated `error:` lines plus Gradle's "What went wrong" section) as a comment on
the commit, so a failure is diagnosable without downloading the run's logs.

The checks below default to on for **Actions → Build APK → Run workflow** (release
build and emulator test) and off for the release publication:

- `build_release` — also builds the release APK (signed when `keystore.properties`
  and the keystore exist, otherwise signed with the debug key so it stays
  installable).
- `emulator_test` — boots an Android 14 AVD (`system-images;android-34;google_apis;
  x86_64`, software GPU, KVM if the runner has it), installs the debug APK, launches
  it, then requires that the process **stays alive for 10 s** and logs no
  `FATAL EXCEPTION`. `scripts/emulator-smoke.sh` performs the launch; the job
  uploads `emulator.log`, the launcher log and a screenshot, and posts the outcome
  as a commit comment. The AVD is described with ini files rather than created by
  `avdmanager`, which stops at an interactive prompt.
- `publish_release` — creates a GitHub release tagged `build-<n>` with the collected
  APKs attached (`gh release` needs `contents: write`, which the workflow requests).

To install on a phone, download `ugse-apk-<sha>` from the run's *Artifacts* section,
unzip it, and install `app-debug.apk` (`adb install -r app-debug.apk`). The debug
build has the application id `com.ugse.studio.debug`, so it can sit next to a
release install.

## 3. Export a game project

In the studio: **Build → 1 · Android Studio project → Generate project**.

The exporter writes a complete Gradle project:

```
settings.gradle.kts, build.gradle.kts, gradle.properties
gradle/wrapper/gradle-wrapper.properties
app/build.gradle.kts            package name, versions, signing block
app/proguard-rules.pro
app/src/main/AndroidManifest.xml
app/src/main/res/**             launcher icon, theme, strings
app/src/main/java/<package>/PlayerActivity.kt
app/src/main/java/com/ugse/studio/**   engine runtime sources
app/src/main/assets/project.json
app/src/main/assets/assets/**   your imported sprites/audio/models
README.md                       build + signing instructions
```

Build it like any Android project:

```bash
cd <exported> && gradle wrapper --gradle-version 8.7 && ./gradlew :app:assembleDebug
```

The studio verifies as much as it can without a toolchain (file tree, engine
bundle present, `project.json` copied) and reports honestly when the engine
bundle is missing instead of producing a project that cannot compile.

The generated `PlayerActivity` reads `assets/project.json` and resolves every
sprite, model and sound through a `ProjectStore` subclass that copies bundled
files out of the APK's `assets/` on first use — an exported game has no project
folder on device, so nothing is expected in internal storage.

**Why the studio cannot build the APK itself:** compiling Android/Kotlin needs a
JDK, the Android SDK (aapt2, d8, R8) and Gradle — several hundred megabytes that
are not present on a stock phone, and Android forbids executing bundled
executables from app storage on modern versions. Claiming otherwise would be
fake. Two honest options exist: export the project (above), or send it to a build
server you control (below).

## 4. Remote build server contract

Configure the URL on the Build screen. The studio sends exactly this:

```
POST <endpoint>
Content-Type: multipart/form-data; boundary=...
X-Ugse-Variant: debug

field "variant"    = debug | release
field "project"    = <name>.zip   (the exported Gradle project)
```

Expected responses (`application/json`):

```json
{ "status": "ok",     "artifact": "https://…/app-debug.apk", "log": "…gradle output…" }
{ "status": "failed", "error": "What went wrong",             "log": "…gradle output…" }
```

* `2xx` + `status:"ok"` + a non-empty `artifact` URL ⇒ the studio downloads the
  APK and records a successful build.
* Anything else is reported as a failure, with the server's `log` shown verbatim.
* HTTPS is required, except for loopback (`localhost`, `127.0.0.1`, `10.0.2.2`)
  during development.

Minimal reference implementation (Node.js, runs on any CI box with the Android
SDK installed):

```js
// server.js — npm i express multer unzipper
const express = require('express');
const multer = require('multer');
const unzipper = require('unzipper');
const { execFile } = require('child_process');
const fs = require('fs');
const app = express();
const upload = multer({ dest: '/tmp/ugse' });

app.post('/build', upload.single('project'), async (req, res) => {
  const dir = `/tmp/ugse/${Date.now()}`;
  fs.mkdirSync(dir, { recursive: true });
  await fs.createReadStream(req.file.path).pipe(unzipper.Extract({ path: dir })).promise();
  execFile('./gradlew', [':app:assembleDebug'], { cwd: dir, timeout: 15 * 60 * 60 * 1000 },
    (err, stdout, stderr) => {
      if (err) return res.status(500).json({ status: 'failed', error: err.message, log: stdout + stderr });
      const apk = `${dir}/app/build/outputs/apk/debug/app-debug.apk`;
      fs.copyFileSync(apk, `/srv/artifacts/${req.file.filename}.apk`);
      res.json({ status: 'ok', artifact: `https://build.example.com/artifacts/${req.file.filename}.apk`, log: stdout });
    });
});

app.listen(8080);
```

Harden it before exposing it publicly: authenticate callers, cap upload size,
run builds in a disposable container with no host mounts, and serve artifacts
over HTTPS with short-lived URLs.

## 5. Verification without Android tooling

The engine core is Android-free, so it is verified on any JVM:

```bash
tools/bootstrap_toolchain.sh   # JDK + kotlinc into ~/.ugse-toolchain
tools/run_checks.sh            # static audit + 107 behaviour checks, exit 1 on failure
```

This is the same suite `./gradlew :app:testDebugUnitTest` runs.

`tools/run_checks.sh` first runs `tools/audit_sources.py`, a static audit that
reads every Kotlin file and reports unresolved `com.ugse.studio` imports and
named arguments a target does not declare. Because the UI layer needs the
Android SDK, that audit is the only fast feedback available for it: run it alone
with `tools/audit_sources.py` when you only touched Compose code.
