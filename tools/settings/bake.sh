#!/bin/bash
# Run from repo root with a non-minified debug APK and a connected Android device.
set -euo pipefail
: "${ANDROID_HOME:?Set ANDROID_HOME}"
sdk="$ANDROID_HOME"
jar="$sdk/platforms/android-36/android.jar"
tmp=$(mktemp -d)
remote=/data/local/tmp/suka-bake-$$
trap 'adb shell rm -rf "$remote"; rm -rf "$tmp"' EXIT
javac -cp "$jar" -d "$tmp" tools/settings/MenuBake.java
"$sdk/build-tools/37.0.0/d8" --lib "$jar" --output "$tmp/bake.jar" "$tmp/MenuBake.class"
adb shell mkdir -p "$remote/menu" "$remote/original"
adb push "$tmp/bake.jar" app/build/outputs/apk/debug/app-debug.apk "$remote/" >/dev/null
if [ "$#" = 0 ]; then adb push captures/original/. "$remote/original/" >/dev/null; fi
for source in "$@"; do [[ "$source" =~ ^[a-zA-Z0-9._]+:[a-zA-Z0-9_]+:[a-zA-Z0-9_]+$ ]] || exit 1; done
adb shell "cd $remote && CLASSPATH=$remote/bake.jar:$remote/app-debug.apk app_process /system/bin MenuBake $*"
if [ "$#" = 0 ]; then
    adb pull "$remote/menu" "$tmp/"
    mkdir -p captures/baked
    cp "$tmp"/menu/*.png captures/baked/
else
    mkdir -p captures/original
    adb pull "$remote/original/." captures/original/
fi
