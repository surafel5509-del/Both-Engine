#!/usr/bin/env bash
# Packs the engine runtime sources into app/src/main/assets/player/engine.zip.
#
# The studio's "Generate Android Studio project" action unpacks this bundle so an
# exported game contains the exact engine code that is running in the studio -
# it cannot drift, because the bundle is rebuilt from the same source tree.
#
# Run by Gradle before every build (see the `packageEngineSources` task in
# app/build.gradle.kts) and manually with:  tools/package_engine.sh
set -euo pipefail
cd "$(dirname "$0")/.."

SRC="app/src/main/java/com/ugse/studio"
OUT_DIR="app/src/main/assets/player"
OUT="$OUT_DIR/engine.zip"

mkdir -p "$OUT_DIR"
rm -f "$OUT"

# Only runtime packages are shipped to a game: the editor UI, database and
# ViewModel layers are studio-only.
INCLUDE=(
  "core/Json.kt"
  "core/ProjectCodec.kt"
  "model/Common.kt"
  "model/Project.kt"
  "model/Components.kt"
  "model/ComponentCodec.kt"
  "model/Assets.kt"
  "model/ObjectFactory.kt"
  "engine/Math.kt"
  "engine/World.kt"
  "engine/Physics.kt"
  "engine/gl/GlCore.kt"
  "engine/gl/Shaders.kt"
  "engine/gl/SceneRenderer.kt"
  "engine/android/UgseAudioEngine.kt"
  "engine/android/UgseGlSurfaceView.kt"
  "script/Language.kt"
  "script/Value.kt"
  "script/Interpreter.kt"
  "script/Builtins.kt"
  "script/GraphRuntime.kt"
  "script/GraphCompiler.kt"
  "script/ScriptRuntime.kt"
  "runtime/GameSession.kt"
)

TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

COUNT=0
for rel in "${INCLUDE[@]}"; do
  if [[ ! -f "$SRC/$rel" ]]; then
    echo "missing engine source: $SRC/$rel" >&2
    exit 1
  fi
  mkdir -p "$TMP/com/ugse/studio/$(dirname "$rel")"
  cp "$SRC/$rel" "$TMP/com/ugse/studio/$rel"
  COUNT=$((COUNT + 1))
done

# ProjectStore is needed by the generated player to resolve asset files.
cp "$SRC/core/ProjectStore.kt" "$TMP/com/ugse/studio/core/ProjectStore.kt"
COUNT=$((COUNT + 1))

( cd "$TMP" && zip -qr -X "$OLDPWD/$OUT" . )
echo "packaged $COUNT engine sources -> $OUT ($(du -h "$OUT" | cut -f1))"
