package com.duoduo.posturecam;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;
import java.util.Locale;

/**
 * 情绪提醒：检测“持续大声说话”，而不是识别说话人。
 *
 * - 麦克风 32 ms 一帧，每帧给出能量 dB；大声 = 高于阈值且高于环境底噪。
 * - 支持现场校准：先安静 3 s 测环境底噪，再大声说 4 s 测“大声”的音量，
 *   阈值取“大声实测值 - 4 dB”，并保证高于环境底噪 8 dB。
 * - 持续 1.5 s 才提醒，避免关门/拍桌子/一句短促的惊呼误触发。
 * - 10 s 冷却：持续大声时每 10 s 提醒一次，避免连续唠叨。
 * - 设备自己的播报（坐姿/情绪提醒）会进入麦克风，播报期间及尾音内不检测。
 * - 数据只在内存里做统计，不录音、不落盘。
 */
public class EmotionDetector {
    private static final String TAG = "PostureCam";
    private static final String PREF = "emotion";

    /** 未校准时：绝对阈值，高于它才算“大声”。 */
    private static final float LOUD_ABS_DB = -18f;
    /** 未校准时：相对环境底噪的增量。 */
    private static final float LOUD_RISE_DB = 22f;
    /** 连续大声累计 1.5 s 才触发。 */
    private static final long SUSTAIN_MS = 1500L;
    /** 同一轮提醒之间的冷却。 */
    private static final long COOLDOWN_MS = 10000L;
    private static final float FRAME_MS = 32f;

    // ---- 现场校准 ----
    private static final long CAL_QUIET_MS = 3000L;
    private static final long CAL_LOUD_MS = 4000L;
    private static final float CAL_MIN_RANGE_DB = 10f;   // 大声与环境至少要差 10 dB
    private static final float CAL_THRESHOLD_MARGIN_DB = 4f;
    private static final float CAL_AMBIENT_MARGIN_DB = 8f;
    private static final long CAL_UI_MS = 8000L;

    private final AudioPlayer audio;
    private final SharedPreferences sp;

    private float baseDb = -55f;      // 环境底噪（缓慢更新，只在安静帧上）
    private float loudMs = 0f;
    private long lastAlertAt = -COOLDOWN_MS;
    private long lastLoudAt = 0L;
    private boolean loud = false;

    // 校准结果（持久化）
    private boolean calibrated = false;
    private float calibAbsDb = Float.NaN;
    private float calibAmbientDb = Float.NaN;
    private float calibLoudDb = Float.NaN;

    // 校准过程
    private String calibPhase = "";   // "" / "quiet" / "loud"
    private long calibStartMs = 0L;
    private final float[] calibSamples = new float[512];
    private int calibCount = 0;
    private long calibUiUntil = 0L;

    public EmotionDetector(Context ctx, AudioPlayer audio) {
        this.audio = audio;
        this.sp = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        loadCalibration();
    }

    private void loadCalibration() {
        calibrated = sp.getBoolean("calibrated", false);
        if (calibrated) {
            calibAbsDb = sp.getFloat("threshold", Float.NaN);
            calibAmbientDb = sp.getFloat("ambient", Float.NaN);
            calibLoudDb = sp.getFloat("loud", Float.NaN);
            if (Float.isNaN(calibAbsDb)) calibrated = false;
        }
        if (calibrated) Log.i(TAG, String.format(Locale.US,
                "emotion calibration loaded: ambient=%.0f loud=%.0f threshold=%.0f",
                calibAmbientDb, calibLoudDb, calibAbsDb));
    }

    private static float clampThreshold(float v) {
        return Math.max(LOUD_ABS_DB, v);
    }

    private float currentThreshold() {
        if (calibrated) {
            // 校准时已按环境底噪设过阈值；这里只做“底噪变高时抬高阈值”的保护
            return Math.max(calibAbsDb, baseDb + CAL_AMBIENT_MARGIN_DB);
        }
        return clampThreshold(baseDb + LOUD_RISE_DB);
    }

    public synchronized float thresholdDb() {
        return currentThreshold();
    }

    public synchronized boolean isCalibrated() {
        return calibrated;
    }

    public synchronized void clearCalibration() {
        calibrated = false;
        calibAbsDb = calibAmbientDb = calibLoudDb = Float.NaN;
        sp.edit().clear().apply();
        PostureState.emotionCalib = "";
        PostureState.emotionCalibMsg = "";
    }

    /** 开始现场校准：安静 3 s → 大声 4 s → 自动计算并保存阈值。 */
    public synchronized void startCalibration() {
        calibPhase = "quiet";
        calibStartMs = SystemClock.elapsedRealtime();
        calibCount = 0;
        loudMs = 0f;
        loud = false;
        PostureState.loud = false;
        PostureState.emotionCalib = "quiet";
        PostureState.emotionCalibMsg = "情绪校准（1/2）：请保持安静 3 秒";
        Log.i(TAG, "emotion calibration start");
    }

