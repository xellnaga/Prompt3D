#!/usr/bin/env bash
# Prompt3D 디버그 APK 빌드 스크립트
set -e

export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-arm64}"

GRADLE_BIN="${GRADLE_BIN:-/opt/gradle/gradle-8.7/bin/gradle}"
if [ ! -x "$GRADLE_BIN" ]; then
    GRADLE_BIN="$(command -v gradle)"
fi

cd "$(dirname "$0")"
"$GRADLE_BIN" :app:assembleDebug --no-daemon

APK="app/build/outputs/apk/debug/app-debug.apk"
echo ""
echo "빌드 완료: $(pwd)/$APK"
ls -la "$APK"