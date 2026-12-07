#!/bin/bash
# 构建 SetEnabled 工具（向 Android 直接调用 IPackageManager）
set -e
SDK="${ANDROID_HOME:-${ANDROID_DEV_HOME:-$HOME/android-dev}/sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-27/android.jar"
JAVA_HOME="${JAVA_HOME:-$(ls -d "${ANDROID_DEV_HOME:-$HOME/android-dev}"/jdk-* 2>/dev/null | head -1)/Contents/Home}"
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes build/dex
javac --release 8 -cp "$PLATFORM" -d build/classes $(find src -name '*.java')
"$BT/d8" --lib "$PLATFORM" --min-api 26 --output build/dex $(find build/classes -name '*.class')
echo "生成 device/tools/build/dex/classes.dex"
