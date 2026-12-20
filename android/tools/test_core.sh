#!/usr/bin/env bash
# 在桌面 JVM 上运行核心库单元测试（不需要 Android SDK）。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/build/test"
rm -rf "$OUT"
mkdir -p "$OUT"
javac -encoding UTF-8 -d "$OUT" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/MediaCore.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/DlnaCore.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/MediaProbe.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/DlnaDevice.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/MediaItem.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/MediaStore.java" \
  "$ROOT/tests/CoreTests.java"
java -cp "$OUT" CoreTests
