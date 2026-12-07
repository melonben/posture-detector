#!/bin/bash
# 恢复设备：重新启用全部应用并把桌面还给原生 Launcher
#   ./scripts/restore_device.sh        # S3
#   ./scripts/restore_device.sh s1l    # S1L
set -e
HERE="$(cd "$(dirname "$0")/.." && pwd)"
MODEL="${1:-s3}"
if [ "$MODEL" = "s1l" ] || [ "$MODEL" = "S1L" ]; then
  LIST="$HERE/scripts/s1l_disabled_after.txt"
  HOME_COMP="<vendor-app>vendor.smartapp/<vendor-app>vendor.launcher.activity.HomeActivity"
else
  LIST="$HERE/scripts/disabled_list.txt"
  HOME_COMP="<vendor-app>vendor.children/<vendor-app>vendor.launcher.activity.AdultHomeActivity"
fi

DISABLE_LIST="$LIST" bash "$HERE/scripts/set_enabled.sh" 0
while read -r p; do
  [ -z "$p" ] && continue
  adb shell cmd package unsuspend --user 0 "$p" >/dev/null 2>&1 || true
done < "$LIST"

adb shell cmd package set-home-activity "$HOME_COMP" || true
adb shell input keyevent KEYCODE_HOME || true
echo "恢复完成，建议重启：adb reboot"
