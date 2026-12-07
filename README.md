

[![Repo](https://img.shields.io/badge/GitHub-melonben%2Fposture-detector-blue?logo=github)](https://github.com/melonben/posture-detector)

---

## 开发过程（可选阅读）

| 文档 | 内容 |
|---|---|
| [`docs/PLAN.md`](docs/PLAN.md) / [PDF](docs/PLAN.pdf) | 完整技术方案：设备实测、端侧架构、摆位、算法与阈值、瘦身清单、排期与风险 |
| [`docs/DEVICE-S3.md`](docs/DEVICE-S3.md) | S3 实际停用 42 个包的记录与验证 |
| [`docs/DEVICE-S1L.md`](docs/DEVICE-S1L.md) | S1L 实际停用 23 个包，以及 `<system-iot-01>` 的坑 |
| [`scripts/README.md`](scripts/README.md) | 脚本说明与“为什么不用 pm disable-user” |
| [`AI_GUIDE.md`](AI_GUIDE.md) | 给 AI 助手的分步执行清单与故障排查 |
| [`docs/CHANGELOG.md`](docs/CHANGELOG.md) | 从 v1.0 到 v1.36 的版本变更（每一步为什么改） |

> 这段改造是从“能不能在这台 1 GB 的 MT8167 上跑姿态模型”一路试出来的：先跑通 MoveNet（221 ms/帧），
> 再解决侧位摆位、桌面线标定、误报抑制、屏幕与提醒节奏，最后收敛到现在这套可回滚的方案。