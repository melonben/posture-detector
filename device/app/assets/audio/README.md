# 语音提醒（自行准备）

仓库**不包含** `kid.wav`（孩子本人的录音，涉及隐私）。缺少时 App 会退回 Tingting 合成音，仍可正常提醒。

替换方法：

```bash
# 任意录音（m4a/wav/mp3）→ 16 kHz 单声道 WAV
ffmpeg -i 你的录音.m4a -af "highpass=f=80,lowpass=f=7500,loudnorm=I=-16:LRA=7:TP=-1.5" \
  -ar 16000 -ac 1 -c:a pcm_s16le kid.wav
cp kid.wav device/app/assets/audio/
bash device/app/build.sh          # 重新打包
adb install -g -r device/app/posturecam.apk
```

### 妈妈的情绪提醒录音

支持 3 条（`emotion_mom1.wav` ~ `emotion_mom3.wav`），每次随机播一条；都找不到时退回 `emotion.wav` 合成音。也兼容单个 `emotion_mom.wav`。

```bash
ffmpeg -i 妈妈录音1.m4a -af "highpass=f=80,lowpass=f=7500,loudnorm=I=-16:LRA=7:TP=-1.5" \
  -ar 16000 -ac 1 -c:a pcm_s16le emotion_mom1.wav
# 同理转 emotion_mom2.wav / emotion_mom3.wav
cp emotion_mom*.wav device/app/assets/audio/
bash device/app/build.sh && adb install -g -r device/app/posturecam.apk
```

建议每条 2–5 秒，文案是对爸爸说的提醒。

| 文件 | 用途 |
|---|---|
| `kid.wav` | 头前倾/低头/贴桌 等姿势提醒（孩子录音，约 3 秒） |
| `head_up.wav` `sit_up.wav` `too_close.wav` | 生成的兜底音（Tingting） |
| `stand_up.wav` | 久坐提醒 |
| `praise.wav` | 鼓励 |
| `emotion.wav` | **情绪提醒**（默认合成音：「爸爸，注意一下情绪，跟孩子好好说话」）；检测到持续大声时播放 |
| `emotion_mom1.wav` `emotion_mom2.wav` `emotion_mom3.wav` | **可选**：妈妈本人录的 3 句提醒（优先于 `emotion.wav`，每次随机播一条；不入库） |
