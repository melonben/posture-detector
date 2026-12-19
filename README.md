# 智能音箱坐姿检测（端侧离线）

[![Repo](https://img.shields.io/badge/GitHub-melonben%2Fposture-detector-blue?logo=github)](https://github.com/melonben/posture-detector)

把一台 **闲置的带屏智能音箱**（Android 8.1 / MT8167 / 1 GB / root）改造成**只跑儿童坐姿检测**的终端：
前置摄像头侧位拍摄孩子 → 端侧跑 MoveNet → 头/肩/耳/鼻关键点 → 角度与“头-桌面/头-手臂”规则 → 用**孩子自己的录音**提醒。**全程离线，不联网、不上云。**

![端侧架构](assets/architecture_ondevice.png)

---

## 这个仓库给谁用

给任何带 **adb** 能力的 AI 编码助手（DeepSeek Harness、WorkBuddy、Cursor、Claude Code……）或开发者：

> **拉下仓库 → 跑脚本 → 设备变成坐姿检测机**，不需要手动理解每一行代码。

助手只需要读 [`AI_GUIDE.md`](AI_GUIDE.md) 并按里面的任务清单执行；所有命令都是**幂等、可回滚**的。

---

## 当前能力（v1.36）

| 能力 | 状态 |
|---|---|
| 端侧推理（MoveNet Lightning，192×192） | 221 ms / 帧，整机 **3 fps** |
| 检测项 | 头前倾、低头、头贴桌面、头贴近手臂（趴桌）、离座、久坐 |
| 摆位 | **同一张书桌靠上边缘（靠里）、略偏左**，设备转向使镜头**正对孩子侧面 45°**，距离**一臂（0.6–0.8 m）**；屏幕实时预览 480×360 + 骨架 |
| 校准 | 桌面线两点标定 + 坐正 24 帧中位数（3 s 倒计时） |
| 提醒 | 首次持续不良 **5 s** → 提醒；之后**每 20 s** 一次；播放孩子录音 |
| 屏幕 | 人新出现亮 **15 s** 后自然熄屏；**提醒时不亮屏**；无人 1 fps 找人 |
| 误报抑制 | 骨骼大小/位置过滤、连续 9 帧、人声门控、安静模式 5 s + 骨骼 ≥0.8× 基线 |
| 样本采集 | 良好每 60 s 一张；不良按提醒连拍 3 张；`index.csv` 便于标注 |
| 语音 | 使用**孩子本人的录音**（仓库不含，见 [`assets/audio/README.md`](device/app/assets/audio/README.md)，缺失时用合成音兜底） |
| **情绪提醒** | 麦克风检测**持续大声说话**（默认 > −18 dB 或高于底噪 22 dB，持续 1.5 s）→ 播放「爸爸，注意情绪」录音（妈妈录的 3 句，随机播一条；缺失时用合成音）；10 s 冷却（持续大声每 10 s 一次）；自播报期间不检测；调试页有「情绪校准」（安静 3 s → 大声 4 s）并实时显示 dB/阈值 |
| 设备改造 | 默认桌面 = 坐姿检测；停用 42（机位 A）/ 23（机位 B）个应用；Wi-Fi/蓝牙关闭 |

![摆位](assets/placement.png)

---

## 快速开始（3 步）

```bash
# 0) 准备：macOS + Homebrew + adb；设备已 root（adb shell 即 uid=0）
git clone git@github.com:melonben/posture-detector.git && cd posture-detector
brew install android-platform-tools

# 1) 构建环境 + 编译 APK（首次会下载 JDK17 / Android SDK / 模型，约 400 MB）
bash device/setup_env.sh
bash device/app/build.sh                 # 产出 device/app/posturecam.apk

# 2) 一键改造设备
./scripts/slim_device.sh                 # S3
# ./scripts/slim_device.sh s1l           # S1L

# 3) 设备上点「桌面」两点 + 「校准」，开始使用
```

回滚：

```bash
./scripts/restore_device.sh s3   # 或 s1l
adb reboot
```

---

## 目录

```
├── README.md                  ← 你在这里
├── AI_GUIDE.md                ← 给 AI 助手的执行手册（任务清单 + 校验 + 回滚）
├── docs/
│   ├── PLAN.md / PLAN.pdf     ← 完整方案（架构、算法、阈值、排期、风险、实测）
│   ├── DEVICE-A.md            ← 机位 A 实际做什么、坑在哪
│   ├── DEVICE-B.md            ← 机位 B 实际做什么、坑在哪
│   └── CHANGELOG.md           ← v1.0 → v1.36 的每一步变更
├── device/
│   ├── setup_env.sh           ← JDK / SDK / TFLite / 模型 一键准备
│   ├── app/                   ← 坐姿检测 APK 源码（Java，aapt2+javac+d8 构建，无 Gradle）
│   └── tools/                 ← SetEnabled：通过 IPackageManager 启用/停用应用
├── scripts/
│   ├── slim_device.sh         ← 一键瘦身 + 默认桌面
│   ├── restore_device.sh      ← 一键还原
│   ├── set_enabled.sh         ← 底层启停任意包
│   └── pull_samples.sh        ← 拉取标注样本
└── assets/                    ← 架构/摆位/指标图
```

---

## 技术要点

- **推理全在端侧**：MT8167 只有 A35×4 与 1 GB 内存，用离线的 **MoveNet Lightning int8**（4.5 MB），TFLite 2 线程约 220 ms/帧；不依赖任何服务器。
- **侧位只测上半身**：不要求髋部入画；主指标是 `θ头`（耳-肩与铅垂）、`θ低头`（耳-鼻与水平）、`h桌`（头到桌面基准线）、`臂距`（头到手腕/耳-肩）。
- **误报抑制是重点**：无人时背景常被拼成“假骨架”，用骨骼大小（≥0.65× 基线）、位置、连续帧、人声门控共同过滤。
- **可回滚改造**：不改系统分区，只改 `enabled` 状态；`pm disable-user` 在本 ROM 被裁剪，所以用 `IPackageManager` 反射工具。
- **隐私**：APK 不申请 `INTERNET` 权限；样本只存设备本地 `samples/`，不进相册、不联网。

---

## 已知限制

- 45° 斜侧而非纯侧位，夹角精度会被透视压缩削弱，判定以位置类指标（前移/下沉/离桌/臂距）为主。
- 看不见髋部时，“背塌但头抬着”无法识别，只能靠头前倾/离桌/臂距间接反映。
- 孩子趴得极低时关键点会丢，3 fps 下有 1–3 帧“未检测到人”，已做 12 s 容忍。
- 前置摄像头为定焦，机位移动后必须重新标定桌面线 + 校准。
- 目前阈值是实机调出来的，**再标一批样本后可继续优化**（见“样本采集”）。

更多细节见 [`docs/PLAN.md`](docs/PLAN.md)；给 AI 助手的操作手册见 [`AI_GUIDE.md`](AI_GUIDE.md)。

---

## 开发过程（可选阅读）

| 文档 | 内容 |
|---|---|
| [`docs/PLAN.md`](docs/PLAN.md) / [PDF](docs/PLAN.pdf) | 完整技术方案：设备实测、端侧架构、摆位、算法与阈值、瘦身清单、排期与风险 |
| [`docs/DEVICE-A.md`](docs/DEVICE-A.md) | 机位 A 实际停用 42 个包的记录与验证 |
| [`docs/DEVICE-B.md`](docs/DEVICE-B.md) | 机位 B 实际停用 23 个包，以及一个系统组件不能停用的坑 |
| [`scripts/README.md`](scripts/README.md) | 脚本说明与“为什么不用 pm disable-user” |
| [`AI_GUIDE.md`](AI_GUIDE.md) | 给 AI 助手的分步执行清单与故障排查 |
| [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | 从 v1.0 到 v1.36 的版本变更（每一步为什么改） |
| [`docs/COMPLY.md`](docs/COMPLY.md) | 合规与免责：与厂商无关、可回滚改动、隐私与儿童拍摄告知 |

> 这段改造是从“能不能在这台 1 GB 的 MT8167 上跑姿态模型”一路试出来的：先跑通 MoveNet（221 ms/帧），
> 再解决侧位摆位、桌面线标定、误报抑制、屏幕与提醒节奏，最后收敛到现在这套可回滚的方案。

---

## License 与合规

MIT License（见 [`LICENSE`](LICENSE)）。本项目与任何设备厂商无关，仅供个人家庭自用；
改造前请阅读 [`docs/COMPLY.md`](docs/COMPLY.md)（可回滚改动、隐私、儿童拍摄告知）。
