#!/usr/bin/env bash
set -euo pipefail

package=com.wafuv.modrinth
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
scratch="$(mktemp -d)"
signed="$scratch/modrinth-ci-release.apk"
trap 'rm -f -- "$signed"; rmdir -- "$scratch"' EXIT

# Use the CI debug key so the emulator can update the build used by its tests.
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign \
    --ks "${ANDROID_USER_HOME:-$HOME/.android}/debug.keystore" --ks-key-alias androiddebugkey \
    --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
    --out "$signed" "$unsigned"
adb install -r "$signed"
adb shell am force-stop "$package"
adb shell am start -W -n "$package/.MainActivity"

for ((attempt = 0; attempt < 8; attempt++)); do
    if screen="$(adb shell uiautomator dump /sdcard/modrinth-release.xml >/dev/null &&
        adb shell cat /sdcard/modrinth-release.xml)" &&
        grep -q 'package="com.wafuv.modrinth"' <<< "$screen" &&
        grep -q 'text="Discover"' <<< "$screen"; then
        echo 'The minified release APK opened the English Discover screen.'
        exit 0
    fi
    sleep 3
done

adb logcat -d -b crash -t 80
echo 'The minified release APK did not reach the Discover screen.' >&2
exit 1
