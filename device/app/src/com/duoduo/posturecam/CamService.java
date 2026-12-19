package com.duoduo.posturecam;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

public class CamService extends Service implements Camera.PreviewCallback {
    private static final String TAG = "PostureCam";
    public static final String ACTION_CALIBRATE = "com.duoduo.posturecam.CALIBRATE";
    public static final String ACTION_DESK_LINE = "com.duoduo.posturecam.DESK_LINE";
    public static final String ACTION_FORCE_IDLE = "com.duoduo.posturecam.FORCE_IDLE";
    public static final String ACTION_FORCE_WAKE = "com.duoduo.posturecam.FORCE_WAKE";
    public static final String ACTION_TEST_AUDIO = "com.duoduo.posturecam.TEST_AUDIO";
    public static final String ACTION_EMOTION_CAL = "com.duoduo.posturecam.EMOTION_CAL";
    private static final String CHANNEL = "posture";
    private static final long IDLE_MS = 15000L;
    private static final long SCREEN_ON_MS = 15000L;
    private static final float SEEN_CONF = 0.20f;
    private static final float WAKE_CONF = 0.20f;

    private HandlerThread camThread;
    private Handler camHandler;
    private Camera camera;
    private SurfaceTexture surface;
    private int camW = 640, camH = 480, rot = 0;
    private boolean destroyed = false;

    private final ExecutorService proc = Executors.newSingleThreadExecutor();
    private final AtomicBoolean busy = new AtomicBoolean(false);

    private PoseEngine engine;
    private PostureAnalyzer analyzer;
    private AudioPlayer audio;
    private EmotionDetector emotion;
    private SampleSaver samples;
    private VoiceDetector voice;
    private long lastVoiceStart = 0;
    private PowerManager.WakeLock wakeLock;
    private PowerManager.WakeLock screenWake;

    private long lastProc = 0, lastFps = 0, lastDebug = 0, lastStat = 0;
    private long lastSeen = 0;
    private long screenUntil = 0;
    private long screenSince = 0;
    private boolean idle = false;
    private boolean screenOn = false;
    private int wakeHits = 0;
    private int frames = 0;
    private int previewTick = 0;
    private int[] previewPixels;

