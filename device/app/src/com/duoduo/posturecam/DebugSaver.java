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

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DebugSaver {
    private static final String TAG = "PostureCam";
    private static int[][] LINKS = {
            {3, 5}, {4, 6}, {5, 11}, {6, 12}, {11, 13}, {12, 14},
            {5, 7}, {7, 9}, {6, 8}, {8, 10}, {0, 1}, {0, 2}, {1, 3}, {2, 4}
    };

    public static void save(Context ctx, byte[] nv21, int w, int h, int rot,
                            Pose p, PostureAnalyzer.Result r) {
        try {
            File dir = new File(ctx.getExternalFilesDir(null), "debug");
            if (!dir.exists() && !dir.mkdirs()) return;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            YuvImage yi = new YuvImage(nv21, ImageFormat.NV21, w, h, null);
            yi.compressToJpeg(new Rect(0, 0, w, h), 80, bos);
            byte[] jpg = bos.toByteArray();

            FileOutputStream fos = new FileOutputStream(new File(dir, "latest.jpg"));
            fos.write(jpg);
            fos.close();

            Bitmap src = BitmapFactory.decodeByteArray(jpg, 0, jpg.length);
            Bitmap bm = src == null ? null : src.copy(Bitmap.Config.ARGB_8888, true);
            if (src != null) src.recycle();
            if (bm != null) {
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
                    c.drawCircle(xs[i], ys[i], 6f, dot);
                }
                FileOutputStream of = new FileOutputStream(new File(dir, "latest_overlay.jpg"));
                bm.compress(Bitmap.CompressFormat.JPEG, 85, of);
                of.close();
                bm.recycle();
            }

            JSONObject o = new JSONObject();
            o.put("ts", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()));
            o.put("rot", rot);
            o.put("conf", p.conf);
            o.put("state", PostureState.state);
            o.put("head", r.head);
            o.put("pitch", r.pitch);
            o.put("dist", r.dist);
            JSONArray kp = new JSONArray();
            for (int i = 0; i < 17; i++) {
                JSONObject k = new JSONObject();
                k.put("x", p.x[i]);
                k.put("y", p.y[i]);
                k.put("s", p.s[i]);
                kp.put(k);
            }
            o.put("keypoints", kp);
            FileOutputStream jf = new FileOutputStream(new File(dir, "latest.json"));
            jf.write(o.toString(2).getBytes("UTF-8"));
            jf.close();
            Log.i(TAG, "debug saved " + dir.getAbsolutePath() + " conf=" + p.conf);
        } catch (Throwable t) {
            Log.e(TAG, "debug save fail", t);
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
