package com.duoduo.posturecam;

import android.os.SystemClock;
import android.util.Log;

import java.util.Locale;

/**
 * 情绪提醒：检测“持续大声说话”，而不是识别说话人。
 *
 * - 麦克风 32 ms 一帧，每帧给出能量 dB；大声 = 高于绝对阈值且高于环境底噪一定幅度。
 * - 持续 1.5 s 才提醒，避免关门/拍桌子/一句短促的惊呼误触发。
 * - 60 s 冷却，避免连续唠叨。
 * - 设备自己的播报（坐姿/情绪提醒）会进入麦克风，播报期间及尾音内不检测。
 * - 数据只在内存里做统计，不录音、不落盘。
 */
public class EmotionDetector {
    private static final String TAG = "PostureCam";

    /** 绝对阈值：高于它才算“大声”（dBFS，0 = 满刻度）。现场按屏幕上的实时 dB 调整。 */
    private static final float LOUD_ABS_DB = -18f;
    /** 相对环境底噪的增量：至少比安静时高这么多。 */
    private static final float LOUD_RISE_DB = 22f;
    /** 连续大声累计 1.5 s 才触发。 */
    private static final long SUSTAIN_MS = 1500L;
    /** 同一轮提醒之间的冷却。 */
    private static final long COOLDOWN_MS = 60000L;
    private static final float FRAME_MS = 32f;

    private final AudioPlayer audio;

    private float baseDb = -55f;      // 环境底噪（缓慢更新，只在安静帧上）
    private float loudMs = 0f;
    private long lastAlertAt = -COOLDOWN_MS;
    private long lastLoudAt = 0L;
    private boolean loud = false;

    public EmotionDetector(AudioPlayer audio) {
        this.audio = audio;
    }

    private static float clampThreshold(float v) {
        return Math.max(LOUD_ABS_DB, v);
    }

    public synchronized float thresholdDb() {
        return clampThreshold(baseDb + LOUD_RISE_DB);
    }

    public synchronized void onFrame(float db, long now) {
        // 自己播报的声音会被麦克风收回来，必须忽略（含尾音）
        if (audio != null && audio.isGuarded(now)) {
            loudMs = 0f;
            if (loud) {
                loud = false;
                PostureState.loud = false;
            }
            return;
        }

        // 底噪：只在明显安静的帧上缓慢跟踪；正常说话不会把它抬高
        if (db < -38f) {
            baseDb = baseDb * 0.97f + db * 0.03f;
        }

        float thr = clampThreshold(baseDb + LOUD_RISE_DB);
        // 上限 -3 dB：避免削波/设备故障时一直触发
        boolean loudNow = db > thr && db < -3f;
        if (loudNow) {
            loudMs += FRAME_MS;
            lastLoudAt = now;
        } else {
            loudMs = Math.max(0f, loudMs - FRAME_MS * 0.5f);
        }
        loud = loudNow;
        PostureState.loud = loud;
        PostureState.loudThreshold = thr;

        if (loudMs >= SUSTAIN_MS && now - lastAlertAt >= COOLDOWN_MS) {
            lastAlertAt = now;
            loudMs = 0f;
            PostureState.emotionAlerts++;
            PostureState.emotionAt = System.currentTimeMillis();
            PostureState.lastEmotionDb = db;
            Log.i(TAG, String.format(Locale.US,
                    "EMOTION ALERT loud db=%.0f base=%.0f thr=%.0f", db, baseDb, thr));
            if (audio != null) audio.play("emotion");
        }
    }

    public synchronized boolean isLoud() {
        return loud;
    }

    public synchronized long lastLoudAt() {
        return lastLoudAt;
    }
}
