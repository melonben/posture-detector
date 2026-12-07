#!/bin/bash
# 一键准备构建环境：JDK 17 + Android SDK（platform 27 / build-tools 34）
# 用法：bash device/setup_env.sh
set -e
PROJ="$(cd "$(dirname "$0")/.." && pwd)"
ROOT="${ANDROID_DEV_HOME:-$HOME/android-dev}"
mkdir -p "$ROOT"
mkdir -p "$PROJ/device/app/assets/models" "$PROJ/device/app/libs"
cd "$ROOT"

if [ ! -d jdk-* ]; then
  echo "== 下载 JDK 17 (Temurin, macOS arm64) =="
  curl -L --fail --retry 3 -o jdk.tar.gz \
    "https://api.adoptium.net/v3/binary/latest/17/ga/mac/aarch64/jdk/hotspot/normal/eclipse"
  tar xzf jdk.tar.gz
fi
export JAVA_HOME="$(ls -d "$ROOT"/jdk-* | head -1)/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"

if [ ! -x sdk/cmdline-tools/latest/bin/sdkmanager ]; then
  echo "== 下载 Android command-line tools =="
  curl -L --fail --retry 3 -o cmdline-tools.zip \
    "https://dl.google.com/android/repository/commandlinetools-mac-11076708_latest.zip"
  mkdir -p sdk/cmdline-tools
  unzip -q -o cmdline-tools.zip -d sdk/cmdline-tools
  mv sdk/cmdline-tools/cmdline-tools sdk/cmdline-tools/latest
fi

if [ ! -d sdk/platforms/android-27 ]; then
  yes | sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root="$ROOT/sdk" --licenses >/dev/null 2>&1 || true
  sdk/cmdline-tools/latest/bin/sdkmanager --sdk_root="$ROOT/sdk" \
    "platforms;android-27" "build-tools;34.0.0" "platform-tools"
fi

if [ ! -f tensorflow-lite-2.14.0.aar ]; then
  echo "== 下载 TFLite AAR 与 MoveNet 模型 =="
  curl -L --fail -o tensorflow-lite-2.14.0.aar \
    "https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite/2.14.0/tensorflow-lite-2.14.0.aar"
  curl -L --fail -o tflite-api.aar \
    "https://repo1.maven.org/maven2/org/tensorflow/tensorflow-lite-api/2.14.0/tensorflow-lite-api-2.14.0.aar"
  curl -L --fail -o movenet_lightning.tflite \
    "https://raw.githubusercontent.com/hlwgy/juejin_movenet/main/tflite/movenet_lightning.tflite"
  mkdir -p libs && unzip -o -q tensorflow-lite-2.14.0.aar classes.jar -d libs/tflite && \
    unzip -o -q tflite-api.aar classes.jar -d libs/tflite-api && \
    unzip -o -q tensorflow-lite-2.14.0.aar 'jni/armeabi-v7a/*' -d libs
  cp libs/tflite/classes.jar "$PROJ/device/app/libs/tflite.jar"
  cp libs/tflite-api/classes.jar "$PROJ/device/app/libs/tflite-api.jar"
  cp libs/jni/armeabi-v7a/libtensorflowlite_jni.so "$PROJ/device/app/libs/"
  cp movenet_lightning.tflite "$PROJ/device/app/assets/models/"
fi
echo "== 环境就绪：$ROOT =="
echo "JAVA_HOME=$JAVA_HOME"
