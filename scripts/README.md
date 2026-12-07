# scripts — 设备控制脚本

所有脚本都只做“可回滚”的改动（改 `enabled` 状态、改系统设置），**不删除系统分区、不卸载系统应用**。

| 脚本 | 作用 | 用法 |
|---|---|---|
| `slim_device.sh` | 一键瘦身：停用第三方/助手/外围应用、安装坐姿检测、设为默认桌面、关动画/锁屏/蓝牙/Wi-Fi | `./scripts/slim_device.sh`（S3）`./scripts/slim_device.sh s1l`（S1L） |
| `restore_device.sh` | 一键还原：全部重新启用、桌面还给原生 Launcher | `./scripts/restore_device.sh [s3\|s1l]` |
| `set_enabled.sh` | 底层：启用/停用任意包 | `./scripts/set_enabled.sh 3 com.mgtv.tv` |
| `pull_samples.sh` | 拉取坐姿样本（good/bad + index.csv）到本机 | `./scripts/pull_samples.sh` |

## 设备识别

脚本通过 `adb` 与设备通讯，不依赖具体机器名；型号不同只需换清单：

```
scripts/disabled_list.txt          ← S3（DEVICE_A）停用清单
scripts/s1l_disabled_after.txt     ← S1L（DEVICE_B）停用清单
```

## 为什么不用 `pm disable-user`

这两台 CustomOS 的 `/system/bin/pm` 被裁剪，`pm disable-user` / `pm grant` 会报 `unknown command`。
脚本改用 `app_process` 直接调用 `IPackageManager.setApplicationEnabledSetting`（root shell），
效果与 `pm disable-user` 相同：

```bash
CLASSPATH=/data/local/tmp/setenabled.dex \
  app_process /system/bin com.duoduo.tool.SetEnabled <package> <state>
# state: 0=默认/启用, 1=启用, 2=随系统禁用, 3=用户禁用, 4=用户+系统
```

`SetEnabled` 源码在 `device/tools/src/com/duoduo/tool/SetEnabled.java`，`device/tools/build.sh` 编译。

## 已知坑

- **S1L 上 `<system-iot-01>` 不能停用**：停用后开机弹 `Application Error`（`No such service ...ICJobService`），已从清单里排除。
- **`pm grant` 不可用**：装 APK 时用 `adb install -g` 一次性授予 CAMERA / RECORD_AUDIO。
- **首次上电需点一次「桌面」+「校准」**：否则不提醒（故意设计，避免错误基线）。
