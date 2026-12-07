#!/bin/bash
# 一键瘦身 + 默认桌面 + 屏幕/网络设置
#   ./scripts/slim_device.sh            # DEVICE_A（旧机）
#   ./scripts/slim_device.sh s1l        # DEVICE_B（新机）
set -e
HERE="$(cd "$(dirname "$0")/.." && pwd)"
cd "$HERE"
MODEL="${1:-s3}"
[ "$MODEL" = "s1l" ] || [ "$MODEL" = "S1L" ] && MODEL=s1l

if [ "$MODEL" = "s1l" ]; then
  LIST="$HERE/scripts/s1l_disabled_after.txt"
  HOME_COMP="<vendor-app>vendor.smartapp/<vendor-app>vendor.launcher.activity.HomeActivity"
else
  LIST="$HERE/scripts/disabled_list.txt"
  HOME_COMP="<vendor-app>vendor.children/<vendor-app>vendor.launcher.activity.AdultHomeActivity"
fi

echo "== [1/5] 停用应用（清单：$LIST）=="
DISABLE_LIST="$LIST" bash "$HERE/scripts/set_enabled.sh" 3

echo "== [2/5] 安装坐姿检测并设为默认桌面 =="
APK="$HERE/device/app/posturecam.apk"
if [ -f "$APK" ]; then
  adb install -g -r "$APK"
else
  echo "未找到 $APK，先执行 device/app/build.sh"
fi
adb shell cmd package set-home-activity com.duoduo.posturecam/.MainActivity || true

echo "== [3/5] 屏幕与电源 =="
adb shell settings put system screen_off_timeout 15000
adb shell settings put global stay_on_while_plugged_in 0

echo "== [4/5] 动画/锁屏/后台白名单 =="
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put system accelerometer_rotation 0
adb shell locksettings set-disabled true || true
adb shell dumpsys deviceidle whitelist +com.duoduo.posturecam || true

echo "== [5/5] 关闭蓝牙/Wi-Fi（坐姿检测离线运行）=="
adb shell svc bluetooth disable || true
adb shell svc wifi disable || true

echo "== 完成。原生桌面：$HOME_COMP =="
echo "== 恢复：scripts/restore_device.sh $MODEL =="
adb shell input keyevent KEYCODE_HOME || true
