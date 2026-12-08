#!/usr/bin/env bash
# 手工构建 SleepKiller.apk：aapt2 -> javac -> d8 -> zipalign -> apksigner，不依赖 Gradle。
# 需要三个环境变量（或用参数覆盖）：
#   JDK          JDK 17 目录（要带 javac）
#   BUILD_TOOLS  Android build-tools 目录（含 aapt2 / d8 / zipalign / apksigner）
#   ANDROID_JAR  任一 platform 的 android.jar（API 30 以上均可）
set -e

ROOT="$(cd "$(dirname "$0")" && pwd)"
JDK="${JDK:?请设置 JDK 环境变量}"
BT="${BUILD_TOOLS:?请设置 BUILD_TOOLS 环境变量}"
AJAR="${ANDROID_JAR:?请设置 ANDROID_JAR 环境变量}"
OUT="$ROOT/build"
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/gen"

export JAVA_HOME="$JDK"
PATH="$JDK/bin:$PATH"

echo "== 1) aapt2 compile"
"$BT/aapt2" compile --dir "$ROOT/res" -o "$OUT/res.zip"

echo "== 2) aapt2 link"
"$BT/aapt2" link -o "$OUT/base.apk" \
  -I "$AJAR" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$OUT/gen" \
  --min-sdk-version 26 --target-sdk-version 30 \
  --version-code 4 --version-name 1.3 \
  "$OUT/res.zip"

echo "== 3) javac"
javac -source 8 -target 8 -encoding UTF-8 -Xlint:-options \
  -classpath "$AJAR" -d "$OUT/classes" \
  $(find "$ROOT/java" "$OUT/gen" -name '*.java')

echo "== 4) d8"
"$BT/d8" --lib "$AJAR" --min-api 26 --output "$OUT" $(find "$OUT/classes" -name '*.class')

echo "== 5) 打包 dex"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
(cd "$OUT" && zip -q -j unsigned.apk classes.dex)

echo "== 6) zipalign"
"$BT/zipalign" -f -p 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

echo "== 7) 签名"
if [ ! -f "$ROOT/debug.keystore" ]; then
  keytool -genkeypair -keystore "$ROOT/debug.keystore" -storepass android -keypass android \
    -alias androiddebugkey -dname "CN=Android Debug,O=Android,C=US" -keyalg RSA -keysize 2048 \
    -validity 10000
fi
"$BT/apksigner" sign --ks "$ROOT/debug.keystore" --ks-pass pass:android --key-pass pass:android \
  --v1-signing-enabled true --v2-signing-enabled true \
  --out "$ROOT/SleepKiller.apk" "$OUT/aligned.apk"

echo "== 完成: $ROOT/SleepKiller.apk"
