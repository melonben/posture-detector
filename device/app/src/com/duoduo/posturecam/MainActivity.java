package com.duoduo.posturecam;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private static final int REQ_CAM = 10;
    private ImageView image;
    private PoseOverlayView overlay;
    private TextView status;
    private TextView hint;
    private LinearLayout bar;
    private long lastSeq = -1;

    private boolean deskMode = false;
    private float[] firstTap;

    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            updatePreview();
            ui.postDelayed(this, 150);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN,
                android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int barH = dp(76);
        int maxH = dm.heightPixels - barH - dp(4);
        int maxW = dm.widthPixels - dp(8);
        int ph = maxH;
        int pw = ph * 4 / 3;
        if (pw > maxW) {
            pw = maxW;
            ph = pw * 3 / 4;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        FrameLayout box = new FrameLayout(this);
        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(pw, ph,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        boxLp.topMargin = dp(2);
        root.addView(box, boxLp);

        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_XY);
        image.setBackgroundColor(Color.BLACK);
        box.addView(image, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        overlay = new PoseOverlayView(this);
        overlay.setClickable(true);
        overlay.setOnTouchListener(this::onOverlayTouch);
        box.addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        hint = new TextView(this);
        hint.setText("先点「桌面」标定桌面线；耳、肩、鼻要入框");
        hint.setTextSize(14);
        hint.setTextColor(Color.WHITE);
        hint.setPadding(dp(8), dp(4), dp(8), dp(4));
        hint.setBackgroundColor(0x66000000);
        FrameLayout.LayoutParams hintLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        hintLp.leftMargin = dp(14);
        hintLp.topMargin = dp(14);
        box.addView(hint, hintLp);

        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), 0, dp(10), 0);
        bar.setBackgroundColor(0xCC101418);
        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barH, Gravity.BOTTOM);
        root.addView(bar, barLp);

        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(14);
        status.setMaxLines(2);
        bar.addView(status, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button deskBtn = new Button(this);
        deskBtn.setText("桌面");
        deskBtn.setTextSize(13);
        deskBtn.setMinWidth(dp(78));
        deskBtn.setOnClickListener(v -> startDeskMode());
        bar.addView(deskBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button calBtn = new Button(this);
        calBtn.setText("校准");
        calBtn.setTextSize(13);
        calBtn.setMinWidth(dp(78));
        calBtn.setOnClickListener(v -> {
            deskMode = false;
            firstTap = null;
            PreviewBridge.tempPoint = null;
            CamService.calibrate(this);
            hint.setText("校准中：请坐正，保持不动");
            overlay.invalidate();
        });
        bar.addView(calBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Button emoBtn = new Button(this);
        emoBtn.setText("情绪校准");
        emoBtn.setTextSize(13);
        emoBtn.setMinWidth(dp(96));
        emoBtn.setOnClickListener(v -> {
            deskMode = false;
            firstTap = null;
            PreviewBridge.tempPoint = null;
            CamService.calibrateEmotion(this);
            hint.setText("情绪校准（1/2）：请保持安静 3 秒");
            overlay.invalidate();
        });
        bar.addView(emoBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        loadDeskLine();

        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
        } else {
            startCam();
        }
    }

    private void startDeskMode() {
        Log.i("PostureCam", "desk mode on");
        deskMode = true;
        firstTap = null;
        PreviewBridge.tempPoint = null;
        hint.setText("点桌面边缘的两个点（先左后右）");
        overlay.invalidate();
    }

    private boolean onOverlayTouch(android.view.View v, MotionEvent e) {
        if (!deskMode) return false;
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        float nx = e.getX() / v.getWidth();
        float ny = e.getY() / v.getHeight();
        Log.i("PostureCam", "preview tap " + nx + "," + ny);
        if (firstTap == null) {
            firstTap = new float[]{nx, ny};
            PreviewBridge.tempPoint = firstTap;
            hint.setText("再点第二个点");
            overlay.invalidate();
        } else {
            float[] line = new float[]{firstTap[0], firstTap[1], nx, ny};
            PreviewBridge.deskLine = line;
            PreviewBridge.tempPoint = null;
            CamService.setDeskLine(this, line[0], line[1], line[2], line[3]);
            deskMode = false;
            firstTap = null;
            hint.setText("桌面已标定，请坐正后点「校准」");
            overlay.invalidate();
        }
        return true;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAM && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            startCam();
        } else {
            status.setText("需要相机权限");
        }
    }

    private void startCam() {
        Intent i = new Intent(this, CamService.class);
        if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    @Override
    public void onBackPressed() {
        // 默认桌面，返回键不退出
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 不再常亮：由 Service 控制“有人亮 15 秒，之后自然熄屏”
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        PreviewBridge.active = true;
        PostureState.activityVisible = true;
        PostureState.previewSeen = true;
        loadDeskLine();
        ui.post(refresh);
    }

    @Override
    protected void onPause() {
        super.onPause();
        PreviewBridge.active = false;
        PostureState.activityVisible = false;
        deskMode = false;
        firstTap = null;
        PreviewBridge.tempPoint = null;
        ui.removeCallbacks(refresh);
    }

    private void loadDeskLine() {
        SharedPreferences sp = getSharedPreferences("posture", MODE_PRIVATE);
        if (sp.getBoolean("hasLine", false)) {
            PreviewBridge.deskLine = new float[]{
                    sp.getFloat("lx1", 0f), sp.getFloat("ly1", 0f),
                    sp.getFloat("lx2", 1f), sp.getFloat("ly2", 0f)};
        }
    }

    private void updatePreview() {
        PostureState.previewSeen = true;
        PostureState.lastVisibleMs = android.os.SystemClock.elapsedRealtime();
        PostureState.previewAt = PostureState.lastVisibleMs;
        long seq = PreviewBridge.seq;
        if (seq != lastSeq && PreviewBridge.bitmap != null) {
            lastSeq = seq;
            image.setImageBitmap(PreviewBridge.bitmap);
            overlay.invalidate();
        }

        String ec = PostureState.emotionCalib;
        if (ec != null && !ec.isEmpty() && PostureState.emotionCalibMsg != null
                && !PostureState.emotionCalibMsg.isEmpty()) {
            hint.setText(PostureState.emotionCalibMsg);
        }

        String st = PostureState.state;
        String pitch = Float.isNaN(PostureState.pitch) ? "--" : String.format("%.0f°", PostureState.pitch);
        String dist = Float.isNaN(PostureState.dist) ? "--" : String.format("%.2f", PostureState.dist);
        String lean = Float.isNaN(PostureState.lean) ? "--" : String.format("%.2f", PostureState.lean);
        String line1;
        if ("BAD".equals(st) || "ALERT".equals(st)) {
            long ms = PostureState.badMs;
            line1 = String.format(java.util.Locale.US, "注意坐姿 %.1f s", ms / 1000.0);
            if (ms < 5000) {
                line1 += String.format(java.util.Locale.US, "（%.1f s 后提醒）", (5000 - Math.min(ms, 5000)) / 1000.0);
            } else if (PostureState.badAlerted) {
                line1 += "（已提醒）";
            } else {
                line1 += "（冷却中）";
            }
        } else {
            line1 = zh(st) + "  " + PostureState.message;
        }
        String voice;
        if (PostureState.loud) {
            voice = "大声";
        } else if (PostureState.db > -34f) {
            voice = "有人说话";
        } else {
            voice = "安静";
        }
        status.setText(String.format("%s\n头 %.0f°  低头 %s  离桌 %s  臂距 %s  %s %.0fdB(阈值%.0f)  情绪%d",
                line1, PostureState.head, pitch, dist, lean, voice,
                PostureState.db, PostureState.loudThreshold, PostureState.emotionAlerts));

        int bg;
        if ("GOOD".equals(st)) bg = 0xCC1B5E20;
        else if ("BAD".equals(st) || "ALERT".equals(st)) bg = 0xCCB71C1C;
        else if ("CALIB".equals(st) || "UNCALIB".equals(st)) bg = 0xCC4527A0;
        else if ("ABSENT".equals(st)) bg = 0xCC37474F;
        else bg = 0xCC101418;
        bar.setBackgroundColor(bg);
    }

    private String zh(String s) {
        if ("GOOD".equals(s)) return "坐姿良好";
        if ("BAD".equals(s) || "ALERT".equals(s)) return "注意坐姿";
        if ("CALIB".equals(s)) return "校准中";
        if ("UNCALIB".equals(s)) return "未校准";
        if ("ABSENT".equals(s)) return "未检测到人";
        if ("STAND".equals(s)) return "该起来活动了";
        return "启动中";
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
