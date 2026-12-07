#!/bin/bash
set -e
SDK="${ANDROID_HOME:-${ANDROID_DEV_HOME:-$HOME/android-dev}/sdk}"
BT="$SDK/build-tools/34.0.0"
PLATFORM="$SDK/platforms/android-27/android.jar"
JAVA_HOME="${JAVA_HOME:-$(ls -d "$HOME"/android-dev/jdk-* | head -1)/Contents/Home}"
export JAVA_HOME
cd "$(dirname "$0")"
export PATH="$JAVA_HOME/bin:$PATH"

rm -rf build
mkdir -p build/classes build/dex build/apk/lib/armeabi-v7a build/gen

javac --release 8 -cp "$PLATFORM:libs/tflite.jar:libs/tflite-api.jar" \
  -d build/classes $(find src -name '*.java')

"$BT/d8" --lib "$PLATFORM" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class') libs/tflite.jar libs/tflite-api.jar

"$BT/aapt2" link -o build/base.apk -I "$PLATFORM" \
  --manifest AndroidManifest.xml -A assets -0 wav -0 tflite \
  --min-sdk-version 26 --target-sdk-version 27 --java build/gen

cp build/dex/classes.dex build/apk/
cp libs/libtensorflowlite_jni.so build/apk/lib/armeabi-v7a/
( cd build/apk && zip -q -r ../base.apk classes.dex lib )

"$BT/zipalign" -f 4 build/base.apk build/aligned.apk
mkdir -p keys
KEYSTORE=keys/debug.keystore
if [ ! -f "$KEYSTORE" ]; then
  keytool -genkeypair -keystore "$KEYSTORE" -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --out posturecam.apk build/aligned.apk
ls -lh posturecam.apk
