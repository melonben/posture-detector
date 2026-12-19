package com.duoduo.posturecam;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.os.PowerManager;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.media.SoundPool;
import android.util.Log;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class AudioPlayer {
    private static final String TAG = "PostureCam";
    private final SoundPool pool;
    private final AudioManager am;
    private final PowerManager.WakeLock cpuWake;
    private final Map<String, Integer> ids = new HashMap<>();
    private final Set<Integer> loaded = new HashSet<>();
    /** 妈妈录的几条提醒，每次随机播一条。 */
    private final List<String> momKeys = new ArrayList<>();
    private final Random rnd = new Random();
    private int lastMomIdx = -1;
    private final Handler main = new Handler(Looper.getMainLooper());
    /** 播报期间（含尾音）屏蔽麦克风大声检测，避免把自己的声音当成有人在吼。 */
    private volatile long guardUntil = 0L;

    public AudioPlayer(Context ctx) {
        pool = new SoundPool.Builder().setMaxStreams(1).build();
        am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        cpuWake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "posture:audio");
        pool.setOnLoadCompleteListener((sp, sampleId, status) -> {
            if (status == 0) {
                loaded.add(sampleId);
                Log.i(TAG, "audio loaded sample=" + sampleId);
            } else {
                Log.e(TAG, "audio load fail sample=" + sampleId + " status=" + status);
            }
        });
        try {
            Log.i(TAG, "music muted before=" + am.isStreamMute(AudioManager.STREAM_MUSIC)
                    + " vol=" + am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    + "/" + am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
            am.setStreamMute(AudioManager.STREAM_MUSIC, false);
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (cur < max * 0.7f) {
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * 0.7f), 0);
            }
            Log.i(TAG, "music muted after=" + am.isStreamMute(AudioManager.STREAM_MUSIC)
                    + " vol=" + am.getStreamVolume(AudioManager.STREAM_MUSIC));
        } catch (Throwable t) {
            Log.e(TAG, "unmute fail", t);
        }
        String[] names = {"head_up", "sit_up", "too_close", "stand_up", "praise", "kid", "emotion"};
        for (String n : names) {
            try {
                AssetFileDescriptor afd = ctx.getAssets().openFd("audio/" + n + ".wav");
                int id = pool.load(afd, 1);
                ids.put(n, id);
                afd.close();
                Log.i(TAG, "audio " + n + " id=" + id);
            } catch (Exception e) {
                Log.e(TAG, "load audio " + n, e);
            }
        }
        // 可选：妈妈本人的录音（优先于合成音）
        //   支持 emotion_mom1.wav / emotion_mom2.wav / emotion_mom3.wav，每次随机播一条；
        //   也兼容旧的单个 emotion_mom.wav。
        String[] momNames = {"emotion_mom1", "emotion_mom2", "emotion_mom3", "emotion_mom"};
        for (String n : momNames) {
            try {
                AssetFileDescriptor afd = ctx.getAssets().openFd("audio/" + n + ".wav");
                int id = pool.load(afd, 1);
                ids.put(n, id);
                momKeys.add(n);
                afd.close();
                Log.i(TAG, "audio " + n + " id=" + id);
            } catch (Exception ignored) {
                // 文件不存在：跳过
            }
        }
        Log.i(TAG, "audio mom recordings=" + momKeys.size());
    }

    private void ensureAudio() {
        try {
            int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = am.getStreamVolume(AudioManager.STREAM_MUSIC);
            if (am.isStreamMute(AudioManager.STREAM_MUSIC) || cur == 0) {
                am.setStreamMute(AudioManager.STREAM_MUSIC, false);
                am.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(max * 0.7f), 0);
                Log.i(TAG, "audio restored vol=" + am.getStreamVolume(AudioManager.STREAM_MUSIC));
            }
        } catch (Throwable t) {
            Log.e(TAG, "ensureAudio fail", t);
        }
    }

    public void play(String name) {
        playAttempt(name, 0);
    }

    private void playAttempt(String name, int attempt) {
        ensureAudio();
        String target = name;
        if ("head_up".equals(name) || "sit_up".equals(name) || "too_close".equals(name)) {
            if (ids.containsKey("kid")) target = "kid";
        }
        if ("emotion".equals(name) && !momKeys.isEmpty()) {
            int idx;
            if (momKeys.size() == 1) {
                idx = 0;
            } else {
                do {
                    idx = rnd.nextInt(momKeys.size());
                } while (idx == lastMomIdx);
            }
            lastMomIdx = idx;
            target = momKeys.get(idx);
        }
        Integer id = ids.get(target);
        if (id == null) {
            Log.e(TAG, "audio missing " + target);
            return;
        }
        if (!loaded.contains(id)) {
            if (attempt < 3) {
                Log.i(TAG, "audio not loaded yet, retry " + target);
                main.postDelayed(() -> playAttempt(name, attempt + 1), 400);
            } else {
                Log.e(TAG, "audio never loaded " + target);
            }
            return;
        }
        int streamId = pool.play(id, 0.9f, 0.9f, 1, 0, 1.0f);
        if (streamId != 0) guardUntil = SystemClock.elapsedRealtime() + 5000L;
        Log.i(TAG, "play " + target + " (request " + name + ") stream=" + streamId);
        if (streamId == 0 && attempt < 3) {
            main.postDelayed(() -> playAttempt(name, attempt + 1), 400);
        }
    }

    /** 播报中（含尾音），麦克风侧应忽略声音。 */
    public boolean isGuarded(long now) {
        return now < guardUntil;
    }

    public void release() {
        pool.release();
    }
}
