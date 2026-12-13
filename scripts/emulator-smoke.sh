#!/usr/bin/env bash
# Installs a built APK on a running emulator and checks that it really starts.
#
# Used by .github/workflows/build-apk.yml (inside the emulator action) and usable
# locally when an emulator is up:
#
#   scripts/emulator-smoke.sh app/build/outputs/apk/debug/app-debug.apk
#
# Exit status is 0 only when the app installed, launched and stayed alive without
# logging a fatal exception. Everything it does is echoed to stdout so a failure
# is diagnosable from the CI log.
set -uo pipefail

APK="${1:-}"
PKG="${2:-com.ugse.studio.debug}"
ACTIVITY="${3:-com.ugse.studio.MainActivity}"
LOG="${SMOKE_LOG:-emulator.log}"
WAIT_SECONDS="${WAIT_SECONDS:-30}"

log() { echo "[smoke] $*" | tee -a "$LOG"; }
fail() {
  log "FAIL: $*"
  log "---- logcat (tail) ----"
  adb logcat -d -t 400 >> "$LOG" 2>&1 || true
  tail -n 120 "$LOG" || true
  exit 1
}

: > "$LOG"

if [[ -z "$APK" || ! -f "$APK" ]]; then
  fail "no APK at '${APK:-<empty>}'"
fi
log "APK: $APK ($(du -h "$APK" | cut -f1))"

adb start-server >> "$LOG" 2>&1 || true
log "waiting for the device"
adb wait-for-device >> "$LOG" 2>&1 || fail "no device"
# Wait until the package manager answers; boot_completed alone can be early.
for _ in $(seq 1 60); do
  if adb shell pm list packages > /dev/null 2>&1; then break; fi
  sleep 2
done
adb shell getprop ro.build.version.sdk | tee -a "$LOG"

log "installing"
if ! adb install -r -t "$APK" 2>&1 | tee -a "$LOG" | grep -q "Success"; then
  fail "adb install failed"
fi

# Start from a clean slate so a stale process cannot make the check pass.
adb shell am force-stop "$PKG" >> "$LOG" 2>&1 || true
adb logcat -c >> "$LOG" 2>&1 || true

log "launching $PKG/$ACTIVITY"
adb shell am start -W -n "$PKG/$ACTIVITY" 2>&1 | tee -a "$LOG" | tail -5

# The process must appear and stay alive: a crash-on-launch shows up either as an
# immediate exit or as a FATAL EXCEPTION in the log.
pid=""
for _ in $(seq 1 "$WAIT_SECONDS"); do
  sleep 1
  pid="$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r')"
  [[ -n "$pid" ]] && break
done

if [[ -z "$pid" ]]; then
  fail "the app process never started"
fi
log "running with pid $pid"

# Keep it alive a little longer: a crash during first-frame setup is common.
sleep 10
if [[ -z "$(adb shell pidof "$PKG" 2>/dev/null | tr -d '\r')" ]]; then
  fail "the app died within 10 s of starting"
fi

if adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime.*$PKG" >> "$LOG" 2>&1; then
  fail "a fatal exception was logged"
fi

# Which activity is actually resumed, and a screenshot as evidence.
adb shell dumpsys activity activities 2>/dev/null \
  | grep -E "mResumedActivity|topResumedActivity" | head -3 | tee -a "$LOG"
adb exec-out screencap -p > screenshot.png 2>>"$LOG" || true
log "screenshot: $(du -h screenshot.png 2>/dev/null | cut -f1 || echo 'not captured')"

adb shell am force-stop "$PKG" >> "$LOG" 2>&1 || true
log "OK: launched, stayed alive, no fatal exception"
