#!/usr/bin/env bash
# Compiles the platform-independent engine core together with the behaviour
# checks and runs them. No Gradle/Android SDK needed: only a JDK and kotlinc.
set -euo pipefail
cd "$(dirname "$0")/.."
export JAVA_HOME="${JAVA_HOME:-$HOME/.ugse-toolchain/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
KOTLINC="${KOTLINC:-$HOME/.ugse-toolchain/kotlin/bin/kotlinc}"
if [[ ! -x "$KOTLINC" ]]; then
  echo "kotlinc not found at $KOTLINC - run tools/bootstrap_toolchain.sh first" >&2
  exit 2
fi
# Static audit first: cheap, and it catches broken imports / renamed parameters
# that only a full Android build would otherwise report.
if [[ -x tools/audit_sources.py ]]; then
  python3 tools/audit_sources.py --quiet \
    || { echo "static audit failed - run tools/audit_sources.py for details" >&2; exit 1; }
fi

OUT="${OUT:-build/checks}"
mkdir -p "$OUT"
"$KOTLINC" \
  app/src/main/java/com/ugse/studio/core/*.kt \
  app/src/main/java/com/ugse/studio/model/*.kt \
  app/src/main/java/com/ugse/studio/engine/*.kt \
  app/src/main/java/com/ugse/studio/script/*.kt \
  app/src/main/java/com/ugse/studio/editor/Templates.kt \
  app/src/main/java/com/ugse/studio/export/GradleProjectExporter.kt \
  app/src/main/java/com/ugse/studio/editor/SampleGames.kt \
  app/src/test/java/com/ugse/studio/TestSupport.kt \
  app/src/test/java/com/ugse/studio/CoreChecks.kt \
  app/src/test/java/com/ugse/studio/EngineUnitTest.kt \
  tools/JUnitStub.kt \
  tools/RunChecks.kt \
  -nowarn -include-runtime -d "$OUT/checks.jar"
# The JUnit test class is compiled too, so a typo in it cannot reach CI unseen;
# RunChecks drives both it and the shared suite.
exec java -jar "$OUT/checks.jar"
