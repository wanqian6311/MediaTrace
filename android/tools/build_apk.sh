#!/usr/bin/env bash
# 不依赖 Gradle / Android Studio，直接用 Android SDK 命令行工具编译并签名 APK。
# 需要：JDK 17+（javac/jar/keytool/java）与 Android SDK（platforms;android-34、build-tools;35.0.0）。
# 用法：ANDROID_HOME=/path/to/Android/Sdk ./tools/build_apk.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LOCALAPPDATA:-$HOME/AppData/Local}/Android/Sdk}}"
BT_VERSION="${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM_VERSION="${PLATFORM_VERSION:-android-34}"
BT="$SDK/build-tools/$BT_VERSION"
ANDROID_JAR="$SDK/platforms/$PLATFORM_VERSION/android.jar"
OUT="$ROOT/build/apk"
DIST="$ROOT/dist"
DIST="$ROOT/dist"
APP_ID="com.mediatrace.mobile"
VERSION_NAME="$(tr -d '\r\n' < "$ROOT/../VERSION" 2>/dev/null || echo 1.0.18)"

if [ ! -f "$ANDROID_JAR" ]; then
  echo "找不到 $ANDROID_JAR" >&2
  echo "请设置 ANDROID_HOME，或在 Android Studio SDK Manager 安装 Android 14 (API 34) 与 Build-Tools 35.0.0" >&2
  exit 1
fi
if [ ! -f "$BT/lib/d8.jar" ]; then
  echo "找不到 $BT/lib/d8.jar，请确认 Build-Tools $BT_VERSION 已安装" >&2
  exit 1
fi

exe() { if [ -x "$1.exe" ]; then echo "$1.exe"; else echo "$1"; fi; }
AAPT2="$(exe "$BT/aapt2")"
ZIPALIGN="$(exe "$BT/zipalign")"
JAVA="java"; JAVAC="javac"; JAR="jar"; KEYTOOL="keytool"
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java.exe" ]; then JAVA="$JAVA_HOME/bin/java.exe"; fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac.exe" ]; then JAVAC="$JAVA_HOME/bin/javac.exe"; fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/jar.exe" ]; then JAR="$JAVA_HOME/bin/jar.exe"; fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/keytool.exe" ]; then KEYTOOL="$JAVA_HOME/bin/keytool.exe"; fi

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST" "$DIST"

echo "[1/7] 编译资源 (aapt2 compile)"
"$AAPT2" compile --dir "$ROOT/app/src/main/res" -o "$OUT/res.zip"

echo "[2/7] 生成资源与清单 (aapt2 link)"
# 源码清单不写 package 属性（供 AGP 8+ 使用 namespace）；这里为 aapt2 注入包名。
sed "s/<manifest /<manifest package=\"$APP_ID\" /" "$ROOT/app/src/main/AndroidManifest.xml" > "$OUT/AndroidManifest.xml"
"$AAPT2" link \
  -o "$OUT/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$OUT/AndroidManifest.xml" \
  -R "$OUT/res.zip" \
  -A "$ROOT/app/src/main/assets" \
  --java "$OUT/gen" \
  --min-sdk-version 26 \
  --target-sdk-version 34 \
  --version-code 1 \
  --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "[3/7] 编译 Java 源码"
# shellcheck disable=SC2046
"$JAVAC" --release 8 -Xlint:-options -encoding UTF-8 -cp "$ANDROID_JAR" -d "$OUT/classes" \
  $(find "$ROOT/app/src/main/java" "$OUT/gen" -name "*.java")

echo "[4/7] 生成 DEX (d8)"
"$JAR" cf "$OUT/classes.jar" -C "$OUT/classes" .
"$JAVA" -Xmx1024m -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --release --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" "$OUT/classes.jar"

echo "[5/7] 打包 APK"
"$JAR" uf "$OUT/base.apk" -C "$OUT/dex" classes.dex
"$ZIPALIGN" -f 4 "$OUT/base.apk" "$OUT/aligned.apk"

echo "[6/7] 签名 APK"
KEYSTORE="${MT_KEYSTORE:-$OUT/debug.keystore}"
if [ ! -f "$KEYSTORE" ]; then
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass android -keypass android \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MediaTrace Debug,O=MediaTrace,C=CN" >/dev/null 2>&1
fi
"$JAVA" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool sign \
  --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
  --ks-key-alias androiddebugkey \
  --out "$DIST/MediaTrace-Android.apk" "$OUT/aligned.apk"

echo "[7/7] 校验签名"
"$JAVA" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool verify --verbose "$DIST/MediaTrace-Android.apk" | head -5
ls -la "$DIST/MediaTrace-Android.apk"
echo "完成：$DIST/MediaTrace-Android.apk"
