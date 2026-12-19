# AI_GUIDE — 给 AI 编码助手的执行手册

> 面向 DeepSeek Harness / WorkBuddy / Cursor / Claude Code 等任意能执行 shell 的助手。
> 目标：**拉下仓库后，按顺序执行任务，把这台带屏智能音箱变成“只跑坐姿检测”的终端**，全程不需要人工读代码。

---

## 0. 先做健康检查（30 秒）

```bash
pwd && ls                      # 必须在仓库根目录
adb devices -l                  # 应看到一台 device（USB 调试已开）
adb shell 'id'                  # 期望 uid=0(root)
adb shell 'getprop ro.product.model'   # 记录型号，用于选清单
```

| 检查 | 期望 | 不满足时 |
|---|---|---|
| `adb devices` 有设备 | 一行 `device` | 让用户开 USB 调试、换线；**不要**继续改设备 |
| `adb shell id` | `uid=0(root)` | 说明设备未 root，改造会失败；请用户确认 |
| 机型 | 已在 2 台设备验证 | 其它机型：复制一份停用清单再跑，先只装 APK 试用 |

**安全红线**

1. 不要执行 `rm -rf`、不要删系统分区、不要 `pm uninstall` 系统应用。
2. 只改 `enabled` 状态与 `settings`，**任何改动都要能 `./scripts/restore_device.sh` 回滚**。
3. 不要把 `samples/`、`assets/audio/kid.wav`、任何含孩子画面的文件上传到公开仓库。

---

## 1. 任务清单（按顺序，全部幂等）

### T1 · 准备构建环境

```bash
bash device/setup_env.sh
```
- 首次会下载 JDK17、Android SDK（platform 27 / build-tools 34）、TFLite AAR、MoveNet 模型（约 400 MB）。
- 校验：`ls device/app/libs/` 应有 `tflite.jar tflite-api.jar libtensorflowlite_jni.so`；`device/app/assets/models/movenet_lightning.tflite` 存在。

### T2 · 编译 APK

```bash
bash device/app/build.sh
```
- 产物：`device/app/posturecam.apk`（约 6.4 MB）。
- 失败排查：`JAVA_HOME` 未设置、SDK 路径不对（脚本认 `ANDROID_HOME` / `ANDROID_DEV_HOME` / `~/android-dev/sdk`）。

### T3 · 安装 + 授权

```bash
adb install -g -r device/app/posturecam.apk      # -g 必须：本 ROM 的 pm grant 不可用
adb shell cmd package set-home-activity com.duoduo.posturecam/.MainActivity
adb shell am start -n com.duoduo.posturecam/.MainActivity
adb logcat -d -s PostureCam:* | grep -E "camera opened|preview published|UNCALIB" | tail -3
```
- 校验：日志出现 `camera opened id=0 640x480`、`preview published 480x360`、`state=UNCALIB`。

### T4 · 设备瘦身（停用其他应用）

```bash
./scripts/slim_device.sh          # 机位 A
./scripts/slim_device.sh s1l      # 机位 B
```
- 脚本内容：停用清单内的包 → 设默认桌面 → 关屏超时/动画/锁屏 → 关蓝牙/Wi-Fi → 回到桌面。
- 校验：
  ```bash
  adb shell pm list packages -d | wc -l          # S3≈42，S1L≈23
  adb shell cmd package resolve-activity -a android.intent.action.MAIN -c android.intent.category.HOME | grep name=
  # 期望 name=com.duoduo.posturecam.MainActivity
  ```
- **坑**：机位 B 上某个系统 IoT 组件（`<系统-IoT-01>`）**不能停用**（开机弹 Application Error），已从清单剔除。

### T5 · 重启验证

```bash
adb reboot && adb wait-for-device
sleep 60 && adb shell 'dumpsys window | grep mCurrentFocus'
```
- 校验：`mCurrentFocus` 为 `com.duoduo.posturecam/MainActivity`，且
  ```bash
  adb logcat -d -s PostureCam:* | grep -E "state=|camera opened" | tail -3
  ```

### T6 · 首次标定（**需要人**）

> 这一步需要家长/用户在设备前操作，助手不能代替。

1. 设备放在孩子使用的**同一张书桌的靠上边缘（靠里、远离孩子那侧）、略偏左**，把设备整体转向孩子，使**镜头与孩子成 45°**；距离约 **一臂（0.6–0.8 m）**，画面能看到耳、肩、鼻和桌面边缘；
2. 点底部 **「桌面」**，在画面里的桌面边缘点两个点（绿虚线出现）；
3. 让孩子坐正，点 **「校准」**，等待 3 s 倒计时 + 约 7 s，看到 100%；
4. 校验：
   ```bash
   adb shell 'cat /data/data/com.duoduo.posturecam/shared_prefs/posture.xml' | grep calibrated
   # 期望 value="true"；同时应有 head/pitch/dist/scale/fx/arm
   ```

