#!/usr/bin/env bash
# Emulator smoke test: install native APK, launch, guest flow, artifacts.
# No credentials are embedded. Optional login uses GV_TEST_EMAIL /
# GV_TEST_PASSWORD from GitHub Actions secrets only, and is skipped
# (guest flow) when they are absent.
set -u
PKG="com.gameverse.app.kotlin"
OUT="emulator-artifacts"
mkdir -p "$OUT"
APK="${1:-GameVerse-native-debug.apk}"
MODE="${GV_TEST_MODE:-guest}"

adb wait-for-device
adb shell getprop ro.build.version.sdk | tee "$OUT/sdk.txt"
adb logcat -c || true

echo "Installing $APK"
adb install -r "$APK" | tee "$OUT/install.txt"

shot() { adb exec-out screencap -p > "$OUT/$1.png" || true; }
dump_ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1 || true; }

# Tap centre of first UI node whose text contains $1 (from last dump $2).
tap_text() {
  python3 - "$OUT/$2.xml" "$1" <<'PY' > /tmp/tap_xy.txt
import re, sys
try: xml = open(sys.argv[1], encoding="utf-8", errors="ignore").read()
except Exception: sys.exit(1)
for m in re.finditer(r'text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', xml):
    if sys.argv[2].lower() in m.group(1).lower():
        x=(int(m.group(3))+int(m.group(5)))//2; y=(int(m.group(4))+int(m.group(6)))//2
        print(x, y); break
PY
  if [ -s /tmp/tap_xy.txt ]; then
    read -r X Y < /tmp/tap_xy.txt
    echo "Tapping '$1' at $X,$Y"
    adb shell input tap "$X" "$Y"
    return 0
  fi
  echo "Text '$1' not found on screen"
  return 1
}

echo "Launching MainActivity"
adb shell am start -n "$PKG/com.gameverse.app.MainActivity" | tee "$OUT/launch.txt"
sleep 8   # splash min 4s + welcome
shot 01-welcome; dump_ui 01-welcome

if [ "$MODE" = "login" ] && [ -n "${GV_TEST_EMAIL:-}" ] && [ -n "${GV_TEST_PASSWORD:-}" ]; then
  echo "Login mode: using secrets (values never printed)"
  tap_text "Login" 01-welcome || tap_text "Get Started" 01-welcome || true
  sleep 3; dump_ui 02-login; shot 02-login
  # Tap first editable field, type email, tab, password, submit.
  adb shell input tap 540 900; sleep 1
  adb shell input text "$(printf %s "$GV_TEST_EMAIL" | sed 's/ /%s/g')"; sleep 1
  adb shell input keyevent 61; sleep 1
  adb shell input text "$(printf %s "$GV_TEST_PASSWORD" | sed 's/ /%s/g')"; sleep 1
  dump_ui 03-login-filled
  tap_text "Login" 03-login-filled || adb shell input keyevent 66
  sleep 8
else
  echo "Guest mode (no credentials embedded or required)"
  tap_text "Play as guest" 01-welcome || tap_text "Get Started" 01-welcome || true
  sleep 5; dump_ui 02-after-guest
  tap_text "Play as guest" 02-after-guest || true
  sleep 8
fi
shot 04-home; dump_ui 04-home

# Deep link into a game detail (exported MainActivity route).
if [ -n "${GV_TEST_GAME_ID:-}" ]; then
  adb shell am start -a android.intent.action.VIEW -d "gameverse://game/$GV_TEST_GAME_ID" "$PKG" || true
  sleep 6; shot 05-deeplink; dump_ui 05-deeplink
fi

# GameActivity is exported=false by design, so it cannot be started
# directly via adb; it is reached only in-app after a verified download.
# We verify the app process + foreground activity instead.
adb shell pidof "$PKG" | tee "$OUT/pid.txt" || true
adb shell dumpsys activity activities | grep -E "topResumedActivity|mResumedActivity" | head -5 | tee "$OUT/foreground.txt" || true
adb logcat -d > "$OUT/logcat.txt" || true
adb shell dumpsys package "$PKG" > "$OUT/package.txt" || true

FAIL=0
if ! adb shell pidof "$PKG" >/dev/null 2>&1; then echo "FAIL: app process not running"; FAIL=1; fi
if grep -E "FATAL EXCEPTION|Process: $PKG|signal 11|CRASH:" "$OUT/logcat.txt" >/dev/null; then
  echo "FAIL: crash found in logcat"; grep -E "FATAL EXCEPTION|signal 11|CRASH:" "$OUT/logcat.txt" | head -20; FAIL=1
fi
[ "$FAIL" = 0 ] && echo "PASS: app alive, no crash in logcat"
exit "$FAIL"
