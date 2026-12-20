#!/usr/bin/env bash
# 在桌面 Node 环境验证鸿蒙核心 ArkTS 模块：
#   1. 把 entry/src/main/ets/core/*.ets 复制为 .ts（ArkTS 语法是 TypeScript 子集）
#   2. 用 tsc 严格模式类型检查全部核心模块
#   3. 编译 MediaCore / DlnaCore / MediaStore 到 CommonJS 并运行 core_tests.js
# 需要：Node.js 18+ 与 npm（首次运行会安装 typescript 开发依赖）。
set -euo pipefail

DIR="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$DIR/.." && pwd)"
cd "$DIR"

if [ ! -d node_modules/typescript ]; then
  npm install --no-audit --no-fund --silent
fi

rm -rf build
mkdir -p build/src/core build/out/node_modules/@kit.ArkTS
for f in "$ROOT"/entry/src/main/ets/core/*.ets; do
  cp "$f" "build/src/core/$(basename "${f%.ets}").ts"
done
cp "$DIR/shims/kit-arkts.js" build/out/node_modules/@kit.ArkTS/index.js

echo "[1/3] TypeScript 严格类型检查 (core/*.ets)"
npx tsc -p tsconfig.check.json

echo "[2/3] 编译核心模块到 build/out"
npx tsc -p tsconfig.build.json

echo "[3/3] 运行核心行为测试"
node core_tests.js
