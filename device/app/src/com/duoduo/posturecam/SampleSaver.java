package com.duoduo.posturecam;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 样本采集（供后续标注/优化模型）
 *  - good/：坐姿良好，每 GOOD_INTERVAL_MS 存一张，每 MINUTE_QUOTA 张/分钟
 *  - bad/ ：坐姿差，跟随提醒，每提醒一次存一张（连拍 BAD_BURST 张，间隔 BAD_GAP_MS）
 *  - 每张同时写同名 .json：判定依据、关键点、桌面线
 *  - index.csv 追加一行，方便批量标注
 *  - 总目录超过 MAX_BYTES 时自动删除最旧文件
 */
public class SampleSaver {
    private static final String TAG = "PostureCam";
    public static final long GOOD_INTERVAL_MS = 60_000L;
    public static final long BAD_GAP_MS = 800L;
    public static final int BAD_BURST = 3;
    public static final int MINUTE_QUOTA = 2;
    public static final long MAX_BYTES = 800L * 1024 * 1024;
    private static final long BAD_BURST_WINDOW_MS = 5_000L;
    private static final int[][] LINKS = {
            {3, 5}, {4, 6}, {5, 11}, {6, 12}, {11, 13}, {12, 14},
            {5, 7}, {7, 9}, {6, 8}, {8, 10}, {0, 1}, {0, 2}, {1, 3}, {2, 4}
    };

