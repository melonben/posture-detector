# 设备瘦身记录 · 机位 A（2026-12-04）

## 做了什么

1. **自建 App 设为默认桌面**：`com.duoduo.posturecam/.MainActivity` 声明 `HOME`，停用原生 Launcher 与 `smartapp` 的 `BootHomeActivity` 后，按 Home / 重启都直接进入坐姿检测。
2. **停用 42 个包**（`scripts/disabled_after.txt`）：
   - 第三方视频/教育/游戏：芒果、爱奇艺、B 站、抖音、优酷、学而思、作业帮等 18 个；
   - 系统外围：浏览器、相册、菜谱、信息星球、游戏中心、相机、RTC、IoT、导览、屏保等；
   - 语音助手主体：`smartapp`、`alivendor.ags`、`intermediary`、原生 Launcher；
   - 工具/统计：`osupdate`、`networktestsdk`、`emode`、`alira.info`、`linkvisual` 等。
3. **保留系统必需**：`systemui`、`settings`、`packageinstaller`、`providers.*`、`webview`、`inputmethod`、`shell`、`externalstorage`、`mtp`、MTK 基础服务、`com.customos*`、`<device-id-serviceuuid`。
4. **关闭蓝牙**；Wi-Fi 是否关闭见下。
5. 关闭动画、锁屏；加入 `deviceidle` 白名单；停用 OTA（`osupdate`）。

## 验证结果

| 项 | 结果 |
|---|---|
| 重启后默认 Activity | `com.duoduo.posturecam/.MainActivity`（t2，前台） |
| 前台服务 | `CamService` running，通知 id=1 |
| 相机 | 640×480，3.7 fps |
| 可用内存 | **575 MB**（瘦身前 416 MB） |
| 设置 App | 仍可打开；按 Home 回到坐姿检测 |
| 原生桌面/助手 | 已停用；`smartapp`/`children` 不再启动 |

## 回滚

```bash
./scripts/restore_device.sh
adb reboot
```

不会删除系统分区、不卸载系统应用；只是改 `enabled` 状态。

## 注意

- 原生 `pm disable-user` 在这台机器上不可用（ROM 裁剪），所以用了 `IPackageManager` 反射工具；效果一样。
- 停用 `children` 后如果自建 App 崩溃，屏幕可能黑屏，但 adb 仍可用；恢复脚本可救回。
- `osupdate` 已停用：不会自动升级，也不会把改动覆盖；需要升级时先恢复它。