### T7 · 取样本 / 交付

```bash
./scripts/pull_samples.sh       # 拉 good/bad 样本到 samples/<时间戳>/
```
- 校验：`samples/*/samples/index.csv` 存在，`good/` 有 jpg，`bad/` 有 `bad_<序号>_<时间>.jpg`。

### T7.5 · 关于桌面与系统应用

- 停用清单 `scripts/disabled_list.txt` 只列了**已确认可停用的第三方应用**；系统/厂商应用已隐去，需要时在设备上 `adb shell pm list packages` 自行补充。
- 系统桌面组件默认**不改**：App 自己声明了 `HOME`，安装后按 Home / 重启会直接进入坐姿检测。若想连系统桌面一起停用，执行时尚可设置环境变量：
  ```bash
  SYSTEM_HOME=<系统桌面组件>/<Activity> ./scripts/slim_device.sh
  ```

### T8（可选）· 回滚

```bash
./scripts/restore_device.sh s3   # 或 s1l
adb reboot
```

---

## 2. 常见问题 → 处理

| 现象 | 原因 | 处理 |
|---|---|---|
| `pm grant` / `pm disable-user` 报 `unknown command` | ROM 裁剪了 pm | 用 `scripts/set_enabled.sh`（走 `IPackageManager`） |
| 安装报 `signatures do not match` | 换过签名密钥 | `adb uninstall com.duoduo.posturecam` 后重装 |
| 开机黑屏/`Application Error` | 误停了关键系统组件 | 按弹窗里的包名 `./scripts/set_enabled.sh 0 <包名>` 恢复 |
| 屏幕常亮 | 旧版遗留 `KEEP_SCREEN_ON` | 用本仓库最新 APK（v1.36+） |
| 提醒没声音 | 系统媒体流被静音 | 新版启动时自动解除静音并把音量设 70%，看日志 `music muted after=false` |
| 一直“未校准” | 没点「校准」或基线不合格 | 看屏幕提示；基线要求 `θ头≤35° θ低头≤35° h桌≥0.10` |
| 没人也提醒 | 骨骼大小/位置过滤阈值 | 拉 `latest.json` 看 `scale`；真人 `scale≈0.15–0.25`，假骨架 ≈0.02 |
| 坐姿良好却报不好 | 基线过期（挪动机位） | 重新「桌面」+「校准」；`adb logcat | grep "why "` 看每个判据 |

---

## 3. 判定规则速查（v1.36）

| 指标 | 计算 | 阈值 |
|---|---|---|
| `θ头` 头前倾 | 耳–肩连线与铅垂线夹角 | `> max(45°, 基线+15°)` |
| `θ低头` 低头 | 耳–鼻连线与水平线夹角 | `> max(45°, 基线+12°)` |
| `h桌` 头贴桌面 | 头到桌面基准线距离 | `< max(0.10, 基线×0.85)` |
| `臂距` 头贴手臂 | 头→手腕 ÷ 耳-肩 | `< max(1.05, 基线×0.65)` |
| 趴桌 | 耳相对肩前移 + 肩下沉 | 前移超基线 0.12 且下沉 ≥0.10 |

提醒节奏：**首次连续不良 5 s** → 提醒；**之后每 20 s** 一次；连续良好 2 s 退出 BAD；丢点 12 s 内不清计时。

情绪提醒：麦克风检测到**持续 1.5 s 的大声** → 从 `emotion_mom1..3.wav` 随机播一条（妈妈录音，缺失时 `emotion.wav` 合成音），**10 s 冷却**（持续大声每 10 s 提醒一次）；自己的播报期间不检测。**首次使用请校准**：调试页点「情绪校准」→ 安静 3 s → 用平时会提醒的音量大声说 4 s；阈值自动按实测值设定（大声 - 4 dB，且至少高于环境 8 dB），并存本地。调试页显示实时 dB / 阈值 / 情绪次数。

屏幕：人新出现亮 15 s → 自然熄屏；**提醒不亮屏**；无人 1 fps。

---

## 4. 参考

- 完整方案：[`docs/PLAN.md`](docs/PLAN.md)（架构、算法、阈值、排期、风险、实测数据）
- 两台设备实际改动：[`docs/DEVICE-A.md`](docs/DEVICE-A.md) / [`docs/DEVICE-B.md`](docs/DEVICE-B.md)
- 脚本说明：[`scripts/README.md`](scripts/README.md)
