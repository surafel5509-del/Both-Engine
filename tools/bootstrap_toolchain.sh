#!/usr/bin/env bash
# Installs a JDK + Kotlin compiler into $UGSE_TOOLCHAIN (default ~/.ugse-toolchain)
# so tools/run_checks.sh can compile and run the engine test suite on a machine
# that has no Android SDK and no Gradle. Idempotent: re-running is a no-op.
#
# Sources (both reachable from this sandbox):
#   * jdk4py wheel on PyPI  -> JDK 25 runtime
#   * kotlin-compiler on npm -> kotlinc 2.x
set -euo pipefail

ROOT="${UGSE_TOOLCHAIN:-$HOME/.ugse-toolchain}"
export JAVA_HOME="$ROOT/jdk"
export KOTLINC="$ROOT/kotlin/bin/kotlinc"

if [[ -x "$JAVA_HOME/bin/java" && -x "$KOTLINC" ]]; then
  echo "toolchain already installed at $ROOT"
  exit 0
fi

mkdir -p "$ROOT/downloads"
cd "$ROOT/downloads"

if [[ ! -x "$JAVA_HOME/bin/java" ]]; then
  echo "==> downloading JDK (jdk4py wheel)"
  python3 -m pip download --no-deps -d . jdk4py >/dev/null
  mkdir -p "$ROOT/jdkpkg"
  python3 -m zipfile -e jdk4py-*.whl "$ROOT/jdkpkg" >/dev/null
  rm -rf "$ROOT/jdk"
  mv "$ROOT/jdkpkg/jdk4py/java-runtime" "$ROOT/jdk"
  chmod -R +x "$ROOT/jdk/bin"
fi

if [[ ! -x "$KOTLINC" ]]; then
  echo "==> downloading Kotlin compiler (npm tarball)"
  npm pack kotlin-compiler@2.4.21 >/dev/null
  rm -rf "$ROOT/kotlin"
  mkdir -p "$ROOT/kotlin"
  tar xzf kotlin-compiler-*.tgz -C "$ROOT/kotlin" --strip-components=1
  chmod -R +x "$ROOT/kotlin/bin"
fi

echo "==> done"
echo "    JAVA_HOME=$JAVA_HOME"
echo "    KOTLINC=$KOTLINC"
