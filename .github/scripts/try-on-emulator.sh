#!/usr/bin/env bash
# Installs the APK on an emulator, opens the test screen, rotates it, leaves and comes back. Fails on any crash or ANR.
set -euo pipefail

apk=$1
api=$2
app=com.pridefulapps.ads.sample
out=emulator-output
mkdir -p "$out"
# The tool that makes the emulator and the one that starts it must look in the same place.
export ANDROID_AVD_HOME="$HOME/.android/avd"
mkdir -p "$ANDROID_AVD_HOME"

export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$PATH"

image=$(sdkmanager --list 2>/dev/null | grep -oE "system-images;android-$api(\.0)?;google_apis(_ps16k)?;x86_64" | sort -u | head -n 1)
[[ -n "$image" ]] || { echo "There is no emulator image for API $api" >&2; exit 1; }
echo "Image: $image"
yes 2>/dev/null | sdkmanager --install emulator platform-tools "$image" >/dev/null || true
echo no | avdmanager create avd --force --name ci --package "$image" --device pixel_5

emulator -avd ci -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -memory 3072 >"$out/emulator.txt" 2>&1 &
emulator_pid=$!
finish() {
  adb logcat -d >"$out/logcat.txt" 2>/dev/null || true
  kill "$emulator_pid" 2>/dev/null || true
}
trap finish EXIT

for _ in $(seq 1 200); do
  if ! kill -0 "$emulator_pid" 2>/dev/null; then
    echo "The emulator stopped:" >&2
    tail -n 40 "$out/emulator.txt" >&2
    exit 1
  fi
  if [[ "$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
    booted=yes
    break
  fi
  sleep 3
done
[[ "${booted:-}" == yes ]] || { tail -n 40 "$out/emulator.txt" >&2; echo "The emulator did not start in time" >&2; exit 1; }
echo "Android $(adb shell getprop ro.build.version.release | tr -d '\r') is up"
adb shell settings put global window_animation_scale 0
adb shell settings put system accelerometer_rotation 0
adb logcat -c || true

# A picture for people, and the words on the screen for the log.
shot() {
  adb exec-out screencap -p >"$out/$1.png"
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
  echo "--- Screen $1"
  adb shell cat /sdcard/ui.xml 2>/dev/null | grep -oE ' text="[^"]+"' | sed -E 's/^ text="(.*)"$/\1/; s/&#10;/\n/g' || true
}

check() {
  adb logcat -d >"$out/logcat.txt"
  if grep -E "FATAL EXCEPTION|ANR in $app|Fatal signal" "$out/logcat.txt"; then
    grep -A 40 "FATAL EXCEPTION" "$out/logcat.txt" | head -n 80 || true
    echo "The app crashed: $1" >&2
    exit 1
  fi
  adb shell pidof "$app" >/dev/null || { echo "The app is not running: $1" >&2; exit 1; }
  echo "OK: $1"
}

# Taps the middle of the view that shows the given text.
tap() {
  local bounds
  for _ in $(seq 1 20); do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    bounds=$(adb shell cat /sdcard/ui.xml 2>/dev/null | tr '>' '\n' | grep -i "text=\"$1\"" | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | head -n 4 | xargs || true)
    if [[ -n "$bounds" ]]; then
      # shellcheck disable=SC2086
      set -- $bounds
      adb shell input tap $((($1 + $3) / 2)) $((($2 + $4) / 2))
      return 0
    fi
    sleep 3
  done
  shot not-found
  echo "Not on the screen: $1" >&2
  return 1
}

adb install -r "$apk"
adb shell monkey -p "$app" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 5
shot 1-start
tap "Test all ads"
sleep 15
shot 2-test-screen
check "test screen opened"

adb shell settings put system user_rotation 1
sleep 6
shot 3-rotated
check "rotated"
adb shell settings put system user_rotation 0
sleep 4

adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell monkey -p "$app" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 6
shot 4-returned
check "left and came back"
