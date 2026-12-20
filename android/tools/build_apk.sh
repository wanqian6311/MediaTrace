#!/usr/bin/env bash
# 不依赖 Gradle / Android Studio，直接用 Android SDK 命令行工具编译并签名 APK。
# 需要：JDK 17+（javac/jar/keytool/java）与 Android SDK（platforms;android-34、build-tools;35.0.0）。
# 用法：ANDROID_HOME=/path/to/Android/Sdk ./tools/build_apk.sh
# 可选环境变量：
#   VERSION_NAME / VERSION_CODE   覆盖 VERSION 文件中的版本号与自动推导的 versionCode
#   MT_KEYSTORE / MT_KEYSTORE_PASS / MT_KEY_ALIAS / MT_KEY_PASS   使用自定义签名（默认使用仓库内调试签名）
#   BUILD_TOOLS_VERSION / PLATFORM_VERSION   覆盖 SDK 组件版本
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-${LOCALAPPDATA:-$HOME/AppData/Local}/Android/Sdk}}"
BT_VERSION="${BUILD_TOOLS_VERSION:-35.0.0}"
PLATFORM_VERSION="${PLATFORM_VERSION:-android-34}"
BT="$SDK/build-tools/$BT_VERSION"
ANDROID_JAR="$SDK/platforms/$PLATFORM_VERSION/android.jar"
OUT="$ROOT/build/apk"
DIST="$ROOT/dist"
APP_ID="com.mediatrace.mobile"
VERSION_FILE="$ROOT/../VERSION"

if [ -z "${VERSION_NAME:-}" ]; then
  if [ -f "$VERSION_FILE" ]; then
    VERSION_NAME="$(tr -d '\r\n ' < "$VERSION_FILE")"
  else
    VERSION_NAME="1.0.19"
  fi
fi
if [ -z "${VERSION_CODE:-}" ]; then
  # 1.0.19 -> 10019（major*10000 + minor*100 + patch），保证每次发版 versionCode 递增
  VERSION_CODE="$(echo "$VERSION_NAME" | awk -F. '{ printf "%d", ($1 * 10000) + ($2 * 100) + $3 }')"
fi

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
if [ -n "${JAVA_HOME:-}" ]; then
  for tool in java javac jar keytool; do
    if [ -x "$JAVA_HOME/bin/$tool.exe" ]; then
      case "$tool" in
        java) JAVA="$JAVA_HOME/bin/java.exe" ;;
        javac) JAVAC="$JAVA_HOME/bin/javac.exe" ;;
        jar) JAR="$JAVA_HOME/bin/jar.exe" ;;
        keytool) KEYTOOL="$JAVA_HOME/bin/keytool.exe" ;;
      esac
    elif [ -x "$JAVA_HOME/bin/$tool" ]; then
      case "$tool" in
        java) JAVA="$JAVA_HOME/bin/java" ;;
        javac) JAVAC="$JAVA_HOME/bin/javac" ;;
        jar) JAR="$JAVA_HOME/bin/jar" ;;
        keytool) KEYTOOL="$JAVA_HOME/bin/keytool" ;;
      esac
    fi
  done
fi

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$DIST"

echo "[1/7] 编译资源 (aapt2 compile)  versionName=$VERSION_NAME versionCode=$VERSION_CODE"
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
  --version-code "$VERSION_CODE" \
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
KEYSTORE="${MT_KEYSTORE:-$ROOT/keystore/mediatrace-debug.jks}"
KEY_ALIAS="${MT_KEY_ALIAS:-mediatrace}"
KEYSTORE_PASS="${MT_KEYSTORE_PASS:-android}"
KEY_PASS="${MT_KEY_PASS:-$KEYSTORE_PASS}"
if [ ! -f "$KEYSTORE" ]; then
  if [ -n "${MT_KEYSTORE:-}" ]; then
    echo "找不到指定的签名文件：$KEYSTORE" >&2
    exit 1
  fi
  # 仓库内调试签名缺失时临时生成一个（仅用于本地调试）
  KEYSTORE="$OUT/debug.keystore"
  KEY_ALIAS="androiddebugkey"
  KEYSTORE_PASS="android"; KEY_PASS="android"
  "$KEYTOOL" -genkeypair -keystore "$KEYSTORE" -storepass "$KEYSTORE_PASS" -keypass "$KEY_PASS" \
    -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=MediaTrace Debug,O=MediaTrace,C=CN" >/dev/null 2>&1
fi
"$JAVA" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool sign \
  --ks "$KEYSTORE" --ks-pass "pass:$KEYSTORE_PASS" --key-pass "pass:$KEY_PASS" \
  --ks-key-alias "$KEY_ALIAS" \
  --out "$DIST/MediaTrace-Android.apk" "$OUT/aligned.apk"

echo "[7/7] 校验签名"
"$JAVA" -cp "$BT/lib/apksigner.jar" com.android.apksigner.ApkSignerTool verify --verbose "$DIST/MediaTrace-Android.apk" > "$OUT/verify.txt" 2>&1
head -5 "$OUT/verify.txt"
ls -la "$DIST/MediaTrace-Android.apk"
if command -v sha256sum >/dev/null 2>&1; then
  (cd "$DIST" && sha256sum MediaTrace-Android.apk)
elif command -v shasum >/dev/null 2>&1; then
  (cd "$DIST" && shasum -a 256 MediaTrace-Android.apk)
fi
echo "完成：$DIST/MediaTrace-Android.apk"
