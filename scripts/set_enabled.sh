#!/bin/bash
# 启用/停用应用（参数化，兼容所有版本）
# 用法：
#   ./scripts/set_enabled.sh 3                 # 用禁用清单文件全部停用
#   ./scripts/set_enabled.sh 0                 # 恢复全部
#   ./scripts/set_enabled.sh 3 com.mgtv.tv     # 只停用指定包
#   DISABLE_LIST=scripts/disabled_s3.txt ./scripts/set_enabled.sh 3
# state: 0=默认启用, 1=启用, 2=禁用(随系统), 3=用户禁用, 4=用户+系统
set -e
HERE="$(cd "$(dirname "$0")/.." && pwd)"
STATE="${1:-3}"; shift || true
TOOL=/data/local/tmp/setenabled.dex

if adb shell 'test -f /data/user/0/com.duoduo.posturecam' 2>/dev/null; then :; fi
if ! adb shell "test -f $TOOL" 2>/dev/null; then
  echo "== 推送 SetEnabled 工具 =="
  ( cd "$HERE" && bash device/tools/build.sh >/dev/null )
  adb push "$HERE/device/tools/build/dex/classes.dex" "$TOOL"
fi

PKGS=("$@")
if [ ${#PKGS[@]} -eq 0 ]; then
  LIST="${DISABLE_LIST:-$HERE/scripts/disabled_list.txt}"
  [ -f "$LIST" ] || { echo "缺少清单 $LIST"; exit 1; }
  mapfile -t PKGS < <(grep -v '^\s*$' "$LIST")
fi

for p in "${PKGS[@]}"; do
  out=$(adb shell "CLASSPATH=$TOOL app_process /system/bin com.duoduo.tool.SetEnabled $p $STATE" 2>&1)
  echo "$p -> $out"
done