    public static void start(Context c) {
        Intent i = new Intent(c, CamService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }

    public static void calibrate(Context c) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_CALIBRATE);
        c.startService(i);
    }

    public static void forceIdle(Context c) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_FORCE_IDLE);
        c.startService(i);
    }

    public static void calibrateEmotion(Context c) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_EMOTION_CAL);
        c.startService(i);
    }

    public static void testAudio(Context c) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_TEST_AUDIO);
        c.startService(i);
    }

    public static void forceWake(Context c) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_FORCE_WAKE);
        c.startService(i);
    }

    public static void setDeskLine(Context c, float x1, float y1, float x2, float y2) {
        Intent i = new Intent(c, CamService.class);
        i.setAction(ACTION_DESK_LINE);
        i.putExtra("x1", x1).putExtra("y1", y1).putExtra("x2", x2).putExtra("y2", y2);
        c.startService(i);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createChannel();
        startForeground(1, notification("启动中"));
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "posture:cam");
        wakeLock.acquire();
        screenWake = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP, "posture:screen");
        // 不再常亮：屏幕锁只在检测到人时短暂持有
        try {
            engine = new PoseEngine(this);
        } catch (Throwable t) {
            Log.e(TAG, "model load fail", t);
            stopSelf();
            return;
        }
        analyzer = new PostureAnalyzer(this);
        PreviewBridge.deskLine = analyzer.getDeskLine();
        audio = new AudioPlayer(this);
        emotion = new EmotionDetector(this, audio);
        samples = new SampleSaver(this);
        camThread = new HandlerThread("cam");
        camThread.start();
        camHandler = new Handler(camThread.getLooper());
        camHandler.post(this::openCamera);
        PostureState.running = true;
        Log.i(TAG, "service started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && analyzer != null) {
            if (ACTION_CALIBRATE.equals(intent.getAction())) {
                analyzer.startCalibration();
                updateNotification("校准中：请坐正");
                Log.i(TAG, "calibrate requested");
            } else if (ACTION_FORCE_IDLE.equals(intent.getAction())) {
                enterIdle();
            } else if (ACTION_EMOTION_CAL.equals(intent.getAction())) {
                if (emotion != null) emotion.startCalibration();
            } else if (ACTION_TEST_AUDIO.equals(intent.getAction())) {
                audio.play("head_up");
            } else if (ACTION_FORCE_WAKE.equals(intent.getAction())) {
                wakeScreen(SystemClock.elapsedRealtime(), true);
            } else if (ACTION_DESK_LINE.equals(intent.getAction())) {
                float x1 = intent.getFloatExtra("x1", 0f);
                float y1 = intent.getFloatExtra("y1", 0f);
                float x2 = intent.getFloatExtra("x2", 1f);
                float y2 = intent.getFloatExtra("y2", 0f);
                analyzer.setDeskLine(x1, y1, x2, y2);
                PreviewBridge.deskLine = new float[]{x1, y1, x2, y2};
                updateNotification("桌面已标定，请坐正后校准");
                Log.i(TAG, "desk line set");
            }
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void openCamera() {
        if (destroyed) return;
        releaseCamera();
        try {
            int id = findFront();
            Camera c = Camera.open(id);
            Camera.Parameters p = c.getParameters();
            Camera.Size size = chooseSize(p.getSupportedPreviewSizes(), 640, 480);
            p.setPreviewSize(size.width, size.height);
            p.setPreviewFormat(ImageFormat.NV21);
            try {
                List<int[]> ranges = p.getSupportedPreviewFpsRange();
                int[] best = null;
                for (int[] r : ranges) {
                    if (r[1] <= 20000 && r[0] >= 5000) {
                        if (best == null || r[1] < best[1]) best = r;
                    }
                }
                if (best != null) p.setPreviewFpsRange(best[0], best[1]);
            } catch (Throwable ignored) {
            }
            c.setParameters(p);

            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(id, info);
            rot = info.orientation;
            camW = size.width;
            camH = size.height;

            surface = new SurfaceTexture(10);
            surface.setDefaultBufferSize(camW, camH);
            c.setPreviewTexture(surface);
            c.setPreviewCallbackWithBuffer(this);
            int bufSize = camW * camH * ImageFormat.getBitsPerPixel(ImageFormat.NV21) / 8;
            c.addCallbackBuffer(new byte[bufSize]);
            c.addCallbackBuffer(new byte[bufSize]);
            c.startPreview();
            camera = c;
            Log.i(TAG, "camera opened id=" + id + " " + camW + "x" + camH
                    + " rot=" + rot + " buf=" + bufSize);
            updateNotification("运行中 " + camW + "x" + camH);
        } catch (Throwable t) {
            Log.e(TAG, "open camera fail", t);
            releaseCamera();
            if (!destroyed && camHandler != null) camHandler.postDelayed(this::openCamera, 3000);
        }
    }

    private int findFront() {
        int n = Camera.getNumberOfCameras();
        for (int i = 0; i < n; i++) {
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(i, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) return i;
        }
        return 0;
    }

    private Camera.Size chooseSize(List<Camera.Size> sizes, int tw, int th) {
        Camera.Size best = null;
        long bestDiff = Long.MAX_VALUE;
        for (Camera.Size s : sizes) {
            if (s.width == tw && s.height == th) return s;
            long diff = Math.abs((long) s.width * s.height - (long) tw * th);
            if (s.width <= 1280 && diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }
        return best != null ? best : sizes.get(0);
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera cam) {
        if (data == null) return;
        final long now = SystemClock.elapsedRealtime();
        if (cam != null) cam.addCallbackBuffer(data);
        // 注意：熄屏时也要保持较高帧率，否则相机可能在低帧率下停止出帧
        if (now - lastProc < (screenOn || PostureState.activityVisible ? 150 : 300)) return;
        if (!busy.compareAndSet(false, true)) return;
        final byte[] copy = data.clone();
        lastProc = now;
        final int w = camW, h = camH, r = rot;
        proc.execute(() -> process(copy, w, h, r, now));
    }

    private void process(byte[] nv21, int w, int h, int r, long now) {
        try {
            Pose pose = engine.detect(nv21, w, h, r);
            PostureAnalyzer.Result res = analyzer.update(pose, SystemClock.elapsedRealtime());
            if (res.prompt != null) {
                startVoiceIfNeeded(now);
                // 提醒时不再点亮屏幕，只播放语音
                audio.play(res.prompt);
                updateNotification("提醒：" + res.prompt);
                Log.i(TAG, "ALERT " + res.prompt + " head=" + res.head
                        + " pitch=" + res.pitch + " dist=" + res.dist);
            }
            frames++;
            if (now - lastFps >= 1000) {
                PostureState.fps = frames * 1000f / Math.max(1, now - lastFps);
                frames = 0;
                lastFps = now;
            }
            boolean visible = PostureState.activityVisible;
            // 只要界面在前台、预览在刷新（有人），就按 15 s 周期重新点亮
            boolean previewFresh = visible && (now - PostureState.previewAt) < 2000;
            // 熄灭状态下出现人 → 点亮一次
            float presence = Math.max(res.conf, res.coreConf);
            if (presence >= WAKE_CONF && screenWake != null && !screenWake.isHeld()
                    && now - lastSeen > 5000) {
                // 屏幕已熄灭且“人刚出现”（5 s 内之前没看到人）→ 点亮 15 s
                if (++wakeHits >= 2) {
                    wakeHits = 0;
                    wakeScreen(now, false);
                }
            } else if (presence >= WAKE_CONF) {
                wakeHits = 0;
            }
            if (presence >= WAKE_CONF) lastSeen = now;
            // 方案 B 调试日志
            if (screenWake != null && screenWake.isHeld() && now >= screenUntil) {
                releaseScreen();
            }
            startVoiceIfNeeded(now);
            stopVoiceIfIdle(now);
            if (voice != null && !voice.isAlive()) {
                voice = null;
            }
            // 调试日志：屏幕状态
            if (now - lastStat > 2000 && screenWake != null) {
                Log.i(TAG, String.format(java.util.Locale.US,
                        "screen held=%b core=%.2f avg=%.2f lastSeen=%.1fs idle=%b",
                        screenWake.isHeld(), res.coreConf, pose.conf, (now - lastSeen) / 1000f, idle));
            }
            PostureState.lastFrameMs = System.currentTimeMillis();
            PreviewBridge.pose = pose;
            PreviewBridge.poseMs = SystemClock.elapsedRealtime();
            if (PreviewBridge.active && (previewTick++ & 1) == 0) {
                try {
                    publishPreview(nv21, w, h, r);
                } catch (Throwable t) {
                    Log.e(TAG, "preview fail", t);
                }
            }
            if (now - lastStat > 2000) {
                lastStat = now;
                Log.i(TAG, String.format(java.util.Locale.US,
                        "state=%s avg=%.2f core=%.2f head=%.1f pitch=%.1f dist=%.2f lean=%.2f sink=%.2f scale=%.2f bad=%.1fs streak=%d fps=%.1f",
                        PostureState.state, pose.conf, res.conf, res.head, res.pitch, res.dist, res.lean, res.sink, res.scale, PostureState.badMs / 1000f, res.streak, PostureState.fps));
            }
            if (samples != null) samples.onFrame(this, nv21, w, h, r, pose, res, now);
            if (now - lastDebug > 30000) {
                lastDebug = now;
                DebugSaver.save(this, nv21, w, h, r, pose, res);
            }
        } catch (Throwable t) {
            Log.e(TAG, "process fail", t);
        } finally {
            busy.set(false);
        }
    }

    private void enterIdle() {
        idle = true;
        wakeHits = 0;
        PostureState.idle = true;
        lastProc = 0;
        updateNotification("无人，低帧率待机（1 fps）");
        Log.i(TAG, "no person for " + IDLE_MS / 1000 + "s: fps -> 1");
    }

    /** 麦克风按需开启：播报/有声音的时段才启动，空闲 20 s 后自行退出，避免一直占麦 */
    private void startVoiceIfNeeded(long now) {
        if (voice != null) {
            if (voice.isAlive()) {
                lastVoiceStart = now;
                return;
            }
            voice = null;
        }
        if (now - lastVoiceStart < 3000) return;
        try {
            voice = new VoiceDetector(analyzer, emotion);
            voice.start();
            lastVoiceStart = now;
            Log.i(TAG, "voice detector started (on demand)");
        } catch (Throwable t) {
            Log.e(TAG, "voice start fail", t);
        }
    }

    private void stopVoiceIfIdle(long now) {
        // 麦克风常开（AudioRecord 在熄屏时不会点亮屏幕），避免反复启停导致 HAL 锁泄漏
    }

    private void wakeScreen(long now, boolean reopen) {
        try {
            if (screenWake == null) screenWake = newScreenWake();
            if (!screenWake.isHeld()) {
                screenWake.acquire();
                screenSince = now;
                Log.i(TAG, "screen ON (person present)");
            } else if (reopen) {
                screenWake.release();
                screenWake.acquire();
                screenSince = now;
                Log.i(TAG, "screen re-ON after 15s (lock re-acquired)");
            }
            screenUntil = now + SCREEN_ON_MS;
            idle = false;
            PostureState.idle = false;
            lastProc = 0;
        } catch (Throwable t) {
            Log.e(TAG, "wake screen fail", t);
        }
    }

    private PowerManager.WakeLock newScreenWake() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                | PowerManager.ACQUIRE_CAUSES_WAKEUP, "posture:screen");
    }

    private void releaseScreen() {
        try {
            if (screenWake != null && screenWake.isHeld()) screenWake.release();
            screenOn = false;
            screenUntil = 0;
            screenSince = 0;
            Log.i(TAG, "timed screen lock released after 15s");
        } catch (Throwable t) {
            Log.e(TAG, "release screen fail", t);
        }
    }

    private void publishPreview(byte[] nv21, int w, int h, int rot) {
        int pw = (rot % 180 == 0) ? 480 : 360;
        int ph = (rot % 180 == 0) ? 360 : 480;
        if (previewPixels == null || previewPixels.length != pw * ph) {
            previewPixels = new int[pw * ph];
        }
        int uw = (rot % 180 == 0) ? w : h;
        int uh = (rot % 180 == 0) ? h : w;
        int uvOff = w * h;
        int hw = w >> 1;
        for (int y = 0; y < ph; y++) {
            float uy = (y + 0.5f) * uh / ph;
            int row = y * pw;
            for (int x = 0; x < pw; x++) {
                float ux = (x + 0.5f) * uw / pw;
                int sx, sy;
                switch (rot) {
                    case 90:  sx = (int) uy; sy = (int) (h - 1 - ux); break;
                    case 180: sx = (int) (w - 1 - ux); sy = (int) (h - 1 - uy); break;
                    case 270: sx = (int) (w - 1 - uy); sy = (int) ux; break;
                    default:  sx = (int) ux; sy = (int) uy; break;
                }
                if (sx < 0) sx = 0; else if (sx >= w) sx = w - 1;
                if (sy < 0) sy = 0; else if (sy >= h) sy = h - 1;
                int yv = nv21[sy * w + sx] & 0xff;
                int uvp = uvOff + (sy >> 1) * hw + (sx >> 1);
                int v = nv21[uvp] & 0xff;
                int u = nv21[uvp + 1] & 0xff;
                int r = yv + (int) (1.402f * (v - 128));
                int g = yv - (int) (0.344136f * (u - 128) + 0.714136f * (v - 128));
                int b = yv + (int) (1.772f * (u - 128));
                if (r < 0) r = 0; else if (r > 255) r = 255;
                if (g < 0) g = 0; else if (g > 255) g = 255;
                if (b < 0) b = 0; else if (b > 255) b = 255;
                previewPixels[row + x] = 0xff000000 | (r << 16) | (g << 8) | b;
            }
        }
        Bitmap bm = Bitmap.createBitmap(pw, ph, Bitmap.Config.ARGB_8888);
        bm.setPixels(previewPixels, 0, pw, 0, 0, pw, ph);
        PreviewBridge.bitmap = bm;
        PreviewBridge.seq++;
        if (PreviewBridge.seq == 1) {
            Log.i(TAG, "preview published " + pw + "x" + ph);
        }
    }

    private void releaseCamera() {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
            } catch (Throwable ignored) {
            }
            try {
                camera.release();
            } catch (Throwable ignored) {
            }
            camera = null;
        }
        if (surface != null) {
            try {
                surface.release();
            } catch (Throwable ignored) {
            }
            surface = null;
        }
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        releaseCamera();
        if (camThread != null) camThread.quitSafely();
        proc.shutdownNow();
        if (voice != null) voice.shutdown();
        if (audio != null) audio.release();
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        releaseScreen();
        PostureState.running = false;
        super.onDestroy();
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel(CHANNEL, "坐姿检测",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("坐姿检测前台服务");
            nm.createNotificationChannel(ch);
        }
    }

    private Notification notification(String text) {
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);
        return b.setContentTitle("坐姿检测")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setOngoing(true)
                .build();
    }

    private void updateNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.notify(1, notification(text));
        } catch (Throwable ignored) {
        }
    }
}