    private final File root;
    private final SimpleDateFormat ts = new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US);
    private final SimpleDateFormat day = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US);

    private long lastGoodAt = 0;
    private int goodMinute = -1;
    private int goodCountInMinute = 0;

    private long lastBadAt = 0;
    private int badBurstLeft = 0;
    private int badIndex = 0;
    private int alertCount = 0;

    public SampleSaver(Context ctx) {
        root = new File(ctx.getExternalFilesDir(null), "samples");
        mkdirs(root, "good");
        mkdirs(root, "bad");
        badIndex = nextIndex();
    }

    private int nextIndex() {
        int max = 0;
        File[] fs = new File(root, "bad").listFiles();
        if (fs != null) {
            for (File f : fs) {
                String n = f.getName();
                if (!n.startsWith("bad_") || !n.endsWith(".jpg")) continue;
                try {
                    max = Math.max(max, Integer.parseInt(n.substring(4, n.indexOf('_'))));
                } catch (Exception ignored) {
                }
            }
        }
        return max + 1;
    }

    private static void mkdirs(File root, String sub) {
        File d = new File(root, sub);
        if (!d.exists()) d.mkdirs();
    }

    public static boolean isBad(String state) {
        return "BAD".equals(state) || "ALERT".equals(state);
    }

    /** 每帧调用：按状态决定是否存图 */
    public synchronized void onFrame(Context ctx, byte[] nv21, int w, int h, int rot,
                                     Pose p, PostureAnalyzer.Result r, long now) {
        try {
            boolean bad = isBad(PostureState.state);
            if (bad) {
                boolean newAlert = r.prompt != null;
                if (newAlert) alertCount++;
                boolean inBurst = badBurstLeft > 0 && now - lastBadAt < BAD_BURST_WINDOW_MS;
                if (newAlert || inBurst) {
                    if (!inBurst) badBurstLeft = BAD_BURST;
                    if (badBurstLeft > 0) {
                        save(ctx, "bad", nv21, w, h, rot, p, r, now, newAlert, alertCount);
                        badBurstLeft--;
                        lastBadAt = now;
                    }
                }
            } else if ("GOOD".equals(PostureState.state)) {
                int minute = (int) (now / 60_000L);
                if (minute != goodMinute) {
                    goodMinute = minute;
                    goodCountInMinute = 0;
                }
                if (now - lastGoodAt >= GOOD_INTERVAL_MS && goodCountInMinute < MINUTE_QUOTA) {
                    lastGoodAt = now;
                    goodCountInMinute++;
                    save(ctx, "good", nv21, w, h, rot, p, r, now, false, goodCountInMinute);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "sample save fail", t);
        }
    }

    private void save(Context ctx, String kind, byte[] nv21, int w, int h, int rot,
                      Pose p, PostureAnalyzer.Result r, long now, boolean alert, int seq) {
        try {
            String base = ts.format(new Date());
            String name = kind.equals("bad")
                    ? String.format(Locale.US, "bad_%05d_%s", seq, base)
                    : "good_" + base;
            File dir = new File(root, kind);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            new YuvImage(nv21, ImageFormat.NV21, w, h, null)
                    .compressToJpeg(new Rect(0, 0, w, h), 78, bos);
            byte[] jpg = bos.toByteArray();
            write(new File(dir, name + ".jpg"), jpg);
            Bitmap src = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
            if (src != null) {
                Bitmap bm = src.copy(Bitmap.Config.ARGB_8888, true);
                src.recycle();
                Canvas c = new Canvas(bm);
                Paint line = new Paint();
                line.setColor(Color.parseColor("#00E5FF"));
                line.setStrokeWidth(3f);
                line.setStyle(Paint.Style.STROKE);
                Paint dot = new Paint();
                dot.setColor(Color.parseColor("#FFEB3B"));
                dot.setStyle(Paint.Style.FILL);
                int[] xs = new int[17], ys = new int[17];
                for (int i = 0; i < 17; i++) {
                    int[] s = toSource(p.x[i], p.y[i], w, h, rot);
                    xs[i] = s[0];
                    ys[i] = s[1];
                }
                for (int[] l : LINKS) {
                    if (p.s[l[0]] < 0.2f || p.s[l[1]] < 0.2f) continue;
                    c.drawLine(xs[l[0]], ys[l[0]], xs[l[1]], ys[l[1]], line);
                }
                for (int i = 0; i < 17; i++) {
                    if (p.s[i] < 0.2f) continue;
                    c.drawCircle(xs[i], ys[i], 5f, dot);
                }
                float[] dl = PreviewBridge.deskLine;
                if (dl != null) {
                    c.drawLine(dl[0] * w, dl[1] * h, dl[2] * w, dl[3] * h, line);
                }
                FileOutputStream of = new FileOutputStream(new File(dir, name + "_key.jpg"));
                bm.compress(Bitmap.CompressFormat.JPEG, 82, of);
                of.close();
                bm.recycle();
            }
            JSONObject o = new JSONObject();
            o.put("time", day.format(new Date()));
            o.put("kind", kind);
            o.put("state", PostureState.state);
            o.put("alert", alert);
            o.put("seq", seq);
            o.put("head", r.head);
            o.put("pitch", r.pitch);
            o.put("dist", r.dist);
            o.put("lean", r.lean);
            o.put("sink", r.sink);
            o.put("scale", r.scale);
            o.put("core", r.coreConf);
            o.put("voice", VoiceDetector.isVoiceActive());
            org.json.JSONArray kp = new org.json.JSONArray();
            for (int i = 0; i < 17; i++) {
                org.json.JSONObject k = new org.json.JSONObject();
                k.put("x", p.x[i]);
                k.put("y", p.y[i]);
                k.put("s", p.s[i]);
                kp.put(k);
            }
            o.put("keypoints", kp);
            write(new File(dir, name + ".json"), o.toString(2).getBytes("UTF-8"));
            appendCsv(kind, name, r, alert, seq);
            trim();
            Log.i(TAG, "sample saved " + kind + "/" + name
                    + (alert ? " (alert #" + alertCount + ")" : ""));
        } catch (Throwable t) {
            Log.e(TAG, "sample write fail", t);
        }
    }

    private void appendCsv(String kind, String name, PostureAnalyzer.Result r, boolean alert, int seq) {
        try {
            File f = new File(root, "index.csv");
            boolean header = !f.exists();
            FileOutputStream fos = new FileOutputStream(f, true);
            if (header) {
                fos.write("file,time,kind,alert,label\n".getBytes("UTF-8"));
            }
            String line = String.format(Locale.US, "%s/%s,%s,%s,%b,%s\n", kind, name,
                    day.format(new Date()), kind, alert, "");
            fos.write(line.getBytes("UTF-8"));
            fos.close();
        } catch (Throwable t) {
            Log.e(TAG, "csv fail", t);
        }
    }

    private static void write(File f, byte[] data) throws Exception {
        FileOutputStream fos = new FileOutputStream(f);
        fos.write(data);
        fos.close();
    }

    private void trim() {
        try {
            long total = 0;
            java.util.List<File> files = new java.util.ArrayList<>();
            collect(root, files);
            files.sort((a, b) -> Long.compare(a.lastModified(), b.lastModified()));
            for (File f : files) total += f.length();
            int i = 0;
            while (total > MAX_BYTES && i < files.size()) {
                File f = files.get(i++);
                total -= f.length();
                f.delete();
            }
        } catch (Throwable t) {
            Log.e(TAG, "trim fail", t);
        }
    }

    private static void collect(File d, java.util.List<File> out) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) collect(f, out);
            else if (f.getName().endsWith(".jpg") || f.getName().endsWith(".json")) out.add(f);
        }
    }

    private static int[] toSource(float nx, float ny, int w, int h, int rot) {
        int uw = (rot % 180 == 0) ? w : h;
        int uh = (rot % 180 == 0) ? h : w;
        float ux = nx * uw;
        float uy = ny * uh;
        int sx, sy;
        switch (rot) {
            case 90:  sx = (int) uy; sy = (int) (h - 1 - ux); break;
            case 180: sx = (int) (w - 1 - ux); sy = (int) (h - 1 - uy); break;
            case 270: sx = (int) (w - 1 - uy); sy = (int) ux; break;
            default:  sx = (int) ux; sy = (int) uy; break;
        }
        if (sx < 0) sx = 0; else if (sx >= w) sx = w - 1;
        if (sy < 0) sy = 0; else if (sy >= h) sy = h - 1;
        return new int[]{sx, sy};
    }
}
