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
  "$ROOT/app/src/main/java/com/mediatrace/mobile/AdBlocker.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/FavoriteSite.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/CastRecord.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/WatchRecord.java" \
  "$ROOT/app/src/main/java/com/mediatrace/mobile/UserData.java" \
  "$ROOT/tests/CoreTests.java"
# 在 android/ 目录下运行，便于测试读取 app/src/main/assets 下的资源文件
cd "$ROOT"
java -cp "$OUT" CoreTests
