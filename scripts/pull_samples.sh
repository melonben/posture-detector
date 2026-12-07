#!/bin/bash
# 拉取坐姿样本到本机，按收集时间建目录
#   ./scripts/pull_samples.sh
set -e
cd "$(dirname "$0")/.."
STAMP=$(date +%Y%m%d_%H%M%S)
DEST="samples/$STAMP"
mkdir -p "$DEST"
adb pull /sdcard/Android/data/com.duoduo.posturecam/files/samples "$DEST/" 2>&1 | tail -2 || true

GOOD=$(ls "$DEST"/samples/good 2>/dev/null | grep -c '\.jpg$' || true)
BAD=$(ls "$DEST"/samples/bad 2>/dev/null | grep -cE '^bad_.*[0-9]\.jpg$' || true)

echo "已拉到 $DEST"
echo "good: ${GOOD} 张    bad: ${BAD} 张（每次提醒连拍 3 张）"
echo
echo "标注方法：编辑 $DEST/samples/index.csv 的 label 列（填 good / bad）。"
echo "  good/  good_<时间>.jpg + _key.jpg（关键点叠加）+ .json（判定依据与关键点）"
echo "  bad/   bad_<第几次提醒>_<时间>.jpg（便于核对是否误报）"
echo
echo "注意：samples/ 已在 .gitignore 中，含孩子画面，切勿提交或上传。"
