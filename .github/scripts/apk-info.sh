#!/usr/bin/env bash
# Prints what is really inside an APK, as a Markdown table. Fails when the APK is missing or its signature is broken.
set -euo pipefail

apk=$1
[[ -s "$apk" ]] || { echo "No APK at $apk" >&2; exit 1; }

tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)
badging=$("$tools/aapt2" dump badging "$apk")
field() { sed -nE "s/.*$1'([^']+)'.*/\1/p" <<<"$badging" | head -n 1; }

certificate=$("$tools/apksigner" verify --print-certs "$apk" | sed -nE 's/.*certificate DN: (.*)/\1/p' | head -n 1)
# Native libraries must sit on 16 KB boundaries for newer phones.
"$tools/zipalign" -c -P 16 4 "$apk" >/dev/null

cat <<INFO
### Sample APK

| | |
|---|---|
| File | $(basename "$apk") |
| Application ID | $(field "package: name=") |
| Version name | $(field "versionName=") |
| Version code | $(field "versionCode=") |
| Oldest Android | API $(sed -nE "s/^(minSdkVersion|sdkVersion):'([^']+)'.*/\2/p" <<<"$badging" | head -n 1) |
| Target | API $(field "targetSdkVersion:") |
| Size | $(stat -c %s "$apk" | numfmt --to=iec --suffix=B) |
| Signed by | $certificate |
| 16 KB aligned | yes |
| SHA-256 | $(sha256sum "$apk" | cut -d ' ' -f 1) |

**Permissions**

$(sed -nE "s/^uses-permission: name='([^']+)'.*/- \1/p" <<<"$badging" | sort -u)
INFO
