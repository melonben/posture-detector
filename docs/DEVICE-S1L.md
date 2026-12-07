# 设备瘦身记录 · S1L（2026-12-05）

## 设备

| 项 | 值 |
|---|---|
| 型号 | `DEVICE_B` |
| 序列号 | `49YPU8DMKV5DAAHY` |
| 系统 | CustomOS 6.1.8-D-20200413.1636，Android 8.1（SDK 27） |
| SoC / 内存 | MT8167 / 1 GB |
| 屏幕 | **1024×600**，160 dpi |
| 相机 | 前置，640×480，rot=0 |
| 权限 | `adb shell` 即 root |

## 已执行

1. 安装 `posturecam.apk`（`adb install -g`）。
2. 设置默认桌面：`cmd package set-home-activity com.duoduo.posturecam/.MainActivity`；停用 `smartapp`（它同时是原生 Launcher）后，Home 直接进入坐姿检测。
3. 停用 **23 个包**（见 `scripts/s1l_disabled_after.txt`）：
   - 第三方：学而思、优酷、优酷儿童、demo、nativeaudio；
   - 系统外围：market、webapps、cook、albums、guide、aicare、rtc、screensaver、osupdate；
   - 视觉相关：`ar.face`、`ar.fireeye2`、`ar.monitor`；
   - 其它：`alira.info`、`linkvisual`、`emode`、蓝牙。
4. **保留**：`systemui`、`settings`、`packageinstaller`、`providers.*`、`webview`、输入法、`shell`、`externalstorage`、MTK 基础服务、`com.customos*`、`<device-id-serviceuuid`。
5. **特别注意**：`<system-iot-01>` 不要停用——停用后开机报 `No such service ComponentName{<system-iot-01>/...ICJobService}`，黑屏弹“Application Error”。已重新启用。
6. 系统设置：`screen_off_timeout=15000`、`stay_on_while_plugged_in=0`、关动画/锁屏、Wi-Fi/蓝牙关闭、`deviceidle` 白名单。

## 验证

| 项 | 结果 |
|---|---|
| 重启后默认 Activity | `com.duoduo.posturecam/.MainActivity` |
| 前台服务 | `CamService` running |
| 相机 | 640×480，rot=0，约 3.5 fps |
| 预览 | 480×360 + 骨架 |
| 可用内存 | 约 **615 MB** |
| 其它应用 | 视频/教育/助手/原生桌面已停用 |
| 恢复 | `./scripts/restore_device.sh s1l` + `adb reboot` |

> 这台设备**还没有校准**：先点「桌面」两点，再让孩子坐正点「校准」。