    private void finishCalibration(float ambient, float loudRef) {
        float threshold = Math.max(ambient + CAL_AMBIENT_MARGIN_DB,
                loudRef - CAL_THRESHOLD_MARGIN_DB);
        calibrated = true;
        calibAbsDb = threshold;
        calibAmbientDb = ambient;
        calibLoudDb = loudRef;
        baseDb = ambient;
        sp.edit().putBoolean("calibrated", true)
                .putFloat("ambient", ambient)
                .putFloat("loud", loudRef)
                .putFloat("threshold", threshold).apply();
        loudMs = 0f;
        lastAlertAt = SystemClock.elapsedRealtime();   // 校准完先冷却一轮，避免马上响
        PostureState.loudThreshold = threshold;
        PostureState.emotionCalib = "done";
        PostureState.emotionCalibMsg = String.format(Locale.US,
                "校准完成：安静 %.0f dB / 大声 %.0f dB / 阈值 %.0f dB",
                ambient, loudRef, threshold);
        calibUiUntil = SystemClock.elapsedRealtime() + CAL_UI_MS;
        Log.i(TAG, String.format(Locale.US,
                "emotion calibration done: ambient=%.0f loud=%.0f threshold=%.0f",
                ambient, loudRef, threshold));
    }

    private void failCalibration(String msg) {
        calibPhase = "";
        calibCount = 0;
        PostureState.emotionCalib = "fail";
        PostureState.emotionCalibMsg = "校准失败：" + msg;
        calibUiUntil = SystemClock.elapsedRealtime() + CAL_UI_MS;
        Log.i(TAG, "emotion calibration fail: " + msg);
    }

    private static float median(float[] a, int n) {
        float[] b = Arrays.copyOf(a, n);
        Arrays.sort(b);
        return b[n / 2];
    }

    private void handleCalibration(float db, long now) {
        if ("quiet".equals(calibPhase)) {
            if (calibCount < calibSamples.length) calibSamples[calibCount++] = db;
            if (now - calibStartMs >= CAL_QUIET_MS) {
                if (calibCount < 10) {
                    failCalibration("没有采集到环境声音，请重试");
                    return;
                }
                float ambient = median(calibSamples, calibCount);
                calibPhase = "loud";
                calibStartMs = now;
                calibCount = 0;
                PostureState.emotionCalib = "loud";
                PostureState.emotionCalibMsg = String.format(Locale.US,
                        "情绪校准（2/2）：现在请用平时会提醒的音量大声说 4 秒（环境 %.0f dB）",
                        ambient);
                calibAmbientDb = ambient;
                Log.i(TAG, String.format(Locale.US, "emotion calibration ambient=%.0f", ambient));
            }
            return;
        }
        if ("loud".equals(calibPhase)) {
            if (calibCount < calibSamples.length) calibSamples[calibCount++] = db;
            if (now - calibStartMs >= CAL_LOUD_MS) {
                float ambient = Float.isNaN(calibAmbientDb) ? baseDb : calibAmbientDb;
                // 只统计真正“大声”的帧
                int n = 0;
                float[] voice = new float[calibCount];
                for (int i = 0; i < calibCount; i++) {
                    if (calibSamples[i] > ambient + 6f) voice[n++] = calibSamples[i];
                }
                if (n < 8) {
                    failCalibration("没有检测到明显的大声，请安静后重试");
                    return;
                }
                float loudRef = median(voice, n);
                if (loudRef - ambient < CAL_MIN_RANGE_DB) {
                    failCalibration(String.format(Locale.US,
                            "大声和环境差别太小（环境 %.0f / 大声 %.0f），请再大声一点",
                            ambient, loudRef));
                    return;
                }
                calibPhase = "";
                calibCount = 0;
                finishCalibration(ambient, loudRef);
            }
            return;
        }
    }

    public synchronized void onFrame(float db, long now) {
        // 自己的播报会被麦克风收回来，必须忽略（含尾音）
        if (audio != null && audio.isGuarded(now)) {
            loudMs = 0f;
            if (loud) {
                loud = false;
                PostureState.loud = false;
            }
            return;
        }

        // 让“完成/失败”提示在屏幕上停留几秒后消失
        if (!PostureState.emotionCalib.isEmpty() && calibPhase.isEmpty() && now > calibUiUntil
                && ("done".equals(PostureState.emotionCalib) || "fail".equals(PostureState.emotionCalib))) {
            PostureState.emotionCalib = "";
            PostureState.emotionCalibMsg = "";
        }

        if (!calibPhase.isEmpty()) {
            handleCalibration(db, now);
            return;
        }

        // 底噪：只在明显安静的帧上缓慢跟踪；正常说话不会把它抬高
        if (db < -38f) {
            baseDb = baseDb * 0.97f + db * 0.03f;
        }

        float thr = currentThreshold();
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
                    "EMOTION ALERT loud db=%.0f base=%.0f thr=%.0f cal=%b",
                    db, baseDb, thr, calibrated));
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
