#!/usr/bin/env bash
# Installs the APK on an emulator, opens the test screen, shows a banner, rotates, leaves and comes back.
# Fails on any crash or ANR, and when the rotation loads the banner again.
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

# Reads the words on the screen into ui.xml. Without a new file the last screen must not pass for this one.
read_screen() {
  for _ in 1 2 3; do
    adb shell rm -f /sdcard/ui.xml
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb shell cat /sdcard/ui.xml >"$out/ui.xml" 2>/dev/null || true
    if grep -q "<node" "$out/ui.xml"; then return 0; fi
    sleep 2
  done
  echo "The screen could not be read" >&2
  return 1
}

# A picture for people, and the words on the screen for the log.
shot() {
  adb exec-out screencap -p >"$out/$1.png"
  read_screen
  echo "--- Screen $1"
  grep -oE ' text="[^"]+"' "$out/ui.xml" | sed -E 's/^ text="(.*)"$/\1/; s/&#10;/\n/g' | tee "$out/$1.txt" || true
}

# How often the app's own log on that screen has the given line.
count() { grep -c "$2" "$out/$1.txt" || true; }

# Looks at the app's own process only. The tool that reads the screen is another one, and on Android 17 it crashes at times.
check() {
  local pid
  adb logcat -d >"$out/logcat.txt"
  if grep -E "Process: $app|ANR in $app|>>> $app" "$out/logcat.txt"; then
    grep -B 2 -A 40 "Process: $app" "$out/logcat.txt" | head -n 80 || true
    echo "The app crashed: $1" >&2
    exit 1
  fi
  pid=$(adb shell pidof "$app" | tr -d '\r' || true)
  [[ -n "$pid" ]] || { echo "The app is not running: $1" >&2; exit 1; }
  [[ "$pid" == "${first_pid:=$pid}" ]] || { echo "The app died and started again: $1" >&2; exit 1; }
  echo "OK: $1"
}

# Taps the middle of the view that shows the given text.
tap() {
  local bounds
  for _ in $(seq 1 20); do
    read_screen || continue
    bounds=$(tr '>' '\n' <"$out/ui.xml" | grep -i "text=\"$1\"" | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | head -n 4 | xargs || true)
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

tap "Show this banner"
sleep 12
shot 3-banner
check "banner asked for"
loads=$(count 3-banner "ads_load: banner")
[[ "$loads" -gt "$(count 2-test-screen "ads_load: banner")" ]] || echo "::warning::Google sent no test banner on API $api, so the rotation proves less"

adb shell settings put system user_rotation 1
sleep 6
shot 4-rotated
check "rotated"
[[ "$(count 3-banner "On screen")" == "$(count 4-rotated "On screen")" ]] || { echo "The banner is gone after the rotation" >&2; exit 1; }
if [[ "$(count 4-rotated "ads_load: banner")" -gt "$loads" ]]; then
  echo "The banner was loaded again after the rotation" >&2
  exit 1
fi
adb shell settings put system user_rotation 0
sleep 4

adb shell input keyevent KEYCODE_HOME
sleep 3
adb shell monkey -p "$app" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 6
shot 5-returned
check "left and came back"
