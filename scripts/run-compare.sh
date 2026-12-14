#!/usr/bin/env bash
# 12 场景自动对照流水线（F · W15 #40）—— Linux / macOS 入口
# 用法：
#   scripts/run-compare.sh                  # 默认 auto（无 RealEngineAdapter 时输出阻塞版报告）
#   scripts/run-compare.sh reference        # 用 F 的 FakeEngine 自检流水线（不是 B 的验收）
#   DATA_DIR=/path/to/docs/dataset OUT_DIR=/tmp/compare scripts/run-compare.sh auto
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENGINE="${1:-auto}"
OUT_DIR="${OUT_DIR:-$ROOT/backend/target/compare-report}"
ARGS=("--engine" "$ENGINE" "--out" "$OUT_DIR")
if [[ -n "${DATA_DIR:-}" ]]; then
  ARGS+=("--data" "$DATA_DIR")
fi

cd "$ROOT/backend"
rm -f "$OUT_DIR/exit-code.txt"
mvn -q -B -DskipTests test-compile exec:java \
  -Dexec.classpathScope=test \
  -Dexec.mainClass=com.gzhu.admission.testsupport.ScenarioCompareCli \
  "-Dexec.args=${ARGS[*]}" || mvn_exit=$?
# mvn exec:java 会把 System.exit 吞成 1；以 CLI 写出的 exit-code.txt 还原真实退出码
if [[ -f "$OUT_DIR/exit-code.txt" ]]; then
  exit "$(tr -d '[:space:]' < "$OUT_DIR/exit-code.txt")"
fi
exit "${mvn_exit:-0}"
