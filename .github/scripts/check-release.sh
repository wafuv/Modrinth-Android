#!/usr/bin/env bash
set -euo pipefail

package=com.wafuv.modrinth
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
scratch="$(mktemp -d)"
signed="$scratch/modrinth-ci-release.apk"
keystore="$scratch/smoke-test.p12"
trap 'rm -f -- "$signed" "$keystore"; rmdir -- "$scratch"' EXIT

# Sign a temporary copy for this disposable emulator.
keytool -genkeypair -keystore "$keystore" -storetype PKCS12 \
    -alias smoke-test -keyalg RSA -keysize 2048 -validity 2 \
    -dname 'CN=Modrinth Client CI' -storepass android -keypass android
"$ANDROID_HOME/build-tools/36.0.0/apksigner" sign \
    --ks "$keystore" --ks-key-alias smoke-test \
    --ks-pass pass:android --key-pass pass:android --v4-signing-enabled false \
    --out "$signed" "$unsigned"
if adb shell pm path "$package" | grep -q '^package:'; then
    adb uninstall "$package"
fi
adb install "$signed"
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
