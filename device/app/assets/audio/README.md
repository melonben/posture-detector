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

| 文件 | 用途 |
|---|---|
| `kid.wav` | 头前倾/低头/贴桌 等姿势提醒（孩子录音，约 3 秒） |
| `head_up.wav` `sit_up.wav` `too_close.wav` | 生成的兜底音（Tingting） |
| `stand_up.wav` | 久坐提醒 |
| `praise.wav` | 鼓励 |
